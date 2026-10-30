/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.apisix;

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.configuration.AdapterConfig;
import de.civitascore.configadapter.model.dataset.NamedApiHelper;
import de.civitascore.configadapter.model.dataset.NgsiLdSinks;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import okhttp3.OkHttpClient;
import org.owasp.encoder.Encode;

/**
 * Saga command handler for the APISIX API Gateway. Handles route and upstream management for
 * dataset provisioning:
 *
 * <ul>
 *   <li>{@code CREATE_ROUTE} — creates the dataset's upstream(s) and one route per named-API slug,
 *       each bound to the upstream its standard selects (see {@link RouteUpstreams})
 *   <li>{@code UPDATE_ROUTE} — updates each slug route's configuration (plugin_config_id for auth)
 *   <li>{@code DELETE_ROUTE} — deletes each slug route + the dataset's upstream(s)
 *   <li>{@code RESTORE_ROUTE} — restores each slug route to its previous auth config (compensation)
 * </ul>
 *
 * <p>Per the per-NamedApi route model (#1311/#1379) the saga provisions one route per slug at
 * {@code /v1/datasets/{id}/{slug}} with a deterministic id ({@code NamedApiHelper.derive(id,
 * slug)}), bound to the per-dataset upstream its standard selects — the FROST-project upstream for
 * {@code STA}, the map-server upstream for {@code OWS} and/or the NGSI-LD broker upstream for
 * {@code NGSI_LD}; it returns a slug-keyed {@code routeIds} map. A command with no {@code
 * namedApis} provisions NO data-plane route (a dataset with no named APIs has nothing to publish —
 * the old dataset-level fallback was removed). Uses PUT with deterministic IDs for idempotent
 * operations; DELETE/RESTORE tolerate an already-absent route (404) so compensation is idempotent.
 * Compensation: {@code DELETE_ROUTE} for create rollback, {@code RESTORE_ROUTE} for update
 * rollback.
 *
 * <p><b>Drift between {@code namedApis} and the persisted {@code routeIds} map</b> (MR !547 review
 * findings 2 and 5) is handled per the established philosophy "UPDATE atomic-fail, DELETE stays
 * tolerant": a forward UPDATE whose dataset has named APIs without a persisted route id FAILS
 * instead of silently skipping them (a privacy toggle must never report success without acting),
 * while DELETE heals the same drift by deriving the deterministic route id and deleting it anyway
 * (404-tolerant). An empty {@code routeIds} map with no named APIs remains a clean no-op for
 * UPDATE/DELETE/RESTORE.
 *
 * <p>Every {@code CREATE_ROUTE} pins the resulting APISIX route to the configured API virtual host
 * ({@code apisix.api.host}) and the {@code /v1/datasets/{id}} path prefix so APISIX matches it
 * deterministically (issue #1368). Configuration is resolved and validated fail-fast by {@link
 * ApisixHandlerSettings}; what "open data" vs "protected" means on the gateway (plugin_config,
 * upstream credential, read-only method gate) is owned by {@link RouteAuthConfigurer}; the Admin
 * API mechanics live in {@link ApisixAdminClient}.
 *
 * <p><b>Why a single virtual host?</b> {@code /v1/datasets/{id}} is strictly more specific than a
 * {@code /v1/*} catch-all, so APISIX' radix tree dispatches the saga route deterministically
 * without a second host. The {@code hosts} filter on the saga route is kept for deployment
 * determinism and is pinned end-to-end by {@code
 * ApisixSagaHandlerRoutingIT#shouldWinOverV1CatchAllOnSameHost}.
 */
// One method per saga operation (CREATE/UPDATE/DELETE/RESTORE_ROUTE) plus focused helpers — the
// method count is inherent to a per-operation dispatch handler. Splitting the upstream resolution
// out of route provisioning keeps each method single-purpose, which is the trade this accepts.
// The NGSI-LD guard configuration (build on CREATE/UPDATE, save and put back on RESTORE) adds the
// last helpers; they belong to the same per-operation flow, so the GodClass metric is accepted too.
@SuppressWarnings({"PMD.TooManyMethods", "PMD.GodClass"})
public class ApisixSagaHandler extends AbstractSagaCommandHandler {

