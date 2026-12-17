/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.superset;

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.configuration.AdapterConfig;
import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.exception.RetryableAdapterException;
import de.civitascore.configadapter.model.dataset.DatasetSchemaNames;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.owasp.encoder.Encode;

/**
 * Saga command handler for Superset, driven by the Flowable saga engine. Registers and deregisters
 * Superset datasets for the PostGIS sink tables and the FROST sink of a CORE dataset, and creates
 * or updates the Superset dashboard shell for each entry in {@code dashboards}. The dataset-create,
 * dataset-update, dataset-delete, dataset-unrelease, dataset-dashboard-sync and
 * dataset-dashboard-cleanup sagas call this handler. Charts are not created by this adapter: users
 * add their own charts to a dashboard in Superset.
 *
 * <ul>
 *   <li>{@code REGISTER_DATASET} — creates one Superset physical dataset per {@code POSTGIS} sink
 *       table. The adapter finds an existing PostGIS dataset by the CORE dataset stamp and the
 *       table name, and moves it to the readable schema. With a {@code FROST} sink, it also creates
 *       one virtual (SQL-defined) dataset per {@code FROST_SCOPED_VIEWS} entry. Its label contains
 *       the dataset name, which can change, so the stamped {@code frostView} marker is the key (see
 *       {@link #frostDatasetLabel}). For each {@code dashboards} entry: without {@code
 *       externalDashboardId}, the step adopts, restores or creates the dashboard with the CORE
 *       dashboard id as UUID; with it, the step writes title, description, editors, viewers and the
 *       release state. The title comes from the dashboard model. Each part is optional. The step
 *       also deletes the Superset datasets of removed sinks and the dashboards in {@code
 *       deletedDashboardIds}, and it reconciles the dataset-creator role. The number of FROST sinks
 *       does not matter: a dataset always gets exactly one project (see {@code FrostSagaHandler})
 *       and exactly one set of these 7 datasets.
 *   <li>{@code DEREGISTER_DATASET} — as compensation, deletes only the datasets and dashboards that
 *       the failed register run created. As a step of the delete saga, it also deletes every
 *       Superset dataset stamped with the CORE dataset id. It deletes a dashboard and the charts
 *       that no other dashboard uses. A dashboard rename in an update run is not compensated; the
 *       next sync reconciles it.
 *   <li>{@code UNPUBLISH_DASHBOARDS} — sets {@code published} to false and removes the Public role
 *       on the given dashboards. The unrelease saga uses it.
 * </ul>
 *
 * <p>Input contract (process variables forwarded from the saga trigger): {@code datasetId}; a
 * {@code datasinks} list whose {@code POSTGIS} entries carry {@code configuration.tableName} and
 * whose presence of a {@code FROST} entry (no per-entry configuration needed) gates the FROST
 * branch; {@code projectId} (the dataset's FROST project id — required only when a {@code FROST}
 * sink is present); a {@code dashboards} binding list and an {@code artifacts} map keyed by each
 * Dashboard's {@code modelUrn} (see {@code de.civitascore.configadapter.model.dataset.Dashboard}).
 * The dashboard model is the source of its title, description and release state. PostGIS keeps the
 * physical UUID schema used by GeoServer and exposes the table through a readable per-dataset view
 * schema for Trino. FROST uses the same readable naming rule for its project-scoped views. OPA
 * resolves either schema name back to the CORE dataset before checking permission.
 */
public class SupersetSagaHandler extends AbstractSagaCommandHandler {

  private static final String ADAPTER_NAME = "superset";
  private static final String DATASET_CREATOR_GROUP_IDS = "datasetCreatorGroupIds";
  private static final String COMPENSATE_TYPE = "COMPENSATE_STEP";
  private static final String DATASINK_TYPE_POSTGIS = "POSTGIS";
  private static final String DATASINK_TYPE_FROST = "FROST";

  /**
   * FROST lives in its own Postgres database (see {@code
   * dev-environment/frost/docker-compose.yaml}), exposed to Trino as a separate catalog from the
   * one PostGIS/GeoServer sinks use ({@code geodata} — see {@code
   * dev-environment/trino/start-trino.sh}, which generates both {@code sensordata.properties} and
   * {@code geodata.properties}). The SQL of a FROST dataset names this catalog in full.
   */
  private static final String SENSORDATA_CATALOG = "sensordata";

