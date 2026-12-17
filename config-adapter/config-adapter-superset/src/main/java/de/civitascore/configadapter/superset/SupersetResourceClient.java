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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.exception.RetryableAdapterException;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.owasp.encoder.Encode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Superset REST operations for maintaining physical datasets and dashboards — shared by {@link
 * SupersetSagaHandler}. One Superset database connection for the installation (default name {@code
 * CORE}, see {@code superset.trino.database-name}), one schema per dataset.
 *
 * <p>Authentication (login + CSRF token) is handled by {@link SupersetSession}; this class re-runs
 * a request once via {@link SupersetSession#authenticate()} on a 401, then surfaces any other
 * non-2xx response as a {@link SagaApiException}. Dataset create is idempotent only for the 422
 * that actually means "already provisioned" — one whose schema/table matches an existing dataset;
 * any other 422 (e.g. Superset failing to introspect the table through its underlying connection)
 * is surfaced as a failure rather than silently treated as a success. An existing dashboard with
 * the CORE dashboard id as UUID is adopted only when the service account created it. All DELETE
 * operations are idempotent (404 is a no-op).
 */
final class SupersetResourceClient {

  private static final Logger LOG = LoggerFactory.getLogger(SupersetResourceClient.class);

  private static final String AUTH_HEADER = "Authorization";
  private static final String CSRF_HEADER = "X-CSRFToken";
  private static final String DATASET_CREATOR_ROLE = "CORE Dashboard Dataset Creator";
  // Package-visible: SupersetSagaHandler builds the extraFields map these key names go into.
  static final String CIVITAS_DATASET_ID_KEY = "civitasDatasetId";
  static final String FROST_VIEW_KEY = "frostView";

  private final Client client;
  private final SupersetSession session;
  private final String baseUrl;
  private volatile int trinoDatabaseId;
  private final TrinoDatabaseConfig trinoDatabaseConfig;
  private final ObjectMapper objectMapper = new ObjectMapper();
  // A dataset release can sync several datasets and dashboards for the same CORE groups while
  // Superset applies a strict request rate limit, so group subjects are resolved once per saga
  // command. The cache is cleared before every command (see clearCaches()): a group that was
  // deleted and recreated in Superset gets a new subject id, and a long-lived cache would keep
  // assigning the stale one.
  private final ConcurrentMap<String, List<Integer>> editorSubjectIdsByGroupSet =
      new ConcurrentHashMap<>();
  // The Subjects of all CORE groups, read with one request per command instead of one per group.
  private Map<String, List<Integer>> coreGroupSubjects;

  // Superset limits the request rate per client address. A 429 waits for Retry-After, or for a
  // growing pause without it, and sends the request again.
  static final int MAX_RATE_LIMIT_RETRIES = 6;
  private static final long RATE_LIMIT_BASE_DELAY_MS = 500;
  private static final long RATE_LIMIT_MAX_DELAY_MS = 30_000;
  // The saga step runs in the Kafka poll thread, so all rate-limit pauses of one step (all its
  // attempts together) have a limit. Then the step fails with a retryable error.
  static final long RATE_LIMIT_BUDGET_MS = 60_000;
  private Sleeper sleeper = Thread::sleep;
  private final AtomicLong rateLimitWaitedMs = new AtomicLong();
  private String rateLimitBudgetKey;

  private static final int PAGE_SIZE = 100;

  private static final String CORE_GROUP_DESCRIPTION_PREFIX = "Managed by CIVITAS CORE; group id=";

  SupersetResourceClient(
      Client client,
      SupersetSession session,
      String baseUrl,
      TrinoDatabaseConfig trinoDatabaseConfig) {
    this(client, session, baseUrl, Objects.requireNonNull(trinoDatabaseConfig), 0);
  }

  /**
   * For tests: a client whose CORE connection id is already known, so that tests of dataset and
   * dashboard calls need no connection configuration.
   */
  SupersetResourceClient(
      Client client, SupersetSession session, String baseUrl, int knownTrinoDatabaseId) {
    this(client, session, baseUrl, null, knownTrinoDatabaseId);
  }

  private SupersetResourceClient(
      Client client,
      SupersetSession session,
      String baseUrl,
      TrinoDatabaseConfig trinoDatabaseConfig,
      int trinoDatabaseId) {
    this.client = client;
    this.session = session;
    this.baseUrl = baseUrl;
    this.trinoDatabaseId = trinoDatabaseId;
    this.trinoDatabaseConfig = trinoDatabaseConfig;
  }

  /** Ensure the CORE Trino connection exists and return its current Superset ID. */
  synchronized int ensureTrinoDatabase() {
    if (trinoDatabaseConfig == null) {
      // Only the test constructor leaves the configuration out.
      return trinoDatabaseId;
    }

    JsonNode databases = listDatabases();
    Integer databaseId = findDatabaseId(databases, trinoDatabaseConfig.databaseName());
    boolean created = false;
    Map<String, Object> body = trinoDatabaseConfig.toSupersetPayload();
    if (databaseId == null) {
      Response response = null;
      try {
        response = postJson("/api/v1/database/", body);
        if (response.getStatus() == 422) {
          // Another adapter replica may have created CORE at the same time. Re-read and reconcile.
          closeQuietly(response);
          response = null;
          databaseId = findDatabaseId(listDatabases(), trinoDatabaseConfig.databaseName());
          if (databaseId == null) {
            throw new SagaApiException(
                "Superset rejected creation of the CORE Trino database connection", 422);
          }
        } else {
          if (response.getStatus() >= 400) {
            // Superset can echo submitted database fields in validation errors. Do not expose a
            // Trino password embedded in sqlalchemy_uri through saga logs or error responses.
            throw new SagaApiException(
                "Superset could not create the CORE Trino database connection (HTTP "
                    + response.getStatus()
                    + ")",
                response.getStatus());
          }
          databaseId = parseId(response, "database");
          created = true;
        }
      } finally {
        closeQuietly(response);
      }
    }

    if (databaseId == null || databaseId <= 0) {
      throw new SagaApiException("Superset CORE Trino database ID could not be resolved", 503);
    }

    // Rewriting the connection on every dataset saga invalidates Superset's generated permission
    // resources on some versions, so it is only rewritten when it differs from the configuration
    // (e.g. a rotated Trino password or a new URL).
    if (created || trinoDatabaseConfig.matches(storedConfigFingerprint(databaseId))) {
      this.trinoDatabaseId = databaseId;
      return databaseId;
    }

    Response response = null;
    try {
      response = putJson("/api/v1/database/" + databaseId, body);
      if (response.getStatus() >= 400) {
        throw new SagaApiException(
            "Superset could not reconcile the CORE Trino database connection (HTTP "
                + response.getStatus()
                + ")",
            response.getStatus());
      }
      this.trinoDatabaseId = databaseId;
      LOG.info(
          "Reconciled Superset Trino database connection {}",
          Encode.forJava(trinoDatabaseConfig.databaseName()));
      return databaseId;
    } finally {
      closeQuietly(response);
    }
  }

  /** Drops per-command caches. Called before every saga command. */
  synchronized void clearCaches() {
    editorSubjectIdsByGroupSet.clear();
    coreGroupSubjects = null;
  }

  /**
   * Starts the rate-limit budget of a saga step. The attempts of one step send the same command
   * message id and share one budget; a new message id gets a new budget.
   */
  synchronized void startRateLimitBudget(String commandMessageId) {
    if (!Objects.equals(commandMessageId, rateLimitBudgetKey)) {
      rateLimitBudgetKey = commandMessageId;
      rateLimitWaitedMs.set(0);
    }
  }

  /** For tests: replaces the pause between rate-limited requests. */
  void setSleeper(Sleeper sleeper) {
    this.sleeper = sleeper;
  }

  /**
   * Reads every page of a Superset list endpoint. A single large page silently truncates once an
   * installation has more entries than the page size, so lists are always paged to the end.
   */
  private ArrayNode listAll(String path, String operation) {
    ArrayNode all = objectMapper.createArrayNode();
    for (int page = 0; ; page++) {
      String query = "(page:" + page + ",page_size:" + PAGE_SIZE + ")";
      Response response = null;
      try {
        response = getJson(path, Map.of("q", query));
        if (response.getStatus() >= 400) {
          throw new SagaApiException(
              "Superset could not " + operation + " (HTTP " + response.getStatus() + ")",
              response.getStatus());
        }
        JsonNode body = readTree(response);
        JsonNode result = body.path("result");
        result.forEach(all::add);
        int total = body.path("count").asInt(0);
        if (result.isEmpty() || all.size() >= total) {
          return all;
        }
      } finally {
        closeQuietly(response);
      }
    }
  }

  private JsonNode listDatabases() {
    return listAll("/api/v1/database/", "list database connections");
  }

  private Integer findDatabaseId(JsonNode databases, String databaseName) {
    for (JsonNode database : databases) {
      if (databaseName.equals(database.path("database_name").asText())
          && database.path("id").canConvertToInt()) {
        return database.path("id").asInt();
      }
    }
    return null;
  }

  /** Ensure the least-privilege role used by dashboard editor groups can create datasets. */
  synchronized void ensureDatasetCreatorRole(int databaseId) {
    int roleId = findDatasetCreatorRoleIdOrNull();
    if (roleId == 0) {
      Response response = null;
      try {
        response = postJson("/api/v1/security/roles/", Map.of("name", DATASET_CREATOR_ROLE));
        if (response.getStatus() == 422 || response.getStatus() == 409) {
          closeQuietly(response);
          response = null;
          roleId = findDatasetCreatorRoleIdOrNull();
        } else {
          checkStatus(response, "create Superset dashboard dataset creator role");
          roleId = parseId(response, "role");
        }
      } finally {
        closeQuietly(response);
      }
    }
    if (roleId <= 0) {
      throw new SagaApiException(
          "Superset dashboard dataset creator role could not be resolved", 503);
    }
    final int resolvedRoleId = roleId;

    JsonNode database = getDatabase(databaseId);
    String databasePermission = database.path("result").path("perm").asText();
    if (databasePermission.isBlank()) {
      // Superset 7 formats the database permission menu as [name].(id:id).
      databasePermission = "[" + trinoDatabaseConfig.databaseName() + "].(id:" + databaseId + ")";
    }
    Map<String, String> required =
        Map.of("database_access", databasePermission, "can_write", "Dataset");
    Map<String, Integer> desiredPermissions = findPermissionViewMenuIds(required);

    Set<Integer> existingPermissionIds = getRolePermissionIds(resolvedRoleId);
    List<Integer> missingPermissionIds =
        desiredPermissions.values().stream()
            .filter(id -> !existingPermissionIds.contains(id))
            .toList();
    if (!missingPermissionIds.isEmpty()) {
      // Superset replaces the permission list of the role with the list it receives. Send the
      // existing permissions too, so that the role keeps them.
      List<Integer> permissionIds = new ArrayList<>(existingPermissionIds);
      permissionIds.addAll(missingPermissionIds);
      Response response = null;
      try {
        response =
            postJson(
                "/api/v1/security/roles/" + resolvedRoleId + "/permissions",
                Map.of("permission_view_menu_ids", permissionIds));
        checkStatus(response, "grant Superset dashboard dataset creator permissions");
      } finally {
        closeQuietly(response);
      }
    }
  }

  /**
   * The configuration fingerprint the adapter stored in the connection's {@code extra}, or {@code
   * null} when the connection has no fingerprint, for example when it was created by hand.
   */
  private JsonNode storedConfigFingerprint(int databaseId) {
    String extra = getDatabase(databaseId).path("result").path("extra").asText("");
    if (extra.isBlank()) {
      return null;
    }
    try {
      JsonNode fingerprint = objectMapper.readTree(extra).path(TrinoDatabaseConfig.FINGERPRINT_KEY);
      return fingerprint.isObject() ? fingerprint : null;
    } catch (Exception e) {
      return null;
    }
  }

  private JsonNode getDatabase(int databaseId) {
    Response response = null;
    try {
      response = getJson("/api/v1/database/" + databaseId, Map.of());
      checkStatus(response, "get CORE Trino database connection");
      return readTree(response);
    } finally {
      closeQuietly(response);
    }
  }

  private Map<String, Integer> findPermissionViewMenuIds(Map<String, String> desired) {
    Map<String, Integer> found = new LinkedHashMap<>();
    for (int page = 0; ; page++) {
      String query = "(page:" + page + ",page_size:100)";
      Response response = null;
      try {
        response = getJson("/api/v1/security/permissions-resources/", Map.of("q", query));
        checkStatus(response, "list Superset permission resources");
        JsonNode body = readTree(response);
        JsonNode result = body.path("result");
        for (JsonNode permission : result) {
          String permissionName = permission.path("permission").path("name").asText();
          String viewMenuName = permission.path("view_menu").path("name").asText();
          String key = permissionName + "\u0000" + viewMenuName;
          if (desired.containsKey(permissionName)
              && desired.get(permissionName).equals(viewMenuName)
              && permission.path("id").canConvertToInt()) {
            found.put(key, permission.path("id").asInt());
          }
        }
        if (result.isEmpty() || (page + 1) * 100 >= body.path("count").asInt()) {
          break;
        }
      } finally {
        closeQuietly(response);
      }
    }
    for (Map.Entry<String, String> entry : desired.entrySet()) {
      if (!found.containsKey(entry.getKey() + "\u0000" + entry.getValue())) {
        throw new SagaApiException(
            "Required Superset permission is unavailable: "
                + entry.getKey()
                + " on "
                + Encode.forJava(entry.getValue()),
            503);
      }
    }
    Map<String, Integer> ordered = new LinkedHashMap<>();
    desired.forEach((permission, viewMenu) ->
        ordered.put(permission, found.get(permission + "\u0000" + viewMenu)));
    return ordered;
  }

  private Set<Integer> getRolePermissionIds(int roleId) {
    Response response = null;
    try {
      response = getJson("/api/v1/security/roles/" + roleId + "/permissions/", Map.of());
      checkStatus(response, "list dashboard dataset creator permissions");
      Set<Integer> ids = new LinkedHashSet<>();
      for (JsonNode permission : readTree(response).path("result")) {
        if (permission.path("id").canConvertToInt()) {
          ids.add(permission.path("id").asInt());
        }
      }
      return ids;
    } finally {
      closeQuietly(response);
    }
  }

  private int findDatasetCreatorRoleIdOrNull() {
    for (JsonNode role : listAll("/api/v1/security/roles/", "list roles")) {
      if (DATASET_CREATOR_ROLE.equals(role.path("name").asText())
          && role.path("id").canConvertToInt()) {
        return role.path("id").asInt();
      }
    }
    return 0;
  }

  /** Immutable, secret-bearing connection settings. Never log or render this value. */
  record TrinoDatabaseConfig(
      String databaseName,
      URI url,
      String username,
      String password,
      String catalog,
      String schema,
      String httpScheme,
      boolean verifyTls,
      String serverCert) {

    /** A connection that trusts the default CA certificates of Superset. */
    TrinoDatabaseConfig(
        String databaseName,
        URI url,
        String username,
        String password,
        String catalog,
        String schema,
        String httpScheme,
        boolean verifyTls) {
      this(databaseName, url, username, password, catalog, schema, httpScheme, verifyTls, null);
    }

    TrinoDatabaseConfig {
      if (serverCert != null && serverCert.isBlank()) {
        serverCert = null;
      }
      if (databaseName == null
          || databaseName.isBlank()
          || url == null
          || url.getHost() == null
          || url.getUserInfo() != null
          || url.getQuery() != null
          || url.getFragment() != null
          || (url.getRawPath() != null
              && !url.getRawPath().isBlank()
              && !"/".equals(url.getRawPath()))
          || username == null
          || username.isBlank()
          || catalog == null
          || catalog.isBlank()
          || schema == null
          || schema.isBlank()
          || httpScheme == null
          || httpScheme.isBlank()) {
        throw new IllegalArgumentException("Superset Trino connection configuration is incomplete");
      }
      if (!httpScheme.equals("https") && !httpScheme.equals("http")) {
        throw new IllegalArgumentException("Superset Trino HTTP scheme must be http or https");
      }
      if ((!"https".equals(url.getScheme()) && !"http".equals(url.getScheme()))
          || !httpScheme.equals(url.getScheme())) {
        throw new IllegalArgumentException("Superset Trino URL scheme does not match http-scheme");
      }
      if (serverCert != null && (!httpScheme.equals("https") || !verifyTls)) {
        throw new IllegalArgumentException(
            "Superset Trino server certificate needs http-scheme https and tls-verify true");
      }
    }

    /** Key in the connection's {@code extra} holding the adapter's configuration fingerprint. */
    static final String FINGERPRINT_KEY = "civitas_config_fingerprint";

    private static final int FINGERPRINT_ITERATIONS = 120_000;

    /**
     * Version of the fixed settings in {@link #toSupersetPayload()}. It is part of the fingerprint.
     * Raise it when these settings change, so that the adapter rewrites existing connections.
     */
    private static final String PAYLOAD_VERSION = "4";

    @Override
    public String toString() {
      return "TrinoDatabaseConfig[databaseName=" + databaseName + ", password=<redacted>]";
    }

    /**
     * Whether a stored fingerprint ({@code {"salt": ..., "hash": ...}}) was computed from exactly
     * this configuration. The password is part of the input, so a rotated password is detected
     * without ever storing or comparing it in plain text: the fingerprint is salted PBKDF2.
     */
    boolean matches(JsonNode stored) {
      if (stored == null) {
        return false;
      }
      String salt = stored.path("salt").asText("");
      String hash = stored.path("hash").asText("");
      if (salt.isBlank() || hash.isBlank()) {
        return false;
      }
      return MessageDigest.isEqual(
          hash.getBytes(StandardCharsets.UTF_8),
          fingerprint(salt).getBytes(StandardCharsets.UTF_8));
    }

    private String fingerprint(String salt) {
      String canonical =
          String.join(
              "\u0000",
              PAYLOAD_VERSION,
              databaseName,
              url.toString(),
              username,
              password == null ? "" : password,
              catalog,
              schema,
              httpScheme,
              String.valueOf(verifyTls),
              serverCert == null ? "" : serverCert);
      try {
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] derived =
            factory
                .generateSecret(
                    new PBEKeySpec(
                        canonical.toCharArray(),
                        Base64.getDecoder().decode(salt),
                        FINGERPRINT_ITERATIONS,
                        256))
                .getEncoded();
        return Base64.getEncoder().encodeToString(derived);
      } catch (IllegalArgumentException e) {
        return ""; // Malformed stored salt: never matches, so the connection is rewritten.
      } catch (java.security.GeneralSecurityException e) {
        throw new SagaApiException("Could not fingerprint Superset Trino connection settings", 500);
      }
    }

    private Map<String, String> newFingerprint() {
      byte[] saltBytes = new byte[16];
      new SecureRandom().nextBytes(saltBytes);
      String salt = Base64.getEncoder().encodeToString(saltBytes);
      return Map.of("salt", salt, "hash", fingerprint(salt));
    }

    Map<String, Object> toSupersetPayload() {
      String user = encodeUriPart(username);
      String userInfo = user;
      if (password != null && !password.isBlank()) {
        userInfo += ":" + encodeUriPart(password);
      }
      String sqlalchemyUri =
          "trino://"
              + userInfo
              + "@"
              + url.getRawAuthority()
              + "/"
              + encodeUriPart(catalog)
              + "/"
              + encodeUriPart(schema);
      Map<String, Object> connectArgs = new LinkedHashMap<>();
      connectArgs.put("http_scheme", httpScheme);
      connectArgs.put("verify", verifyTls);
      if ("http".equals(httpScheme)) {
        // From trino 0.340.0 on, the client sends no password over plain HTTP unless this option
        // is set. With http, the deployment encrypts the connection below HTTP (Linkerd mTLS).
        connectArgs.put("allow_insecure_auth", true);
      }
      String extra;
      try {
        extra =
            new ObjectMapper()
                .writeValueAsString(
                    Map.of(
                        "metadata_params",
                        Map.of(),
                        "engine_params",
                        Map.of("connect_args", connectArgs),
                        "metadata_cache_timeout",
                        Map.of(),
                        "schemas_allowed_for_file_upload",
                        List.of(),
                        // The connection impersonates the user, and OPA in Trino decides per
                        // user. The user must be part of the cache key of query results, or
                        // Superset gives the cached rows of one user to another user without a
                        // Trino query (civitas-core-deployment#469).
                        "per_user_caching",
                        true,
                        FINGERPRINT_KEY,
                        newFingerprint()));
      } catch (Exception e) {
        throw new SagaApiException("Could not encode Superset Trino connection settings", 500);
      }
      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("database_name", databaseName);
      payload.put("sqlalchemy_uri", sqlalchemyUri);
      payload.put("extra", extra);
      payload.put("expose_in_sqllab", true);
      payload.put("allow_run_async", false);
      payload.put("allow_file_upload", false);
      payload.put("allow_ctas", false);
      payload.put("allow_cvas", false);
      payload.put("allow_dml", false);
      payload.put("force_ctas_schema", null);
      payload.put("impersonate_user", true);
      if (serverCert != null) {
        // Superset then connects with https and verifies Trino against this CA certificate.
        payload.put("server_cert", serverCert);
      }
      return payload;
    }

    private static String encodeUriPart(String value) {
      return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
  }

  // ── Dashboard ────────────────────────────────────────────────────────────

  /**
   * Creates the dashboard or adopts the one with the CORE dashboard id as UUID, and returns its id.
   *
   * <p>CORE owns the publication state. A {@code published} of {@code null} creates a draft and
   * keeps the state of an adopted dashboard. Superset lets only this service account change {@code
   * published}.
   *
   * <p>Does not stamp {@code civitasDatasetId} anywhere on the Superset side: authorization
   * resolves which Civitas dataset a dashboard belongs to via the platform's own {@code
   * Dashboard.dataSet} relationship (authz-repository's {@code DashboardDatasetService}, keyed on
   * this dashboard's Superset id), not by reading anything back from Superset. A Superset-side copy
   * would only ever be as reliable as this write path and Superset's own schema validation.
   *
   * <p>When CORE editor groups are supplied, they are resolved to Superset Subject ids and sent in
   * {@code editors}. Superset's create schema expects Subject ids, not user or group ids.
   */
  int createDashboard(
      String coreDashboardId,
      String title,
      String description,
      List<String> editorGroupIds,
      List<String> viewerGroupIds,
      boolean publicAccess,
      Boolean published) {
    Map<String, Object> body = new LinkedHashMap<>();
    if (coreDashboardId != null) {
      Integer existingId = findDashboardByUuid(coreDashboardId);
      if (existingId != null
          && syncDashboardAccess(
              existingId,
              title,
              description,
              editorGroupIds,
              viewerGroupIds,
              publicAccess,
              published)) {
        return existingId;
      }
      body.put("uuid", coreDashboardId);
    }
    body.put("dashboard_title", title);
    body.put("description", description);
    body.put("published", Boolean.TRUE.equals(published));
    body.put("editors", resolveEditorSubjectIds(editorGroupIds));
    body.put("viewers", resolveViewerSubjectIds(viewerGroupIds, publicAccess));

    Response response = null;
    try {
      response = postJson("/api/v1/dashboard/", body);
      checkStatus(response, "create dashboard");
      int dashboardId = parseId(response, "dashboard");
      LOG.info("Created Superset dashboard id={} for title={}", dashboardId, Encode.forJava(title));
      return dashboardId;
    } finally {
      closeQuietly(response);
    }
  }

  /**
   * Finds the dashboard with the CORE dashboard id as UUID. Any Superset user who can write
   * dashboards can set the UUID. So a dashboard that the service account did not create is never
   * adopted: the step fails and the adapter logs a security event.
   *
   * @return the dashboard id, or {@code null} when Superset has no dashboard with this UUID
   */
  Integer findDashboardByUuid(String dashboardUuid) {
    JsonNode dashboard = findDashboardNodeByUuid(dashboardUuid);
    if (dashboard == null) {
      return null;
    }
    int dashboardId = dashboard.path("id").asInt();
    if (!createdByServiceAccount(dashboard)) {
      throw foreignDashboard(dashboardUuid, dashboardId, "adopt");
    }
    return dashboardId;
  }

  private JsonNode findDashboardNodeByUuid(String dashboardUuid) {
    Response response = null;
    Map<String, String> query =
        Map.of(
            "q",
            "(filters:!((col:uuid,opr:eq,value:"
                + risonString(dashboardUuid)
                + ")),page:0,page_size:1)");
    try {
      response = getJson("/api/v1/dashboard/", query);
      checkStatus(response, "find dashboard");
      JsonNode result = readTree(response).path("result");
      return result.isEmpty() ? null : result.get(0);
    } finally {
      closeQuietly(response);
    }
  }

  private boolean createdByServiceAccount(JsonNode dashboard) {
    Integer serviceUserId = session.getUserId();
    if (serviceUserId == null) {
      throw new SagaApiException("Superset service account id could not be resolved", 503);
    }
    JsonNode creatorId = dashboard.path("created_by").path("id");
    return creatorId.canConvertToInt() && creatorId.asInt() == serviceUserId;
  }

  private SagaApiException foreignDashboard(String dashboardUuid, int dashboardId, String action) {
    logForeignDashboard(dashboardUuid, dashboardId, action);
    return new SagaApiException(
        "Superset dashboard with the CORE dashboard id was not created by CORE", 409);
  }

  private static void logForeignDashboard(String dashboardUuid, int dashboardId, String action) {
    LOG.error(
        "Security event: Superset dashboard id={} with CORE dashboard uuid={} was not created by"
            + " the service account; refusing to {} it",
        dashboardId,
        Encode.forJava(dashboardUuid),
        action);
  }

  /**
   * Deletes the dashboard with the CORE dashboard id as UUID, and its unused charts. CORE sends the
   * UUID when a failed run created the dashboard and CORE never got its Superset id. A dashboard
   * that the service account did not create stays: the adapter logs a security event and does not
   * delete the content of a user. Idempotent: no dashboard with this UUID is a no-op.
   */
  void deleteDashboardByUuid(String dashboardUuid) {
    String uuid = UUID.fromString(dashboardUuid).toString();
    JsonNode dashboard = findDashboardNodeByUuid(uuid);
    if (dashboard == null) {
      LOG.info("Superset dashboard uuid={} already deleted (idempotent)", uuid);
      return;
    }
    int dashboardId = dashboard.path("id").asInt();
    if (!createdByServiceAccount(dashboard)) {
      logForeignDashboard(uuid, dashboardId, "delete");
      return;
    }
    deleteDashboardAndUnusedCharts(dashboardId);
  }

  /**
   * Restores a dashboard that was deleted in Superset. Superset only marks a deleted dashboard as
   * deleted and keeps its UUID, so a new dashboard with the same UUID is rejected. A restored
   * dashboard that the service account did not create is deleted again, and the step fails (see
   * {@link #findDashboardByUuid}).
   *
   * @return {@code true} when Superset restored the dashboard, {@code false} when it has no deleted
   *     dashboard with this UUID
   */
  boolean restoreDashboard(String dashboardUuid) {
    String uuid = UUID.fromString(dashboardUuid).toString();
    Response response = null;
    try {
      response = postJson("/api/v1/dashboard/" + uuid + "/restore", Map.of());
      if (response.getStatus() == 404) {
        return false;
      }
      checkStatus(response, "restore dashboard");
    } finally {
      closeQuietly(response);
    }
    JsonNode restored = findDashboardNodeByUuid(uuid);
    if (restored != null && !createdByServiceAccount(restored)) {
      int dashboardId = restored.path("id").asInt();
      deleteDashboard(dashboardId);
      throw foreignDashboard(uuid, dashboardId, "restore");
    }
    LOG.info("Restored deleted Superset dashboard uuid={}", uuid);
    return true;
  }

  /** Resolve CORE UUID group names to Superset Subject ids used by dashboard editor ACLs. */
  private List<Integer> resolveEditorSubjectIds(List<String> groupIds) {
    if (groupIds == null || groupIds.isEmpty()) {
      return List.of();
    }
    List<String> canonicalGroupIds = canonicalGroupIds(groupIds);
    String cacheKey = String.join(",", canonicalGroupIds);
    return editorSubjectIdsByGroupSet.computeIfAbsent(
        cacheKey, ignored -> resolveEditorSubjectIdsUncached(canonicalGroupIds));
  }

  private List<Integer> resolveViewerSubjectIds(List<String> groupIds, boolean publicAccess) {
    Set<Integer> subjectIds = new LinkedHashSet<>(resolveEditorSubjectIds(groupIds));
    if (publicAccess) {
      boolean publicRoleFound = false;
      Response response = null;
      try {
        response =
            getJson(
                "/api/v1/dashboard/related/viewers", Map.of("q", "(filter:Public,page_size:1000)"));
        checkStatus(response, "resolve Public viewer role");
        for (JsonNode subject : readTree(response).path("result")) {
          if ("Public".equals(subject.path("text").asText())
              && subject.path("extra").path("type").asInt() == 2
              && subject.path("value").canConvertToInt()) {
            subjectIds.add(subject.path("value").asInt());
            publicRoleFound = true;
          }
        }
        if (!publicRoleFound) {
          throw new SagaApiException("Superset Public role Subject was not found", 503);
        }
      } finally {
        closeQuietly(response);
      }
    }
    return List.copyOf(subjectIds);
  }

  /** Every Superset security group, wrapped as {@code {"result": [...]}} like a list response. */
  private JsonNode listSecurityGroups() {
    ObjectNode wrapper = objectMapper.createObjectNode();
    wrapper.set("result", listAll("/api/v1/security/groups/", "list groups"));
    return wrapper;
  }

  /**
   * Sets the CORE dataset-creator role on exactly the given CORE groups: groups in the set get the
   * role, every other group (CORE-managed or not) loses it. The set must be global — every group
   * that edits dashboards of any dataset — because the role is not scoped to one dataset.
   */
  void reconcileDatasetCreatorGroups(List<String> creatorGroupIds) {
    List<String> requested = creatorGroupIds == null ? List.of() : creatorGroupIds;
    Set<String> desiredNames = new LinkedHashSet<>();
    for (String groupId : canonicalGroupIds(requested)) {
      desiredNames.add("core-" + groupId);
    }
    int roleId = findDatasetCreatorRoleIdOrNull();
    if (roleId <= 0) {
      if (desiredNames.isEmpty()) {
        return; // Nothing to grant and nothing that could hold the role.
      }
      throw new SagaApiException("Superset role " + DATASET_CREATOR_ROLE + " was not found", 503);
    }
    if (!desiredNames.isEmpty()) {
      // Group shells must exist before the role can be attached.
      resolveEditorSubjectIds(List.copyOf(requested));
    }

    for (JsonNode group : listSecurityGroups().path("result")) {
      if (!group.path("id").canConvertToInt()) {
        continue;
      }
      String groupName = group.path("name").asText();
      Set<Integer> roleIds = new LinkedHashSet<>();
      for (JsonNode role : group.path("roles")) {
        if (role.path("id").canConvertToInt()) {
          roleIds.add(role.path("id").asInt());
        }
      }
      boolean changed =
          desiredNames.contains(groupName) ? roleIds.add(roleId) : roleIds.remove(roleId);
      if (!changed) {
        continue;
      }
      int groupIdValue = group.path("id").asInt();
      Map<String, Object> body = Map.of("roles", List.copyOf(roleIds));
      Response response = null;
      try {
        response = putJson("/api/v1/security/groups/" + groupIdValue, body);
        checkStatus(response, "reconcile CORE dataset creation for group");
        LOG.info(
            "{} CORE dataset creation for Superset group {}",
            desiredNames.contains(groupName) ? "Granted" : "Revoked",
            Encode.forJava(groupName));
      } finally {
        closeQuietly(response);
      }
    }
  }

  private List<String> canonicalGroupIds(List<String> groupIds) {
    return groupIds.stream()
        .map(groupId -> {
          try {
            return UUID.fromString(groupId).toString();
          } catch (IllegalArgumentException e) {
            throw new SagaApiException("Invalid CORE dashboard editor group id", 422);
          }
        })
        .distinct()
        .sorted()
        .toList();
  }

  private List<Integer> resolveEditorSubjectIdsUncached(List<String> groupIds) {
    boolean created = false;
    for (String groupId : groupIds) {
      if (!coreGroupSubjects().containsKey("core-" + groupId)) {
        ensureCoreGroup("core-" + groupId);
        created = true;
      }
    }
    if (created) {
      synchronized (this) {
        coreGroupSubjects = null;
      }
    }
    Set<Integer> subjectIds = new LinkedHashSet<>();
    for (String groupId : groupIds) {
      String groupName = "core-" + groupId;
      List<Integer> resolved = coreGroupSubjects().getOrDefault(groupName, List.of());
      if (resolved.isEmpty()) {
        throw new SagaApiException(
            "Superset group subject " + groupName + " could not be created or resolved", 503);
      }
      subjectIds.addAll(resolved);
    }
    return List.copyOf(subjectIds);
  }

  private synchronized Map<String, List<Integer>> coreGroupSubjects() {
    if (coreGroupSubjects == null) {
      coreGroupSubjects = readCoreGroupSubjects();
    }
    return coreGroupSubjects;
  }

  /**
   * The Subjects of all CORE-managed groups, by group name. Only a Subject whose description is the
   * CORE marker counts, so a user or a hand-made group with a similar name is never used. Superset
   * caps the page size of this endpoint, so the pages are read until {@code count} is reached.
   */
  private Map<String, List<Integer>> readCoreGroupSubjects() {
    Map<String, List<Integer>> byGroupName = new LinkedHashMap<>();
    int read = 0;
    for (int page = 0; ; page++) {
      Response response = null;
      try {
        response =
            getJson(
                "/api/v1/dashboard/related/editors",
                Map.of("q", "(filter:core-,page:" + page + ",page_size:" + PAGE_SIZE + ")"));
        checkStatus(response, "resolve dashboard editor groups");
        JsonNode body = readTree(response);
        JsonNode results = body.path("result");
        read += results.size();
        for (JsonNode result : results) {
          String description = result.path("extra").path("secondary_label").asText();
          if (result.path("value").canConvertToInt()
              && description.startsWith(CORE_GROUP_DESCRIPTION_PREFIX)) {
            String groupName =
                "core-" + description.substring(CORE_GROUP_DESCRIPTION_PREFIX.length());
            byGroupName
                .computeIfAbsent(groupName, ignored -> new ArrayList<>())
                .add(result.path("value").asInt());
          }
        }
        if (results.isEmpty() || read >= body.path("count").asInt(0)) {
          return byGroupName;
        }
      } finally {
        closeQuietly(response);
      }
    }
  }

  /** Create the CORE group shell in Superset so its Subject exists before editor ACL creation. */
  private void ensureCoreGroup(String groupName) {
    Map<String, Object> group = new LinkedHashMap<>();
    group.put("name", groupName);
    group.put("label", groupName);
    group.put("description", CORE_GROUP_DESCRIPTION_PREFIX + groupName.substring(5));
    group.put("roles", List.of());
    Response response = null;
    try {
      response = postJson("/api/v1/security/groups/", group);
      if (response.getStatus() == 422) {
        return; // A concurrent dashboard sync created the same CORE group.
      }
      checkStatus(response, "create CORE group subject");
    } finally {
      closeQuietly(response);
    }
  }

  /**
   * Synchronizes title, description, editors, viewers and, when {@code published} is not {@code
   * null}, the publication state from CORE. Returns {@code false} if the dashboard no longer exists
   * in Superset (404).
   */
  boolean syncDashboardAccess(
      int dashboardId,
      String title,
      String description,
      List<String> editorGroupIds,
      List<String> viewerGroupIds,
      boolean publicAccess,
      Boolean published) {
    List<Integer> editorIds = resolveEditorSubjectIds(editorGroupIds);
    List<Integer> viewerIds = resolveViewerSubjectIds(viewerGroupIds, publicAccess);
    Response response = null;
    try {
      response = getJson("/api/v1/dashboard/" + dashboardId, Map.of());
      if (response.getStatus() == 404) {
        LOG.info("Superset dashboard id={} not found for editor sync (drift)", dashboardId);
        return false;
      }
      checkStatus(response, "get dashboard access");
    } finally {
      closeQuietly(response);
    }

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("dashboard_title", title);
    body.put("description", description);
    body.put("editors", editorIds);
    body.put("viewers", viewerIds);
    if (published != null) {
      body.put("published", published);
    }
    response = null;
    try {
      response = putJson("/api/v1/dashboard/" + dashboardId, body);
      if (response.getStatus() == 404) {
        LOG.info("Superset dashboard id={} not found for editor sync (drift)", dashboardId);
        return false;
      }
      checkStatus(response, "sync dashboard editors");
      LOG.info(
          "Synced title and {} editor(s) for Superset dashboard id={}",
          editorIds.size(),
          dashboardId);
      return true;
    } catch (SagaApiException e) {
      throw e;
    } catch (Exception e) {
      throw new SagaApiException(
          "Could not update Superset dashboard editors: " + e.getMessage(), 500);
    } finally {
      closeQuietly(response);
    }
  }

  /**
   * Withdraws the publication of a dashboard after an unrelease of its dataset: sets {@code
   * published} to false and removes the Public role from the viewers. The dashboard, its charts and
   * the other viewers stay, so a later release can publish it again. Returns {@code false} if the
   * dashboard no longer exists in Superset (404).
   */
  boolean unpublishDashboard(int dashboardId) {
    List<Integer> viewerIds = new ArrayList<>();
    Response response = null;
    try {
      response = getJson("/api/v1/dashboard/" + dashboardId, Map.of());
      if (response.getStatus() == 404) {
        LOG.info("Superset dashboard id={} not found for unpublish", dashboardId);
        return false;
      }
      checkStatus(response, "get dashboard for unpublish");
      for (JsonNode viewer : readTree(response).path("result").path("viewers")) {
        boolean publicRole =
            viewer.path("type").asInt() == 2 && "Public".equals(viewer.path("label").asText());
        if (!publicRole && viewer.path("id").canConvertToInt()) {
          viewerIds.add(viewer.path("id").asInt());
        }
      }
    } finally {
      closeQuietly(response);
    }

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("published", false);
    body.put("viewers", viewerIds);
    response = null;
    try {
      response = putJson("/api/v1/dashboard/" + dashboardId, body);
      if (response.getStatus() == 404) {
        LOG.info("Superset dashboard id={} not found for unpublish", dashboardId);
        return false;
      }
      checkStatus(response, "unpublish dashboard");
      LOG.info("Unpublished Superset dashboard id={}", dashboardId);
      return true;
    } finally {
      closeQuietly(response);
    }
  }

  /** Deletes a dashboard. Idempotent — a 404 is a no-op. */
  void deleteDashboard(int dashboardId) {
    Response response = null;
    try {
      response = deleteJson("/api/v1/dashboard/" + dashboardId);
      if (response.getStatus() == 404) {
        LOG.info("Superset dashboard id={} already deleted (idempotent)", dashboardId);
        return;
      }
      checkStatus(response, "delete dashboard");
      LOG.info("Deleted Superset dashboard id={}", dashboardId);
    } finally {
      closeQuietly(response);
    }
  }

  // ── Dataset ──────────────────────────────────────────────────────────────

  /**
   * Creates a Superset dataset for {@code schemaName}.{@code tableName} — a physical table pointer
   * when {@code sql} is {@code null}, or a virtual (SQL-defined) dataset otherwise. {@code
   * tableName} doubles as the idempotency key via {@link #findDatasetMapBySchema} in both cases, so
   * for a virtual dataset it must be a caller-chosen label unique within the schema (Superset only
   * requires uniqueness there, not that it name a real table when {@code sql} is set) — see FROST's
   * per-view, per-project labels in {@code SupersetSagaHandler}. Returns the Superset dataset ID —
   * newly created, or the existing one if a 422 means it's already there. A 422 that does NOT match
   * an existing dataset is a genuine failure (thrown), not idempotency.
   *
   * <p>{@code extraFields} go into the dataset's {@code extra} JSON. FROST datasets also store
   * {@code frostView} (see {@link SupersetSagaHandler}), because their label contains the dataset
   * name.
   */
  int createDataset(
      String catalog,
      String schemaName,
      String tableName,
      String sql,
      Map<String, String> extraFields,
      List<String> editorGroupIds) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("database", trinoDatabaseId);
    body.put("catalog", catalog);
    body.put("schema", schemaName);
    body.put("table_name", tableName);
    if (sql != null) {
      body.put("sql", sql);
    }
    if (editorGroupIds != null && !editorGroupIds.isEmpty()) {
      body.put("editors", resolveEditorSubjectIds(editorGroupIds));
    }

    Response response = null;
    try {
      response = postJson("/api/v1/dataset/", body);
      int status = response.getStatus();
      if (status == 201 || status == 200) {
        int datasetId = parseId(response, "dataset");
        closeQuietly(response);
        response = null;
        LOG.info(
            "Created Superset dataset schema={}, table={}, id={}",
            Encode.forJava(schemaName),
            Encode.forJava(tableName),
            datasetId);
        updateDatasetExtra(datasetId, extraFields);
        return datasetId;
      }
      if (status == 422) {
        closeQuietly(response);
        response = null;
        int existingId = findDatasetMapBySchema(schemaName).getOrDefault(tableName, -1);
        if (existingId < 0) {
          // A 422 with no matching dataset in the schema isn't the idempotent "already exists"
          // case — it's some other validation failure (e.g. Superset couldn't introspect the
          // table through its underlying connection). Keep the response body out of saga errors:
          // it may contain database details or other sensitive information.
          throw new SagaApiException(
              "create dataset failed: schema="
                  + schemaName
                  + ", table="
                  + tableName
                  + " — HTTP 422 with no matching existing dataset",
              422);
        }
        LOG.info(
            "Superset dataset already exists (idempotent) schema={}, table={}, id={}",
            Encode.forJava(schemaName),
            Encode.forJava(tableName),
            existingId);
        updateDatasetExtra(existingId, extraFields);
        return existingId;
      }
      checkStatus(response, "create dataset");
      return -1; // unreachable — checkStatus always throws for a non-2xx/422 status
    } finally {
      closeQuietly(response);
    }
  }

  /**
   * Sets the editors of a Superset dataset to exactly the given CORE groups. Editors that CORE does
   * not grant — including ones assigned manually in Superset — are removed, so a revoked CORE right
   * takes effect at the next sync.
   */
  boolean syncDatasetEditors(int datasetId, List<String> editorGroupIds) {
    Set<Integer> editorIds =
        new LinkedHashSet<>(
            resolveEditorSubjectIds(editorGroupIds == null ? List.of() : editorGroupIds));
    Map<String, Object> body = Map.of("editors", List.copyOf(editorIds));
    Response response = null;
    try {
      response = putJson("/api/v1/dataset/" + datasetId, body);
      if (response.getStatus() == 404) {
        LOG.info("Superset dataset id={} disappeared during editor sync", datasetId);
        return false;
      }
      checkStatus(response, "sync dataset editors");
      LOG.info("Synced {} editor(s) for Superset dataset id={}", editorIds.size(), datasetId);
      return true;
    } catch (SagaApiException e) {
      throw e;
    } catch (Exception e) {
      throw new SagaApiException(
          "Could not update Superset dataset editors: " + e.getMessage(), 500);
    } finally {
      closeQuietly(response);
    }
  }

  void updateDatasetExtra(int datasetId, Map<String, String> extraFields) {
    String extra;
    try {
      extra = objectMapper.writeValueAsString(extraFields);
    } catch (Exception e) {
      throw new SagaApiException("Failed to serialize dataset extra: " + e.getMessage(), 500);
    }
    Map<String, Object> body = Map.of("extra", extra);

    Response response = null;
    try {
      response = putJson("/api/v1/dataset/" + datasetId, body);
      checkStatus(response, "update dataset extra");
      LOG.info("Updated extra for Superset dataset id={}", datasetId);
    } finally {
      closeQuietly(response);
    }
  }

  /**
   * Updates catalog, schema, table name and SQL of a dataset and keeps its Superset id, so saved
   * charts stay attached. {@code sql} is {@code null} for a physical dataset. Returns {@code false}
   * if the dataset no longer exists (404, drift).
   */
  boolean updateDatasetDefinition(
      int datasetId, String catalog, String schemaName, String tableName, String sql) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("catalog", catalog);
    body.put("schema", schemaName);
    body.put("table_name", tableName);
    body.put("sql", sql);
    Response response = null;
    try {
      response = putJson("/api/v1/dataset/" + datasetId, body);
      if (response.getStatus() == 404) {
        LOG.info("Superset dataset id={} not found for definition update (drift)", datasetId);
        return false;
      }
      checkStatus(response, "update dataset definition");
      LOG.info(
          "Updated Superset dataset id={} to schema={}, table_name={}",
          datasetId,
          Encode.forJava(schemaName),
          Encode.forJava(tableName));
      return true;
    } finally {
      closeQuietly(response);
    }
  }

  /**
   * Deletes a dashboard and its charts only when no other Superset dashboard uses them. The charts
   * go first: while the dashboard exists, a retry after a failed chart delete still finds them.
   */
  void deleteDashboardAndUnusedCharts(int dashboardId) {
    for (int chartId : findDashboardChartIds(dashboardId)) {
      if (!isChartUsedByAnotherDashboard(chartId, dashboardId)) {
        deleteChart(chartId);
      }
    }
    deleteDashboard(dashboardId);
  }

  private List<Integer> findDashboardChartIds(int dashboardId) {
    Response response = null;
    try {
      response = getJson("/api/v1/dashboard/" + dashboardId + "/charts", Map.of());
      if (response.getStatus() == 404) {
        return List.of();
      }
      checkStatus(response, "get dashboard charts before delete");
      JsonNode result = readTree(response).path("result");
      Set<Integer> chartIds = new LinkedHashSet<>();
      for (JsonNode chart : result) {
        if (chart.path("id").canConvertToInt()) {
          chartIds.add(chart.path("id").asInt());
        }
      }
      return List.copyOf(chartIds);
    } finally {
      closeQuietly(response);
    }
  }

  private boolean isChartUsedByAnotherDashboard(int chartId, int dashboardId) {
    Response response = null;
    try {
      response = getJson("/api/v1/chart/" + chartId, Map.of());
      if (response.getStatus() == 404) {
        return false;
      }
      checkStatus(response, "get chart dashboard references");
      for (JsonNode dashboard : readTree(response).path("result").path("dashboards")) {
        if (dashboard.path("id").canConvertToInt() && dashboard.path("id").asInt() != dashboardId) {
          return true;
        }
      }
      return false;
    } finally {
      closeQuietly(response);
    }
  }

  private void deleteChart(int chartId) {
    Response response = null;
    try {
      response = deleteJson("/api/v1/chart/" + chartId);
      if (response.getStatus() == 404) {
        LOG.info("Superset chart id={} already deleted (idempotent)", chartId);
        return;
      }
      checkStatus(response, "delete unused chart");
      LOG.info("Deleted unused Superset chart id={}", chartId);
    } finally {
      closeQuietly(response);
    }
  }

  /** Deletes a dataset. Idempotent — a 404 is a no-op. */
  void deleteDataset(int datasetId) {
    Response response = null;
    try {
      response = deleteJson("/api/v1/dataset/" + datasetId);
      if (response.getStatus() == 404) {
        LOG.info("Superset dataset id={} already deleted (idempotent)", datasetId);
        return;
      }
      checkStatus(response, "delete dataset");
      LOG.info("Deleted Superset dataset id={}", datasetId);
    } finally {
      closeQuietly(response);
    }
  }

  /** Map of table name → Superset dataset ID, for every dataset in {@code schemaName}. */
  Map<String, Integer> findDatasetMapBySchema(String schemaName) {
    Map<String, Integer> map = new LinkedHashMap<>();
    for (JsonNode item : listDatasets(databaseSchemaQuery(schemaName))) {
      String tableName = item.path("table_name").asText("");
      int id = item.path("id").asInt(-1);
      if (!tableName.isEmpty() && id != -1) {
        map.put(tableName, id);
      }
    }
    return map;
  }

  /**
   * Finds PostGIS datasets by their stable CORE dataset stamp across schema renames. Superset does
   * not support filtering its dataset list by the {@code extra} JSON field, so the database-only
   * query is narrowed client-side. FROST SQL datasets are excluded by their separate marker.
   */
  Map<String, Integer> findPostgisDatasetsByCivitasId(String civitasDatasetId) {
    Map<String, Integer> datasets = new LinkedHashMap<>();
    for (JsonNode item : listDatasets(databaseOnlyQuery())) {
      String tableName = item.path("table_name").asText("");
      int id = item.path("id").asInt(-1);
      if (!tableName.isEmpty()
          && id != -1
          && civitasDatasetId.equals(extractExtraField(item, CIVITAS_DATASET_ID_KEY))
          && extractExtraField(item, FROST_VIEW_KEY) == null) {
        datasets.put(tableName, id);
      }
    }
    return datasets;
  }

  /**
   * Map of FROST view name (e.g. {@code observations_scoped}) to Superset dataset ID, for datasets
   * in the Trino database stamped with {@code extra.civitasDatasetId == civitasDatasetId} and an
   * {@code extra.frostView}. The label contains the dataset name, which can change, so the stable
   * key is the {@code frostView} marker together with the CORE dataset stamp.
   */
  Map<String, Integer> findFrostDatasetsByCivitasId(String civitasDatasetId) {
    Map<String, Integer> byView = new LinkedHashMap<>();
    for (JsonNode item : listDatasets(databaseOnlyQuery())) {
      if (!civitasDatasetId.equals(extractExtraField(item, CIVITAS_DATASET_ID_KEY))) {
        continue;
      }
      String view = extractExtraField(item, FROST_VIEW_KEY);
      int id = item.path("id").asInt(-1);
      if (view != null && id != -1) {
        byView.put(view, id);
      }
    }
    return byView;
  }

  private List<JsonNode> listDatasets(String filterQuery) {
    List<JsonNode> datasets = new ArrayList<>();
    for (int page = 0; ; page++) {
      String pagedQuery =
          filterQuery.substring(0, filterQuery.length() - 1) + ",page:" + page + ",page_size:1000)";
      Map<String, String> query = Map.of("q", pagedQuery);
      Response response = null;
      try {
        response = getJson("/api/v1/dataset/", query);
        checkStatus(response, "list datasets");
        JsonNode body = readTree(response);
        JsonNode result = body.path("result");
        result.forEach(datasets::add);
        if (result.isEmpty() || datasets.size() >= body.path("count").asInt(Integer.MAX_VALUE)) {
          return datasets;
        }
      } finally {
        closeQuietly(response);
      }
    }
  }

  private String extractExtraField(JsonNode item, String key) {
    String extra = item.path("extra").asText("");
    if (extra.isBlank()) {
      return null;
    }
    try {
      return objectMapper.readTree(extra).path(key).asText(null);
    } catch (Exception e) {
      return null;
    }
  }

  // ── Rison query building ─────────────────────────────────────────────────

  /**
   * A Rison {@code q} filter scoping {@code /api/v1/dataset/} to {@link #trinoDatabaseId}'s {@code
   * schemaName} — both are {@code search_columns} on Superset's Dataset REST API, so this is
   * evaluated server-side instead of paging through every dataset in the Superset instance.
   */
  private String databaseSchemaQuery(String schemaName) {
    return "(filters:!((col:database,opr:rel_o_m,value:"
        + trinoDatabaseId
        + "),(col:schema,opr:eq,value:"
        + risonString(schemaName)
        + ")))";
  }

  private String databaseOnlyQuery() {
    return "(filters:!((col:database,opr:rel_o_m,value:" + trinoDatabaseId + ")))";
  }

  /** Rison-quotes a string value: wraps in {@code '...'}, escaping {@code !} and {@code '}. */
  static String risonString(String value) {
    return "'" + value.replace("!", "!!").replace("'", "!'") + "'";
  }

  // ── HTTP helpers ─────────────────────────────────────────────────────────

  private Response postJson(String path, Object body) {
    return withReauth(() -> postJsonOnce(path, body));
  }

  private Response postJsonOnce(String path, Object body) {
    return client
        .target(baseUrl)
        .path(path)
        .request(MediaType.APPLICATION_JSON)
        .header(AUTH_HEADER, "Bearer " + session.getAccessToken())
        .header(CSRF_HEADER, session.getCsrfToken())
        .header("Cookie", session.getSessionCookie())
        .post(Entity.json(body));
  }

  private Response getJson(String path, Map<String, String> queryParams) {
    return withReauth(() -> getJsonOnce(path, queryParams));
  }

  private Response getJsonOnce(String path, Map<String, String> queryParams) {
    var target = client.target(baseUrl).path(path);
    for (var entry : queryParams.entrySet()) {
      target = target.queryParam(entry.getKey(), entry.getValue());
    }
    return target
        .request(MediaType.APPLICATION_JSON)
        .header(AUTH_HEADER, "Bearer " + session.getAccessToken())
        .get();
  }

  private Response putJson(String path, Object body) {
    return withReauth(() -> putJsonOnce(path, body));
  }

  private Response putJsonOnce(String path, Object body) {
    return client
        .target(baseUrl)
        .path(path)
        .request(MediaType.APPLICATION_JSON)
        .header(AUTH_HEADER, "Bearer " + session.getAccessToken())
        .header(CSRF_HEADER, session.getCsrfToken())
        .header("Cookie", session.getSessionCookie())
        .put(Entity.json(body));
  }

  private Response deleteJson(String path) {
    return withReauth(() -> deleteJsonOnce(path));
  }

  private Response deleteJsonOnce(String path) {
    return client
        .target(baseUrl)
        .path(path)
        .request(MediaType.APPLICATION_JSON)
        .header(AUTH_HEADER, "Bearer " + session.getAccessToken())
        .header(CSRF_HEADER, session.getCsrfToken())
        .header("Cookie", session.getSessionCookie())
        .delete();
  }

  /**
   * Sends a request. On a 401 (an expired Superset session) it authenticates again and sends the
   * request once more.
   */
  private Response withReauth(ResponseSupplier request) {
    Response response = withRateLimitRetry(request);
    return response.getStatus() == 401
        ? closeAndReauth(response, () -> withRateLimitRetry(request))
        : response;
  }

  /**
   * Sends a request and sends it again after a 429, up to {@link #MAX_RATE_LIMIT_RETRIES} times.
   * The pause is the {@code Retry-After} of the response, or a growing pause with jitter without
   * it, at most {@link #RATE_LIMIT_MAX_DELAY_MS}. When the pause would use up more than {@link
   * #RATE_LIMIT_BUDGET_MS} in this step, the request fails with HTTP 429, which is retryable.
   */
  private Response withRateLimitRetry(ResponseSupplier request) {
    Response response = request.get();
    for (int retry = 0; retry < MAX_RATE_LIMIT_RETRIES && response.getStatus() == 429; retry++) {
      long delayMs = rateLimitDelayMs(response.getHeaderString("Retry-After"), retry);
      closeQuietly(response);
      if (rateLimitWaitedMs.addAndGet(delayMs) > RATE_LIMIT_BUDGET_MS) {
        rateLimitWaitedMs.addAndGet(-delayMs);
        throw new SagaApiException(
            "Superset rate limit: the wait time of this step is used up", 429);
      }
      LOG.info("Superset rate limit reached, retrying in {} ms", delayMs);
      try {
        sleeper.sleep(delayMs);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new SagaApiException("Interrupted while waiting for the Superset rate limit", 429);
      }
      response = request.get();
    }
    return response;
  }

  static long rateLimitDelayMs(String retryAfter, int retry) {
    if (retryAfter != null) {
      try {
        long seconds = Long.parseLong(retryAfter.trim());
        return Math.min(Math.max(seconds, 0) * 1000, RATE_LIMIT_MAX_DELAY_MS);
      } catch (NumberFormatException e) {
        // An HTTP date or an unknown value: use the growing pause.
      }
    }
    long base = Math.min(RATE_LIMIT_BASE_DELAY_MS << retry, RATE_LIMIT_MAX_DELAY_MS);
    return base / 2 + ThreadLocalRandom.current().nextLong(base / 2 + 1);
  }

  /**
   * Refreshes the session and retries {@code retryRequest} once. {@link SupersetSession} throws
   * checked adapter exceptions; this class throws only unchecked ones, so a failed login becomes a
   * {@link SagaApiException}.
   */
  private Response closeAndReauth(Response stale, ResponseSupplier retryRequest) {
    closeQuietly(stale);
    session.invalidate();
    try {
      session.authenticate();
    } catch (FatalAdapterException | RetryableAdapterException e) {
      throw new SagaApiException("Superset re-authentication failed: " + e.getMessage(), 401);
    }
    return retryRequest.get();
  }

  @FunctionalInterface
  private interface ResponseSupplier {
    Response get();
  }

  /** The pause between rate-limited requests. */
  @FunctionalInterface
  interface Sleeper {
    void sleep(long millis) throws InterruptedException;
  }

  private JsonNode readTree(Response response) {
    try {
      return objectMapper.readTree(response.readEntity(String.class));
    } catch (Exception e) {
      throw new SagaApiException(
          "Failed to parse Superset response: " + e.getMessage(), response.getStatus());
    }
  }

  private int parseId(Response response, String resourceType) {
    JsonNode root = readTree(response);
    int id = root.path("id").asInt(-1);
    if (id == -1) {
      throw new SagaApiException(
          "Create response for " + resourceType + " did not contain id", response.getStatus());
    }
    return id;
  }

  private void checkStatus(Response response, String operationDesc) {
    int status = response.getStatus();
    if (status >= 200 && status < 300) {
      return;
    }
    throw new SagaApiException(operationDesc + " failed: HTTP " + status, status);
  }

  private static void closeQuietly(Response response) {
    if (response != null) {
      try {
        response.close();
      } catch (Exception ignored) {
      }
    }
  }
}