  private static final String ADAPTER_NAME = "apisix";
  private static final String DATASETS_PATH_PREFIX = "/v1/datasets/";
  private static final String COMPENSATE_STEP = "COMPENSATE_STEP";
  private static final String KEY_ROUTE_IDS = "routeIds";
  private static final String KEY_SERVICE_ID = "serviceId";
  private static final String KEY_GUARD_BEFORE = "ngsiLdGuardBefore";
  private static final String KEY_SWITCHES_BEFORE = "ngsiLdSwitchesBefore";

  private ApisixHandlerSettings settings;
  private ApisixAdminClient adminClient;
  private RouteAuthConfigurer authConfigurer;
  private RouteUpstreams upstreams;

  /** No-arg constructor for ServiceLoader discovery. Call {@link #initialize} before use. */
  public ApisixSagaHandler() {
    super(ADAPTER_NAME);
  }

  @Override
  public Map<String, String> fieldAliases() {
    return Map.of("baseUrl", "upstreamUrl");
  }

  @Override
  protected void doInitialize(AdapterConfig config) {
    this.settings = ApisixHandlerSettings.from(config);
    this.adminClient =
        new ApisixAdminClient(this::client, settings.adminApiUrl(), settings.adminApiKey());
    this.authConfigurer = new RouteAuthConfigurer(settings);
    this.upstreams = new RouteUpstreams(settings.geoserverUrl(), settings.ngsiLd().brokerUrl());

    log.info(
        "ApisixSagaHandler initialized for: {} (api host: {}, geoserver url: {}, ngsi-ld broker"
            + " url: {}, frost upstream auth header: {})",
        Encode.forJava(settings.adminApiUrl()),
        Encode.forJava(settings.apiHost()),
        Encode.forJava(settings.geoserverUrl()),
        Encode.forJava(settings.ngsiLd().brokerUrl()),
        Encode.forJava(settings.frostAuth().headerName()));
  }

  void setTestClient(OkHttpClient client) {
    super.setClient(client);
  }

  @Override
  protected SagaCommandResult doHandle(SagaCommandMessage command) {
    return switch (command.operation()) {
      case "CREATE_ROUTE" -> handleCreateRoute(command);
      case "UPDATE_ROUTE" -> handleUpdateRoute(command);
      case "DELETE_ROUTE" -> handleDeleteRoute(command);
      case "RESTORE_ROUTE" -> handleRestoreRoute(command);
      default -> unknownOperation(command);
    };
  }

  private SagaCommandResult handleCreateRoute(SagaCommandMessage command) {
    String datasetId = requireString(command, "datasetId");

    RoutePayload routePayload = RoutePayload.decode(command);
    List<String> slugs = routePayload.slugs();

    if (slugs.isEmpty()) {
      // No named APIs → nothing to publish on the data plane, so provision NO route and NO
      // upstream. Publication is strictly per named API (concept #1293/#1379: "one distribution
      // per API"), and a dataset may legitimately have none (#1311: migrated datasets start with
      // an empty named_apis table). The old dataset-level /v1/datasets/{id} + /* fallback was a
      // leftover of the non-functional pre-#1368 model and would shadow the /v1/datasets/{id}/apis
      // discovery path — hence it is gone. UPDATE/DELETE/RESTORE likewise no-op without named APIs.
      log.warn(
          "CREATE_ROUTE: dataset {} has no named APIs — no data-plane route provisioned. saga={}",
          Encode.forJava(datasetId),
          Encode.forJava(command.sagaId()));
      Map<String, Object> empty = Map.of(KEY_ROUTE_IDS, Map.of(), KEY_SERVICE_ID, datasetId);
      return SagaCommandResult.success(command.sagaId(), command.stepId(), empty, empty);
    }

    // Resolve every slug's routing kind up front (standard → upstream); a non-routable standard
    // (CUSTOM/unknown) fails fast here, before any gateway state is created.
    Map<String, RouteUpstreamKind> kindBySlug = routePayload.routingKinds();
    Map<String, Object> guardConfig = Map.of();
    if (kindBySlug.containsValue(RouteUpstreamKind.NGSI_LD)) {
      guardConfig = guardConfig(command, datasetId);
      if (guardConfig.isEmpty()) {
        throw new IllegalStateException(
            "An NGSI_LD named API needs at least one NGSI_LD data sink in the payload");
      }
    }
    Map<String, String> routeIds =
        provisionRoutes(command, datasetId, routePayload, kindBySlug, guardConfig);

    String publicUrl = settings.apiPublicUrl() + DATASETS_PATH_PREFIX + datasetId;
    Map<String, Object> resultData =
        Map.of(KEY_ROUTE_IDS, routeIds, KEY_SERVICE_ID, datasetId, "publicUrl", publicUrl);
    Map<String, Object> compensationData =
        Map.of(KEY_ROUTE_IDS, routeIds, KEY_SERVICE_ID, datasetId);

    log.info(
        "APISIX routes created: datasetId={}, slugs={}, saga={}",
        Encode.forJava(datasetId),
        Encode.forJava(String.join(",", slugs)),
        Encode.forJava(command.sagaId()));

    return SagaCommandResult.success(
        command.sagaId(), command.stepId(), resultData, compensationData);
  }