  /**
   * The default catalog of the CORE connection. Superset accepts only this catalog for a dataset,
   * because the connection does not allow more than one catalog. FROST datasets use it too: their
   * SQL names {@link #SENSORDATA_CATALOG} in full, and the security manager grants schema access
   * only in this catalog.
   */
  private static final String DEFAULT_CONNECTION_CATALOG = "geodata";

  /** One FROST-scoped view, paired with the human-readable label its Superset dataset gets. */
  private record FrostView(String schemaName, String label) {}

  private static final List<FrostView> FROST_SCOPED_VIEWS =
      List.of(
          new FrostView("things_scoped", "Things"),
          new FrostView("datastreams_scoped", "Datastreams"),
          new FrostView("observations_scoped", "Observations"),
          new FrostView("sensors_scoped", "Sensors"),
          new FrostView("locations_scoped", "Locations"),
          new FrostView("features_scoped", "Features"),
          new FrostView("hist_locations_scoped", "Historical Locations"));

  private String baseUrl;
  private String serviceUsername;
  private String servicePassword;
  private SupersetResourceClient.TrinoDatabaseConfig trinoDatabaseConfig;
  private String connectionCatalog = DEFAULT_CONNECTION_CATALOG;
  private Client supersetClient;
  private SupersetSession session;
  private SupersetResourceClient resourceClient;

  /** No-arg constructor for ServiceLoader discovery. */
  public SupersetSagaHandler() {
    super(ADAPTER_NAME);
  }

  /** For tests: talks to Superset through the given clients instead of building its own. */
  SupersetSagaHandler(SupersetSession session, SupersetResourceClient resourceClient) {
    this();
    this.session = session;
    this.resourceClient = resourceClient;
  }

  @Override
  protected void doInitialize(AdapterConfig config) {
    baseUrl = requireProperty("url").replaceAll("/+$", "");
    if (!baseUrl.startsWith("https://")) {
      log.warn(
          "superset.url {} does not use https; the service account password is sent without TLS",
          Encode.forJava(baseUrl));
    }
    serviceUsername = requireProperty("service.username");
    servicePassword = requireProperty("service.password");
    trinoDatabaseConfig =
        new SupersetResourceClient.TrinoDatabaseConfig(
            getProperty("trino.database-name", "CORE"),
            URI.create(requireProperty("trino.url")),
            getProperty("trino.username"),
            getProperty("trino.password"),
            getProperty("trino.catalog", "geodata"),
            getProperty("trino.schema", "information_schema"),
            getProperty("trino.http-scheme", "https"),
            Boolean.parseBoolean(getProperty("trino.tls-verify", "true")),
            getProperty("trino.server-cert"));
    connectionCatalog = trinoDatabaseConfig.catalog();
    supersetClient =
        ClientBuilder.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build();
    log.info(
        "SupersetSagaHandler initialized for {}, trinoDatabase={}",
        Encode.forJava(baseUrl),
        Encode.forJava(trinoDatabaseConfig.databaseName()));
  }