  /**
   * Provisions the dataset's upstream(s) and one route per slug, each bound to the upstream
   * selected by its standard (STA → the FROST-project upstream, OWS → the map-server upstream).
   * Only the upstreams actually used by a slug are created. The slug-keyed routeIds map is the saga
   * contract the portal-backend persists onto each NamedApi entity.
   */
  // The generic catch is a deliberate cleanup boundary: a failed saga step records no compensation
  // data, so the orchestrator cannot roll back this step's partial state. ANY runtime failure
  // (HTTP, network, serialization) mid-provisioning must trigger the best-effort rollback of what
  // this step already created before propagating, leaving no orphaned routes or upstreams behind.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private Map<String, String> provisionRoutes(
      SagaCommandMessage command,
      String datasetId,
      RoutePayload routePayload,
      Map<String, RouteUpstreamKind> kindBySlug,
      Map<String, Object> guardConfig) {
    Map<RouteUpstreamKind, RouteUpstreams.Target> targets =
        resolveUpstreamTargets(command, datasetId, kindBySlug);

    List<String> createdUpstreamIds = new ArrayList<>();
    Map<String, String> routeIds = new LinkedHashMap<>();
    try {
      targets.forEach(
          (kind, target) -> {
            String upstreamId = upstreamId(datasetId, kind);
            adminClient.putUpstream(
                upstreamId, RouteUpstreams.body(target), "CREATE " + kind + " upstream");
            createdUpstreamIds.add(upstreamId);
          });
      for (String slug : routePayload.slugs()) {
        RouteUpstreamKind kind = kindBySlug.get(slug);
        String routeId = NamedApiHelper.derive(datasetId, slug);
        boolean ngsiLd = kind == RouteUpstreamKind.NGSI_LD;
        Map<String, Object> body =
            authConfigurer.newRouteBody(
                DATASETS_PATH_PREFIX + datasetId + "/" + slug,
                upstreamId(datasetId, kind),
                targets.get(kind).path(),
                kind,
                ngsiLd ? NgsiLdGuardConfig.forRoute(guardConfig, routePayload, slug) : Map.of());
        if (ngsiLd) {
          NgsiLdGuardConfig.applySwitches(body, NgsiLdGuardConfig.switches(routePayload, slug));
        }
        adminClient.putRoute(routeId, body, "CREATE route");
        routeIds.put(slug, routeId);
      }
    } catch (RuntimeException e) {
      log.warn(
          "CREATE_ROUTE failed mid-provisioning — cleaning up partial state: datasetId={},"
              + " routes={}, upstreams={}, saga={}",
          Encode.forJava(datasetId),
          Encode.forJava(String.join(",", routeIds.values())),
          Encode.forJava(String.join(",", createdUpstreamIds)),
          Encode.forJava(command.sagaId()));
      adminClient.bestEffortCleanup(createdUpstreamIds, routeIds.values(), command.sagaId());
      throw e;
    }
    return routeIds;
  }

  /**
   * The upstream target per routing kind, holding only the kinds a slug actually routes to. The
   * same map decides which upstreams get created and which one each route binds to, so the two
   * cannot drift apart.
   *
   * <p>Resolved before any gateway state is touched, so a malformed URL or a missing {@code
   * upstreamUrl} fails the step up front. The FROST target is required only for STA: its URL exists
   * only once a FROST project was provisioned, which is conditional on a FROST data sink.
   */
  private Map<RouteUpstreamKind, RouteUpstreams.Target> resolveUpstreamTargets(
      SagaCommandMessage command, String datasetId, Map<String, RouteUpstreamKind> kindBySlug) {
    Map<RouteUpstreamKind, RouteUpstreams.Target> targets = new EnumMap<>(RouteUpstreamKind.class);
    if (kindBySlug.containsValue(RouteUpstreamKind.STA)) {
      targets.put(
          RouteUpstreamKind.STA, RouteUpstreams.frost(requireString(command, "upstreamUrl")));
    }
    if (kindBySlug.containsValue(RouteUpstreamKind.OWS)) {
      targets.put(RouteUpstreamKind.OWS, upstreams.map(datasetId));
    }
    if (kindBySlug.containsValue(RouteUpstreamKind.NGSI_LD)) {
      settings.ngsiLd().requireRoutable();
      targets.put(RouteUpstreamKind.NGSI_LD, upstreams.ngsiLd());
    }
    return targets;
  }

  /**
   * The {@code ngsi-ld-guard} configuration from the {@code NGSI_LD} data sinks of the payload, or
   * empty if the payload has none.
   */
  private Map<String, Object> guardConfig(SagaCommandMessage command, String datasetId) {
    NgsiLdSinks sinks = NgsiLdSinks.from(command.payload(), true);
    if (sinks.isEmpty()) {
      return Map.of();
    }
    // The context URLs are built from the settings: name every missing setting first.
    settings.ngsiLd().requireRoutable();
    return NgsiLdGuardConfig.build(datasetId, sinks, settings.ngsiLd());
  }

  private static String upstreamId(String datasetId, RouteUpstreamKind kind) {
    return RouteUpstreams.upstreamId(datasetId, kind);
  }

  private SagaCommandResult handleUpdateRoute(SagaCommandMessage command) {
    RoutePayload payload = RoutePayload.decode(command);
    Map<String, String> routeIds = payload.routeIds();
    boolean compensating = COMPENSATE_STEP.equals(command.type());

    // Fail loud on namedApis ↔ routeIds drift (MR !547 review finding 2): a named API without a
    // persisted route id means the stored map no longer matches the dataset. Silently skipping it
    // would let a protect-toggle report success while the live gateway route keeps its old auth
    // state — a dataset meant to be private would stay publicly readable. All-or-nothing instead.
    List<String> slugsWithoutRouteId = payload.slugsWithoutRouteId();
    if (!slugsWithoutRouteId.isEmpty() && !compensating) {
      log.warn(
          "UPDATE_ROUTE: {} named API(s) without a persisted routeId (slugs={}) — failing instead"
              + " of applying a partial auth change. saga={}",
          slugsWithoutRouteId.size(),
          Encode.forJava(String.join(",", slugsWithoutRouteId)),
          Encode.forJava(command.sagaId()));
      return SagaCommandResult.failure(
          command.sagaId(),
          command.stepId(),
          "UPDATE_ROUTE: "
              + slugsWithoutRouteId.size()
              + " named API(s) have no persisted routeId (slugs="
              + Encode.forJava(String.join(",", slugsWithoutRouteId))
              + ") — no auth change applied (stored route map drifted from the dataset)");
    }

    if (routeIds.isEmpty()) {
      // No named-API routes for this dataset → nothing to update. The legacy single dataset-level
      // route was removed (see CREATE_ROUTE), so an empty routeIds map without named APIs is a
      // clean no-op — e.g. toggling openDataAccess on a dataset that publishes no named API.
      log.warn(
          "UPDATE_ROUTE: empty routeIds (dataset has no named-API routes) — nothing to update."
              + " saga={}",
          Encode.forJava(command.sagaId()));
      return SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
    }

    // Per-named-API model. A forward UPDATE must be all-or-nothing: a partially applied auth change
    // leaves the dataset in a mixed, unintended state (e.g. one named API still public while it
    // should have gone private), and — because only COMPLETED steps contribute compensation data
    // (SagaStepDelegate) — a step that mutated some routes and then failed would leave those routes
    // un-rolled-back. We therefore validate presence BEFORE mutating anything: phase 1 loads every
    // target route; if any is absent on a forward step we fail before the first PUT (nothing
    // applied, nothing to roll back). Phase 2 applies the change to every now-known-present route.
    // A compensation re-run (COMPENSATE_STEP) stays tolerant — an absent route during rollback is
    // expected and recorded as a per-slug no-op.
    String serviceId = requireString(command, KEY_SERVICE_ID);
    payload.logRouteIdDivergence(serviceId, command.sagaId());
    // Built before any change, so an unusable Data structure fails the step with nothing applied.
    Map<String, Object> guardConfig = guardConfig(command, serviceId);

    // Phase 1 — load all target routes, collecting which slugs are absent.
    Map<String, Map<String, Object>> loadedRoutes = loadTargetRoutes(routeIds);
    List<String> absentSlugs =
        routeIds.keySet().stream().filter(slug -> !loadedRoutes.containsKey(slug)).toList();
    if (!absentSlugs.isEmpty() && !compensating) {
      log.warn(
          "UPDATE_ROUTE: {} of {} target route(s) absent for serviceId={} (slugs={}; absent={}) —"
              + " failing before any change so the dataset is not left in a mixed auth state"
              + " (possible routeId mismatch). saga={}",
          absentSlugs.size(),
          routeIds.size(),
          Encode.forJava(serviceId),
          Encode.forJava(String.join(",", routeIds.keySet())),
          Encode.forJava(String.join(",", absentSlugs)),
          Encode.forJava(command.sagaId()));
      return SagaCommandResult.failure(
          command.sagaId(),
          command.stepId(),
          "UPDATE_ROUTE: "
              + absentSlugs.size()
              + " of "
              + routeIds.size()
              + " target route(s) absent for serviceId="
              + Encode.forJava(serviceId)
              + " (absent slugs="
              + Encode.forJava(String.join(",", absentSlugs))
              + ") — no auth change applied (possible routeId mismatch)");
    }

    Map<String, Object> compensationData = updateCompensation(routeIds, serviceId, loadedRoutes);
    applyAuthStateToRoutes(payload, loadedRoutes, guardConfig);

    Map<String, Object> resultData = Map.of(KEY_ROUTE_IDS, routeIds, KEY_SERVICE_ID, serviceId);

    log.info(
        "APISIX routes updated: serviceId={}, slugs={}, saga={}",
        Encode.forJava(serviceId),
        Encode.forJava(String.join(",", routeIds.keySet())),
        Encode.forJava(command.sagaId()));

    return SagaCommandResult.success(
        command.sagaId(), command.stepId(), resultData, compensationData);
  }

  /**
   * Phase 2 of UPDATE_ROUTE — re-applies the protected auth state to every loaded route. Routes are
   * always protected (OPA decides open-data access per request), so there is no open/protected
   * state to capture for compensation; RESTORE_ROUTE simply re-applies the same protected shape. A
   * slug missing from {@code loadedRoutes} is reachable only on a compensation re-run (the route is
   * already gone) and is skipped.
   *
   * <p>An NGSI_LD route always gets the switch labels and the {@code notification_allowlist} of its
   * named API from the payload. Without {@code NGSI_LD} sinks in the payload the route keeps the
   * rest of its guard configuration.
   */
  private void applyAuthStateToRoutes(
      RoutePayload payload,
      Map<String, Map<String, Object>> loadedRoutes,
      Map<String, Object> guardConfig) {
    for (Map.Entry<String, String> entry : payload.routeIds().entrySet()) {
      Map<String, Object> route = loadedRoutes.get(entry.getKey());
      if (route == null) {
        continue;
      }
      Map<String, Object> datasetGuard =
          guardConfig.isEmpty() ? NgsiLdGuardConfig.current(route) : guardConfig;
      authConfigurer.applyAuthState(
          route, NgsiLdGuardConfig.forRoute(datasetGuard, payload, entry.getKey()));
      if (!NgsiLdGuardConfig.current(route).isEmpty()) {
        NgsiLdGuardConfig.applySwitches(route, NgsiLdGuardConfig.switches(payload, entry.getKey()));
      }
      adminClient.putRoute(entry.getValue(), route, "UPDATE route");
    }
  }

  /** The {@code ngsi-ld-guard} configuration of each loaded route that has one, by slug. */
  private static Map<String, Object> guardConfigsBySlug(
      Map<String, Map<String, Object>> loadedRoutes) {
    Map<String, Object> bySlug = new LinkedHashMap<>();
    loadedRoutes.forEach(
        (slug, route) -> {
          Map<String, Object> guard = NgsiLdGuardConfig.current(route);
          if (!guard.isEmpty()) {
            bySlug.put(slug, guard);
          }
        });
    return bySlug;
  }

  /**
   * The compensation data of UPDATE_ROUTE, read before any change: RESTORE_ROUTE puts the guard
   * configuration and the switch labels of before the update back.
   */
  private static Map<String, Object> updateCompensation(
      Map<String, String> routeIds,
      String serviceId,
      Map<String, Map<String, Object>> loadedRoutes) {
    Map<String, Object> compensationData = new HashMap<>();
    compensationData.put(KEY_ROUTE_IDS, routeIds);
    compensationData.put(KEY_SERVICE_ID, serviceId);
    Map<String, Object> guardBefore = guardConfigsBySlug(loadedRoutes);
    if (!guardBefore.isEmpty()) {
      compensationData.put(KEY_GUARD_BEFORE, guardBefore);
    }
    Map<String, Object> switchesBefore = switchesBySlug(loadedRoutes);
    if (!switchesBefore.isEmpty()) {
      compensationData.put(KEY_SWITCHES_BEFORE, switchesBefore);
    }
    return compensationData;
  }

  /** The switch labels of each loaded route that has them, by slug. */
  private static Map<String, Object> switchesBySlug(Map<String, Map<String, Object>> loadedRoutes) {
    Map<String, Object> bySlug = new LinkedHashMap<>();
    loadedRoutes.forEach(
        (slug, route) -> {
          Map<String, String> switches = NgsiLdGuardConfig.currentSwitches(route);
          if (!switches.isEmpty()) {
            bySlug.put(slug, switches);
          }
        });
    return bySlug;
  }

  /** The switch labels of a slug saved by UPDATE_ROUTE, or empty to keep the current ones. */
  @SuppressWarnings("unchecked")
  private static Map<String, String> switchesBefore(SagaCommandMessage command, String slug) {
    if (command.payload().get(KEY_SWITCHES_BEFORE) instanceof Map<?, ?> bySlug
        && bySlug.get(slug) instanceof Map<?, ?> switches) {
      return (Map<String, String>) switches;
    }
    return Map.of();
  }

  /** The guard configuration of a slug saved by UPDATE_ROUTE, or empty to keep the current one. */
  @SuppressWarnings("unchecked")
  private static Map<String, Object> guardBefore(SagaCommandMessage command, String slug) {
    if (command.payload().get(KEY_GUARD_BEFORE) instanceof Map<?, ?> bySlug
        && bySlug.get(slug) instanceof Map<?, ?> guard) {
      return (Map<String, Object>) guard;
    }
    return Map.of();
  }

  /** Loads every target route via the Admin API; absent routes (404) are simply not in the map. */
  private Map<String, Map<String, Object>> loadTargetRoutes(Map<String, String> routeIds) {
    Map<String, Map<String, Object>> loadedRoutes = new LinkedHashMap<>();
    for (Map.Entry<String, String> entry : routeIds.entrySet()) {
      adminClient
          .readRoute(entry.getValue())
          .ifPresent(route -> loadedRoutes.put(entry.getKey(), route));
    }
    return loadedRoutes;
  }

  private SagaCommandResult handleDeleteRoute(SagaCommandMessage command) {
    String serviceId = requireString(command, KEY_SERVICE_ID);
    RoutePayload payload = RoutePayload.decode(command);
    Map<String, String> routeIds = new LinkedHashMap<>(payload.routeIds());

    // Heal namedApis ↔ routeIds drift on teardown (MR !547 review finding 5): a named API whose
    // persisted routeId was lost may still have a live gateway route under its deterministic id.
    // DELETE is 404-tolerant, so deriving and deleting is safe — a leftover route is worse (a
    // formerly-private route surviving unrelease would stay reachable).
    List<String> derivedSlugs = payload.slugsWithoutRouteId();
    for (String slug : derivedSlugs) {
      routeIds.put(slug, NamedApiHelper.derive(serviceId, slug));
    }
    if (!derivedSlugs.isEmpty()) {
      log.warn(
          "DELETE_ROUTE: {} named API(s) without a persisted routeId (slugs={}) — deleting the"
              + " derived deterministic route id(s) instead of leaving potential orphans. saga={}",
          derivedSlugs.size(),
          Encode.forJava(String.join(",", derivedSlugs)),
          Encode.forJava(command.sagaId()));
    }

    if (routeIds.isEmpty()) {
      // No named-API routes for this dataset → nothing to tear down (no routes and no shared
      // upstream were provisioned; the legacy single dataset-level route was removed, see
      // CREATE_ROUTE). Clean no-op.
      log.info(
          "DELETE_ROUTE: empty routeIds (dataset has no named-API routes) — nothing to delete."
              + " saga={}",
          Encode.forJava(command.sagaId()));
    } else {
      // Per-named-API model: delete every slug route, then the dataset upstream(s).
      payload.logRouteIdDivergence(serviceId, command.sagaId());
      int routesRemoved = 0;
      for (Map.Entry<String, String> entry : routeIds.entrySet()) {
        if (adminClient.deleteRoute(entry.getValue(), "DELETE route")) {
          routesRemoved++;
        }
      }
      // The DELETE payload carries no per-slug standard, so attempt the FROST, the map-server and
      // the NGSI-LD broker upstream; deletes are 404-tolerant, so one that was never created is a
      // no-op.
      adminClient.deleteUpstream(serviceId, "DELETE upstream");
      adminClient.deleteUpstream(RouteUpstreams.owsUpstreamId(serviceId), "DELETE map upstream");
      adminClient.deleteUpstream(
          RouteUpstreams.ngsiLdUpstreamId(serviceId), "DELETE ngsi-ld upstream");
      log.info(
          "APISIX routes deleted: serviceId={}, slugs={}, removed={}/{}, saga={}",
          Encode.forJava(serviceId),
          Encode.forJava(String.join(",", routeIds.keySet())),
          routesRemoved,
          routeIds.size(),
          Encode.forJava(command.sagaId()));
      // A forward DELETE (not a compensation re-run) that found NONE of its target routes is
      // suspicious — most likely the persisted routeIds don't match what was provisioned (id
      // mismatch). Nothing was torn down, yet we report success; surface it so it isn't silent.
      if (!COMPENSATE_STEP.equals(command.type()) && routesRemoved == 0) {
        log.warn(
            "DELETE_ROUTE removed none of the {} target route(s) for serviceId={} (slugs={}) —"
                + " possible routeId mismatch; gateway routes may remain. saga={}",
            routeIds.size(),
            Encode.forJava(serviceId),
            Encode.forJava(String.join(",", routeIds.keySet())),
            Encode.forJava(command.sagaId()));
      }
    }

    return COMPENSATE_STEP.equals(command.type())
        ? SagaCommandResult.compensationSuccess(command.sagaId(), command.stepId())
        : SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
  }

  private SagaCommandResult handleRestoreRoute(SagaCommandMessage command) {
    String serviceId = requireString(command, KEY_SERVICE_ID);
    RoutePayload payload = RoutePayload.decode(command);
    Map<String, String> routeIds = payload.routeIds();

    if (routeIds.isEmpty()) {
      // No named-API routes for this dataset → nothing to restore (the legacy single dataset-level
      // route was removed, see CREATE_ROUTE). Clean no-op.
      log.info(
          "RESTORE_ROUTE: empty routeIds (dataset has no named-API routes) — nothing to restore."
              + " saga={}",
          Encode.forJava(command.sagaId()));
      return SagaCommandResult.compensationSuccess(command.sagaId(), command.stepId());
    }

    // Per-named-API model: re-apply the protected auth state to each slug route. Routes are always
    // protected (open-data access is an OPA per-request decision), so a rollback restores the same
    // protected shape. Idempotent compensation: if a route is already gone, there is nothing to
    // restore — skip it rather than failing the rollback (the route may have been removed by a
    // concurrent delete or a re-run of this compensation step).
    payload.logRouteIdDivergence(serviceId, command.sagaId());
    for (Map.Entry<String, String> entry : routeIds.entrySet()) {
      Optional<Map<String, Object>> route = adminClient.readRoute(entry.getValue());
      if (route.isEmpty()) {
        log.info(
            "RESTORE route — route {} already absent, skipping", Encode.forJava(entry.getValue()));
        continue;
      }
      authConfigurer.applyAuthState(route.get(), guardBefore(command, entry.getKey()));
      NgsiLdGuardConfig.applySwitches(route.get(), switchesBefore(command, entry.getKey()));
      adminClient.putRoute(entry.getValue(), route.get(), "RESTORE route");
    }
    log.info(
        "APISIX routes restored: slugs={}, saga={}",
        Encode.forJava(String.join(",", routeIds.keySet())),
        Encode.forJava(command.sagaId()));
    return SagaCommandResult.compensationSuccess(command.sagaId(), command.stepId());
  }
}