  private String requireProperty(String key) {
    String value = getProperty(key);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("superset." + key + " must not be blank");
    }
    return value;
  }

  @Override
  protected SagaCommandResult doHandle(SagaCommandMessage command) {
    ensureAuthenticated();
    // Superset group subjects are only cached within one command; see clearCaches().
    resourceClient.clearCaches();
    resourceClient.startRateLimitBudget(command.messageId());
    boolean compensation = COMPENSATE_TYPE.equals(command.type());
    return switch (command.operation()) {
      case "REGISTER_DATASET" -> register(command);
      case "DEREGISTER_DATASET" -> deregister(command, compensation);
      case "UNPUBLISH_DASHBOARDS" -> unpublish(command);
      default -> unknownOperation(command);
    };
  }

  /**
   * {@link SupersetSession} throws checked adapter exceptions. {@code doHandle} cannot throw them,
   * so this method wraps a failure in an unchecked {@link SagaApiException}, which {@link #handle}
   * catches like any other Superset API failure.
   */
  private void ensureAuthenticated() {
    if (session == null) {
      session = new SupersetSession(supersetClient, baseUrl, serviceUsername, servicePassword);
      resourceClient =
          new SupersetResourceClient(supersetClient, session, baseUrl, trinoDatabaseConfig);
    }
    if (session.isAuthenticated()) {
      return;
    }
    try {
      session.authenticate();
    } catch (FatalAdapterException | RetryableAdapterException e) {
      throw new SagaApiException("Superset authentication failed: " + e.getMessage(), 401);
    }
  }

  /**
   * Marks transient Superset failures as retryable: server errors, rate limiting, an expired
   * session and network errors. Validation errors and missing resources fail the step at once.
   */
  @Override
  protected SagaCommandResult handleException(
      SagaCommandMessage command, boolean isCompensation, Exception e) {
    if (isCompensation || !isTransient(e)) {
      return super.handleException(command, isCompensation, e);
    }
    String error = classifyAndLogError(command, e);
    return SagaCommandResult.retryableFailure(command.sagaId(), command.stepId(), error);
  }

  static boolean isTransient(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof SagaApiException apiException) {
        int status = apiException.statusCode();
        return status >= 500 || status == 401 || status == 429;
      }
      if (t instanceof ProcessingException
          || t instanceof UncheckedIOException
          || t instanceof IOException) {
        return true;
      }
    }
    return false;
  }

  @Override
  public void close() {
    super.close();
    if (supersetClient != null) {
      supersetClient.close();
      supersetClient = null;
    }
  }

  // ── REGISTER_DATASET ─────────────────────────────────────────────────────

  private SagaCommandResult register(SagaCommandMessage command) {
    int trinoDatabaseId = resourceClient.ensureTrinoDatabase();
    String datasetId = requireString(command, "datasetId");
    List<String> tables = postgisTableNames(command);
    List<DashboardEntry> dashboards = dashboardEntries(command);
    List<String> editorGroupIds = stringList(command.payload(), "editorGroupIds");
    Map<String, Integer> existingPostgisDatasets =
        resourceClient.findPostgisDatasetsByCivitasId(datasetId);
    Map<String, Integer> existingFrostDatasets =
        resourceClient.findFrostDatasetsByCivitasId(datasetId);
    Map<String, Object> resultData = new LinkedHashMap<>();
    Map<String, Object> compensationData = new LinkedHashMap<>();
    // Only what this run created goes into compensationData: a re-release reuses the Superset
    // datasets and dashboards of an earlier release, and compensation must not delete those.
    List<Integer> createdDatasetIds = new ArrayList<>();

    if (!tables.isEmpty()) {
      // The stored schema name stays stable after a rename; Superset keeps pointing at the views.
      String schemaName = staticName(command);
      for (String table : tables) {
        Integer existingDatasetId = existingPostgisDatasets.get(table);
        int supersetDatasetId;
        if (existingDatasetId != null) {
          // Keep the existing Superset dataset on the readable view schema, so that saved charts
          // stay attached to it.
          if (!resourceClient.updateDatasetDefinition(
              existingDatasetId, "geodata", schemaName, table, null)) {
            throw new SagaApiException(
                "Could not update Superset dataset id=" + existingDatasetId, 404);
          }
          resourceClient.updateDatasetExtra(
              existingDatasetId, Map.of(SupersetResourceClient.CIVITAS_DATASET_ID_KEY, datasetId));
          supersetDatasetId = existingDatasetId;
        } else {
          supersetDatasetId =
              resourceClient.createDataset(
                  "geodata",
                  schemaName,
                  table,
                  null,
                  Map.of(SupersetResourceClient.CIVITAS_DATASET_ID_KEY, datasetId),
                  editorGroupIds);
          if (supersetDatasetId > 0) {
            createdDatasetIds.add(supersetDatasetId);
          }
        }
        if (supersetDatasetId <= 0) {
          // Superset created (or already had) a dataset for this table but its id couldn't be
          // resolved — failing loudly here is essential: silently skipping would report this step
          // as SUCCESS while omitting the dataset from compensationData, leaving it un-deletable by
          // DEREGISTER_DATASET if the saga later compensates.
          throw new SagaApiException(
              "Could not resolve Superset dataset id for schema=" + schemaName + ", table=" + table,
              422);
        }
        if (!resourceClient.syncDatasetEditors(supersetDatasetId, editorGroupIds)) {
          throw new SagaApiException(
              "Superset dataset id=" + supersetDatasetId + " disappeared during editor sync", 404);
        }
      }
      log.info(
          "Registered {} Superset PostGIS dataset(s) for datasetId={}, saga={}",
          tables.size(),
          Encode.forJava(datasetId),
          Encode.forJava(command.sagaId()));
    }

    if (hasFrostSink(command)) {
      String frostProjectId = requireString(command, "projectId");
      String datasetName = requireString(command, "datasetName");
      String datasetSchemaName = staticName(command);
      // Search by the stable dataset stamp across schemas. The readable schema stays the same after
      // a rename; only the label follows the dataset name.
      for (FrostView view : FROST_SCOPED_VIEWS) {
        String label = frostDatasetLabel(datasetName, view.label(), frostProjectId);
        String sql =
            "SELECT * FROM "
                + SENSORDATA_CATALOG
                + "."
                + datasetSchemaName
                + "."
                + view.schemaName();
        Integer existingDatasetId = existingFrostDatasets.get(view.schemaName());
        int supersetDatasetId;
        if (existingDatasetId != null
            && resourceClient.updateDatasetDefinition(
                existingDatasetId, connectionCatalog, datasetSchemaName, label, sql)) {
          supersetDatasetId = existingDatasetId;
        } else {
          // existingDatasetId != null but updateDatasetDefinition returned false means
          // Superset-side drift
          // (someone deleted it out of band) — falls through to recreate, self-healing like
          // syncDashboard does for dashboards.
          supersetDatasetId =
              resourceClient.createDataset(
                  connectionCatalog,
                  datasetSchemaName,
                  label,
                  sql,
                  Map.of(
                      SupersetResourceClient.CIVITAS_DATASET_ID_KEY,
                      datasetId,
                      SupersetResourceClient.FROST_VIEW_KEY,
                      view.schemaName()),
                  editorGroupIds);
          if (supersetDatasetId > 0) {
            createdDatasetIds.add(supersetDatasetId);
          }
        }
        if (supersetDatasetId <= 0) {
          throw new SagaApiException(
              "Could not resolve Superset dataset id for FROST view="
                  + view.schemaName()
                  + ", projectId="
                  + frostProjectId,
              422);
        }
        if (!resourceClient.syncDatasetEditors(supersetDatasetId, editorGroupIds)) {
          throw new SagaApiException(
              "Superset dataset id=" + supersetDatasetId + " disappeared during editor sync", 404);
        }
      }
      log.info(
          "Registered {} Superset FROST dataset(s) for datasetId={}, saga={}",
          FROST_SCOPED_VIEWS.size(),
          Encode.forJava(datasetId),
          Encode.forJava(command.sagaId()));
    }

    if (!createdDatasetIds.isEmpty()) {
      compensationData.put("datasetIds", createdDatasetIds);
    }

    // Exact reconciliation of the CORE dataset-creator role. The list is global (every group that
    // edits dashboards of any dataset), so groups that lost that right lose the role here. It also
    // gives the role to the editor groups of the dashboards below.
    if (command.payload().containsKey(DATASET_CREATOR_GROUP_IDS)) {
      List<String> creatorGroupIds = stringList(command.payload(), DATASET_CREATOR_GROUP_IDS);
      if (!creatorGroupIds.isEmpty()) {
        resourceClient.ensureDatasetCreatorRole(trinoDatabaseId);
      }
      resourceClient.reconcileDatasetCreatorGroups(creatorGroupIds);
    }

    if (!dashboards.isEmpty()) {
      List<Integer> createdDashboardIds = new ArrayList<>();
      List<Map<String, Object>> dashboardResults = new ArrayList<>();
      for (DashboardEntry entry : dashboards) {
        SyncedDashboard synced = syncDashboard(entry);
        if (synced.created()) {
          createdDashboardIds.add(synced.id());
        }
        dashboardResults.add(
            Map.of(
                "dashboardId", entry.id(),
                "externalDashboardId", String.valueOf(synced.id())));
      }
      if (!createdDashboardIds.isEmpty()) {
        compensationData.put("dashboardIds", createdDashboardIds);
      }
      resultData.put("dashboards", dashboardResults);
      log.info(
          "Synced {} Superset dashboard(s) for datasetId={}, saga={}",
          dashboardResults.size(),
          Encode.forJava(datasetId),
          Encode.forJava(command.sagaId()));
    }

    deleteDashboards(command.payload(), "deletedDashboardIds");

    // Reconcile previously registered resources after a sink was removed from the CORE dataset.
    // The CORE dataset stamp limits this cleanup to datasets owned by this dataset, even when
    // another dataset uses the same table name or FROST view.
    for (Map.Entry<String, Integer> existing : existingPostgisDatasets.entrySet()) {
      if (!tables.contains(existing.getKey())) {
        resourceClient.deleteDataset(existing.getValue());
      }
    }
    if (!hasFrostSink(command)) {
      for (int supersetDatasetId : existingFrostDatasets.values()) {
        resourceClient.deleteDataset(supersetDatasetId);
      }
    }

    return SagaCommandResult.success(
        command.sagaId(), command.stepId(), resultData, compensationData);
  }

  /**
   * Creates the dashboard if {@code externalDashboardId} is {@code null}; otherwise writes title,
   * description, access lists and release state to the existing dashboard. Self-heals by creating a
   * replacement if the referenced id is malformed or no longer exists in Superset (drift), so the
   * platform always gets back a valid id.
   *
   * <p>Which Civitas dataset this dashboard belongs to is authoritatively the platform's own {@code
   * Dashboard.dataSet} relationship, resolved by authz-repository's {@code DashboardDatasetService}
   * from this dashboard's Superset id — nothing needs to be written back onto the Superset
   * dashboard itself for authorization to work.
   */
  private SyncedDashboard syncDashboard(DashboardEntry entry) {
    Integer existingId = parseSupersetId(entry.externalDashboardId());
    if (existingId == null) {
      return createOrAdoptDashboard(entry);
    }
    if (resourceClient.syncDashboardAccess(
        existingId,
        entry.title(),
        entry.description(),
        entry.editorGroupIds(),
        entry.viewerGroupIds(),
        entry.publicAccess(),
        entry.released())) {
      return new SyncedDashboard(existingId, false);
    }
    log.warn(
        "Superset dashboard id={} referenced by dashboard {} no longer exists, recreating",
        existingId,
        Encode.forJava(entry.id()));
    return createOrAdoptDashboard(entry);
  }

  /**
   * A dashboard carrying the CORE dashboard id as its UUID was made by an earlier run, for example
   * a release whose dashboard id never reached the platform. This run adopts it and does not count
   * it as created, so compensation leaves it in place.
   *
   * <p>A user can delete a CORE dashboard in Superset. Superset keeps the deleted dashboard with
   * its UUID and rejects a new one with the same UUID. This run restores it, with its charts, and
   * adopts it.
   *
   * <p>Only a dashboard that the service account created is adopted or restored. For any other
   * dashboard with this UUID the step fails (see {@link
   * SupersetResourceClient#findDashboardByUuid}).
   */
  private SyncedDashboard createOrAdoptDashboard(DashboardEntry entry) {
    Integer adoptedId = resourceClient.findDashboardByUuid(entry.id());
    if (adoptedId == null && resourceClient.restoreDashboard(entry.id())) {
      log.warn(
          "Superset dashboard of dashboard {} was deleted in Superset, restored it",
          Encode.forJava(entry.id()));
      adoptedId = resourceClient.findDashboardByUuid(entry.id());
    }
    if (adoptedId != null
        && resourceClient.syncDashboardAccess(
            adoptedId,
            entry.title(),
            entry.description(),
            entry.editorGroupIds(),
            entry.viewerGroupIds(),
            entry.publicAccess(),
            entry.released())) {
      return new SyncedDashboard(adoptedId, false);
    }
    return SyncedDashboard.created(
        resourceClient.createDashboard(
            entry.id(),
            entry.title(),
            entry.description(),
            entry.editorGroupIds(),
            entry.viewerGroupIds(),
            entry.publicAccess(),
            entry.released()));
  }

  /** A synced Superset dashboard id, and whether this run created the dashboard. */
  private record SyncedDashboard(int id, boolean created) {
    static SyncedDashboard created(int id) {
      return new SyncedDashboard(id, true);
    }
  }

  private static Integer parseSupersetId(String externalId) {
    if (externalId == null) {
      return null;
    }
    try {
      return Integer.parseInt(externalId);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  // ── DEREGISTER_DATASET (compensation and delete) ────────────────────────────────────

  private SagaCommandResult deregister(SagaCommandMessage command, boolean compensation) {
    resourceClient.ensureTrinoDatabase();
    Map<String, Object> payload = command.payload();

    // As compensation, delete only what the register step recorded as created by its own run: the
    // other datasets carrying this dataset's stamp belong to an earlier release and hold user
    // charts. A failed register records nothing; the next register reuses what it left behind,
    // found by the stamp. Deleting the CORE dataset resolves every stamped dataset.
    Set<Integer> datasetIds = new LinkedHashSet<>(intList(payload, "datasetIds"));
    if (!compensation && payload.get("datasetId") instanceof String civitasDatasetId) {
      datasetIds.addAll(resourceClient.findPostgisDatasetsByCivitasId(civitasDatasetId).values());
      datasetIds.addAll(resourceClient.findFrostDatasetsByCivitasId(civitasDatasetId).values());
    }

    deleteDashboards(payload, "dashboardIds");
    for (int datasetId : datasetIds) {
      resourceClient.deleteDataset(datasetId);
    }
    log.info("Deregistered Superset resources, saga={}", Encode.forJava(command.sagaId()));
    return compensation
        ? SagaCommandResult.compensationSuccess(command.sagaId(), command.stepId())
        : SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
  }

  /**
   * Deletes the dashboards in the list {@code key} with their unused charts. An entry is a Superset
   * dashboard id, or the CORE dashboard id (a UUID). The CORE dashboard id is the UUID of the
   * Superset dashboard; CORE sends it when it never got the Superset id, for example after a failed
   * run that created the dashboard.
   */
  private void deleteDashboards(Map<String, Object> payload, String key) {
    if (!(payload.get(key) instanceof List<?> refs)) {
      return;
    }
    for (Object ref : refs) {
      if (ref instanceof Number number) {
        resourceClient.deleteDashboardAndUnusedCharts(number.intValue());
      } else if (ref instanceof String id && id.matches("[0-9]{1,9}")) {
        resourceClient.deleteDashboardAndUnusedCharts(Integer.parseInt(id));
      } else if (ref instanceof String id && isUuid(id)) {
        resourceClient.deleteDashboardByUuid(id);
      } else {
        throw new SagaApiException("Invalid Superset dashboard id in delete request", 422);
      }
    }
  }

  private static boolean isUuid(String value) {
    try {
      return UUID.fromString(value).toString().equalsIgnoreCase(value);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  // ── UNPUBLISH_DASHBOARDS (unrelease) ─────────────────────────────────────

  /**
   * Withdraws the publication of the dashboards of an unreleased dataset, so that Superset matches
   * CORE. Keeps the dashboards and charts for a later release, which publishes them again. A
   * dashboard that no longer exists is skipped.
   */
  private SagaCommandResult unpublish(SagaCommandMessage command) {
    for (int dashboardId : intList(command.payload(), "dashboardIds")) {
      resourceClient.unpublishDashboard(dashboardId);
    }
    log.info("Unpublished Superset dashboards, saga={}", Encode.forJava(command.sagaId()));
    return SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
  }

  // ── Helpers ──────────────────────────────────────────────────────────────

  private static List<String> postgisTableNames(SagaCommandMessage command) {
    if (!(command.payload().get("datasinks") instanceof List<?> sinks)) {
      return List.of();
    }
    List<String> tables = new ArrayList<>();
    for (Object item : sinks) {
      if (!(item instanceof Map<?, ?> sink) || !DATASINK_TYPE_POSTGIS.equals(sink.get("type"))) {
        continue;
      }
      if (sink.get("configuration") instanceof Map<?, ?> config
          && config.get("tableName") instanceof String tableName
          && !tableName.isBlank()) {
        tables.add(tableName);
      }
    }
    return tables;
  }

  private static boolean hasFrostSink(SagaCommandMessage command) {
    return command.payload().get("datasinks") instanceof List<?> sinks
        && sinks.stream()
            .filter(Map.class::isInstance)
            .map(Map.class::cast)
            .anyMatch(sink -> DATASINK_TYPE_FROST.equals(sink.get("type")));
  }

  /**
   * A FROST view's Superset dataset label, e.g. {@code "DS_Frost — Observations (12)"}. The portal
   * allows duplicate dataset display names (see {@code FrostSagaHandler.frostProjectName}'s Javadoc
   * for the identical problem on the FROST project's own name), so {@code frostProjectId} —
   * globally unique and stable for the dataset's lifetime — keeps two same-named datasets' FROST
   * views from colliding on table_name. Never used as a lookup key itself: {@code
   * findFrostDatasetsByCivitasId}'s stamped {@code frostView} is, precisely so this label can
   * safely change on every rename.
   */
  private static String frostDatasetLabel(
      String datasetName, String viewLabel, String frostProjectId) {
    return datasetName + " — " + viewLabel + " (" + frostProjectId + ")";
  }

  private static List<Integer> intList(Map<String, Object> payload, String key) {
    if (!(payload.get(key) instanceof List<?> raw)) {
      return List.of();
    }
    List<Integer> ids = new ArrayList<>();
    for (Object o : raw) {
      if (o instanceof Number n) {
        ids.add(n.intValue());
      } else if (o instanceof String id && id.matches("[0-9]+")) {
        ids.add(Integer.parseInt(id));
      }
    }
    return ids;
  }

  /** One entry of the trigger's {@code dashboards} list — see {@code Dashboard}'s Javadoc. */
  private record DashboardEntry(
      String id,
      String modelUrn,
      String externalDashboardId,
      List<String> editorGroupIds,
      List<String> viewerGroupIds,
      boolean publicAccess,
      Map<?, ?> model) {
    String title() {
      return requiredModelString("title");
    }

    /** CORE owns publication. A model without the flag is a draft. */
    boolean released() {
      return Boolean.TRUE.equals(model.get("released"));
    }

    String description() {
      Object description = model.get("description");
      return description instanceof String value ? value : null;
    }

    private String requiredModelString(String key) {
      if (model.get(key) instanceof String value && !value.isBlank()) {
        return value;
      }
      throw new SagaApiException(
          "Dashboard model " + Encode.forJava(modelUrn) + " has no valid '" + key + "'", 422);
    }
  }

  private static List<DashboardEntry> dashboardEntries(SagaCommandMessage command) {
    if (!(command.payload().get("dashboards") instanceof List<?> raw)) {
      return List.of();
    }
    Map<?, ?> artifacts =
        command.payload().get("artifacts") instanceof Map<?, ?> values ? values : Map.of();
    List<DashboardEntry> entries = new ArrayList<>();
    for (Object item : raw) {
      if (item instanceof Map<?, ?> dash
          && dash.get("id") instanceof String id
          && dash.get("modelUrn") instanceof String modelUrn) {
        Object modelValue = artifacts.get(modelUrn);
        if (!(modelValue instanceof Map<?, ?> model)) {
          throw new SagaApiException(
              "Dashboard model " + Encode.forJava(modelUrn) + " is missing from saga artifacts",
              422);
        }
        entries.add(
            new DashboardEntry(
                id,
                modelUrn,
                dash.get("externalDashboardId") instanceof String ext ? ext : null,
                stringList(dash, "editorGroupIds"),
                stringList(dash, "viewerGroupIds"),
                Boolean.TRUE.equals(dash.get("publicAccess")),
                model));
      }
    }
    return entries;
  }

  private static List<String> stringList(Map<?, ?> payload, String key) {
    if (!(payload.get(key) instanceof List<?> raw)) {
      return List.of();
    }
    return raw.stream().filter(String.class::isInstance).map(String.class::cast).toList();
  }

  /** The stored readable schema name of the dataset; a payload without any name is invalid. */
  private static String staticName(SagaCommandMessage command) {
    String schemaName = DatasetSchemaNames.fromPayload(command.payload());
    if (schemaName == null) {
      throw new IllegalArgumentException(
          command.operation()
              + " payload missing required field: "
              + DatasetSchemaNames.PAYLOAD_KEY);
    }
    return schemaName;
  }
}
