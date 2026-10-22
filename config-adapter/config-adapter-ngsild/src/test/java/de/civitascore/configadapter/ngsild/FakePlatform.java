/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.ngsild;

import de.civitascore.configadapter.util.PayloadConverter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import mockwebserver3.Dispatcher;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import okhttp3.HttpUrl;

/**
 * A fake of Scorpio (default tenant), of the two authz-repository endpoints and of the write
 * listener of the context backend (NGINX WebDAV with Basic Auth, C12), in memory, for {@link
 * mockwebserver3.MockWebServer}. Records every request as "METHOD path".
 */
final class FakePlatform extends Dispatcher {

  static final String SCORPIO = "/ngsi-ld/v1/";
  static final String USER_CONTEXT = "/authz/user-context/";
  static final String DATASET_STATE = "/authz/dataset-pool/";
  static final String CONTEXT_STORE = "/context-store/";
  static final String STORE_USER = "ngsild";
  static final String STORE_PASSWORD = "s3cret-Pa55";

  /** The documents of the context backend: context ID → body, by Dataset folder. */
  final Map<String, Map<String, String>> contextFolders = new LinkedHashMap<>();

  /**
   * Modification time of a folder in the listing, as NGINX writes it (RFC 1123). A folder without
   * an entry has {@link #OLD_MTIME}; an entry with the value null has no {@code mtime} in the
   * listing.
   */
  final Map<String, String> contextMtimes = new LinkedHashMap<>();

  /**
   * Two hours before {@code NgsiLdSagaHandlerTest.NOW}: older than every grace period of a test.
   */
  static final String OLD_MTIME = "Thu, 15 Oct 2026 10:00:00 GMT";

  /** Names of files in the root of the context backend (not folders). */
  final List<String> contextRootFiles = new ArrayList<>();

  /** Every request to the context backend: "METHOD path Content-Type Depth". */
  final List<String> storeRequests = new ArrayList<>();

  /** Subscriptions by ID, in creation order. */
  final Map<String, Map<String, Object>> subscriptions = new LinkedHashMap<>();

  /** Entity type by entity ID. */
  final Map<String, String> entities = new LinkedHashMap<>();

  /** Entity type by entity ID, for entities with history (also of deleted entities). */
  final Map<String, String> temporal = new LinkedHashMap<>();

  /** Status of every temporal call when the history is off; 0 = history on. */
  int historyOffStatus;

  /**
   * Batch delete: the error type by entity ID. Any entry turns the answer into 207 with an {@code
   * errors} entry per listed ID, like Scorpio; an entity with a "not found" type is removed anyway.
   */
  final Map<String, String> batchDeleteErrors = new LinkedHashMap<>();

  /** Whether entity queries ignore the idPattern, like a broken broker. */
  boolean ignoreIdPattern;

  /** Body of the 500 answers, to check that it never reaches logs or saga errors. */
  static final String FAILURE_BODY = "{\"detail\":\"broker internals urn:secret\"}";

  /** Response body by user ID; absent → 404. */
  final Map<String, Map<String, Object>> userContexts = new LinkedHashMap<>();

  /** Response body by dataset ID; absent → 404. */
  final Map<String, Map<String, Object>> datasetStates = new LinkedHashMap<>();

  /** Path prefixes that answer 500. */
  final Set<String> failing = new HashSet<>();

  /** Whether a query without type is rejected with 400. */
  boolean rejectUntypedQuery;

  final List<String> requests = new ArrayList<>();

  /** A PATCH body by subscription ID, the last one. */
  final Map<String, Map<String, Object>> patches = new LinkedHashMap<>();

  /** The {@code Link} header of the last PATCH by subscription ID; null for none. */
  final Map<String, String> patchLinks = new LinkedHashMap<>();

  /** Subscription members Scorpio accepts in a PATCH; anything else is rejected with 400. */
  static final Set<String> PATCHABLE =
      Set.of(
          "isActive",
          "notification",
          "expiresAt",
          "entities",
          "watchedAttributes",
          "q",
          "geoQ",
          "description",
          "subscriptionName",
          "throttling",
          "timeInterval",
          "lang",
          "notificationTrigger",
          "@context");

  /** Adds a subscription; without a notification it gets one like Scorpio returns it. */
  void subscription(String id, Map<String, Object> members) {
    Map<String, Object> subscription = new LinkedHashMap<>(members);
    subscription.put("id", id);
    subscription.put("type", "Subscription");
    subscription.putIfAbsent("notification", notification(List.of(otherReceiverInfo())));
    subscriptions.put(id, subscription);
  }

  /** A notification as Scorpio returns it, with read-only members and the receiverInfo given. */
  static Map<String, Object> notification(List<Object> receiverInfo) {
    Map<String, Object> endpoint = new LinkedHashMap<>();
    endpoint.put("accept", "application/json");
    endpoint.put("receiverInfo", receiverInfo);
    endpoint.put("uri", "https://hook.stadt-x.de/n");
    Map<String, Object> notification = new LinkedHashMap<>();
    notification.put("attributes", "temperature");
    notification.put("format", "keyValues");
    notification.put("endpoint", endpoint);
    notification.put("timesFailed", 0);
    notification.put("timesSent", 3);
    notification.put("status", "ok");
    return notification;
  }

  static Map<String, Object> otherReceiverInfo() {
    return Map.of("key", "X-Client", "value", "keep");
  }

  /** The members of a subscription the platform paused. */
  static Map<String, Object> pausedByPlatform() {
    return Map.of(
        "isActive",
        false,
        "notification",
        notification(
            List.of(
                otherReceiverInfo(), Map.of("key", Subscriptions.MARKER_KEY, "value", "true"))));
  }

  @Override
  public synchronized MockResponse dispatch(RecordedRequest request) {
    HttpUrl url = request.getUrl();
    String path = url.encodedPath();
    String decoded = String.join("/", url.pathSegments());
    requests.add(request.getMethod() + " /" + decoded);
    if (path.startsWith(CONTEXT_STORE)) {
      return contextStore(request, path);
    }
    // Like Scorpio 6: a body with a content type other than plain application/json (for example
    // with "; charset=utf-8") is rejected with 415.
    String contentType = request.getHeaders().get("Content-Type");
    if (contentType != null && !"application/json".equals(contentType)) {
      return status(415);
    }
    for (String prefix : failing) {
      if (path.startsWith(prefix)) {
        return new MockResponse.Builder().code(500).body(FAILURE_BODY).build();
      }
    }
    if (path.startsWith(USER_CONTEXT)) {
      return json(userContexts.get(path.substring(USER_CONTEXT.length())));
    }
    if (path.startsWith(DATASET_STATE)) {
      return json(datasetStates.get(path.substring(DATASET_STATE.length())));
    }
    String rest = "/" + decoded;
    return scorpio(request, rest.substring(SCORPIO.length()), url);
  }

  private MockResponse scorpio(RecordedRequest request, String rest, HttpUrl url) {
    String method = request.getMethod();
    if ("types".equals(rest)) {
      return json(
          Map.of(
              "id", "urn:ngsi-ld:EntityTypeList:1",
              "type", "EntityTypeList",
              "typeList", List.copyOf(new java.util.LinkedHashSet<>(entities.values()))));
    }
    if ("subscriptions".equals(rest)) {
      return json(page(new ArrayList<>(subscriptions.values()), url));
    }
    if (rest.startsWith("subscriptions/")) {
      return subscription(method, rest.substring("subscriptions/".length()), request);
    }
    if ("entities".equals(rest)) {
      return json(
          page(
              matching(entities, url.queryParameter("idPattern"), url.queryParameter("type")),
              url));
    }
    if ("entityOperations/query".equals(rest)) {
      if (rejectUntypedQuery) {
        return status(400);
      }
      Map<String, Object> query = body(request);
      @SuppressWarnings("unchecked")
      Map<String, Object> selector = ((List<Map<String, Object>>) query.get("entities")).get(0);
      return json(page(matching(entities, (String) selector.get("idPattern"), null), url));
    }
    if ("entityOperations/delete".equals(rest)) {
      return batchDelete(readList(request));
    }
    if (rest.startsWith("temporal/") && historyOffStatus != 0) {
      return status(historyOffStatus);
    }
    if ("temporal/entityOperations/query".equals(rest)) {
      Map<String, Object> query = body(request);
      @SuppressWarnings("unchecked")
      Map<String, Object> selector = ((List<Map<String, Object>>) query.get("entities")).get(0);
      return json(page(matching(temporal, (String) selector.get("idPattern"), null), url));
    }
    if (rest.startsWith("temporal/entities/")) {
      String id = rest.substring("temporal/entities/".length());
      return status(temporal.remove(id) != null ? 204 : 404);
    }
    return status(404);
  }

  /**
   * Like NGINX with {@code dav_methods PUT DELETE}, {@code create_full_put_path on}, {@code
   * autoindex_format json} and {@code auth_basic}.
   */
  private MockResponse contextStore(RecordedRequest request, String path) {
    String method = request.getMethod();
    storeRequests.add(
        method
            + " "
            + path
            + " "
            + request.getHeaders().get("Content-Type")
            + " "
            + request.getHeaders().get("Depth"));
    for (String prefix : failing) {
      if (path.startsWith(prefix)) {
        return new MockResponse.Builder().code(500).body(FAILURE_BODY).build();
      }
    }
    String expected = okhttp3.Credentials.basic(STORE_USER, STORE_PASSWORD);
    if (!expected.equals(request.getHeaders().get("Authorization"))) {
      return status(401);
    }
    String rest = path.substring(CONTEXT_STORE.length());
    if (rest.isEmpty() && "GET".equals(method)) {
      List<Object> listing = new ArrayList<>();
      contextFolders
          .keySet()
          .forEach(
              name ->
                  listing.add(
                      entry(name, "directory", contextMtimes.getOrDefault(name, OLD_MTIME))));
      contextRootFiles.forEach(name -> listing.add(entry(name, "file", OLD_MTIME)));
      return json(listing);
    }
    String[] parts = rest.split("/", -1);
    if ("PUT".equals(method) && parts.length == 2 && !parts[1].isEmpty()) {
      String id = java.net.URLDecoder.decode(parts[1], java.nio.charset.StandardCharsets.UTF_8);
      contextFolders
          .computeIfAbsent(parts[0], folder -> new LinkedHashMap<>())
          .put(id, request.getBody().utf8());
      return status(201);
    }
    if ("DELETE".equals(method) && parts.length == 2 && parts[1].isEmpty()) {
      return status(contextFolders.remove(parts[0]) != null ? 204 : 404);
    }
    if ("DELETE".equals(method)) {
      // NGINX: a collection without the trailing slash is a conflict.
      return status(409);
    }
    return status(405);
  }

  private static Map<String, Object> entry(String name, String type, String mtime) {
    Map<String, Object> entry = new LinkedHashMap<>();
    entry.put("name", name);
    entry.put("type", type);
    if (mtime != null) {
      entry.put("mtime", mtime);
    }
    return entry;
  }

  private MockResponse batchDelete(List<?> ids) {
    List<Map<String, Object>> errors = new ArrayList<>();
    for (Object id : ids) {
      String type = batchDeleteErrors.get(id);
      boolean notFound = type == null || type.endsWith("/ResourceNotFound");
      if (notFound) {
        entities.remove(id);
      }
      if (type != null) {
        errors.add(
            Map.of(
                "entityId",
                id,
                "error",
                Map.of("type", type, "detail", FAILURE_BODY, "status", notFound ? 404 : 500)));
      }
    }
    if (batchDeleteErrors.isEmpty()) {
      return status(204);
    }
    return new MockResponse.Builder()
        .code(207)
        .addHeader("Content-Type", "application/json")
        .body(write(Map.of("errors", errors)))
        .build();
  }

  private static String write(Object body) {
    try {
      return PayloadConverter.objectMapper().writeValueAsString(body);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private MockResponse subscription(String method, String id, RecordedRequest request) {
    Map<String, Object> subscription = subscriptions.get(id);
    if (subscription == null) {
      return status(404);
    }
    if ("PATCH".equals(method)) {
      patchLinks.put(id, request.getHeaders().get("Link"));
      return patch(subscription, body(request));
    }
    if ("DELETE".equals(method)) {
      subscriptions.remove(id);
      return status(204);
    }
    return json(subscription);
  }

  /**
   * Like Scorpio 6: unknown members and read-only notification members are rejected with 400; a
   * notification replaces the whole object, and Scorpio keeps its own counters.
   */
  @SuppressWarnings("unchecked")
  private MockResponse patch(Map<String, Object> subscription, Map<String, Object> patch) {
    if (!PATCHABLE.containsAll(patch.keySet())) {
      return status(400);
    }
    if (patch.get("notification") instanceof Map<?, ?> notification) {
      for (String readOnly : Subscriptions.READ_ONLY) {
        if (notification.containsKey(readOnly)) {
          return status(400);
        }
      }
      Map<String, Object> stored = new LinkedHashMap<>((Map<String, Object>) notification);
      Map<String, Object> old = (Map<String, Object>) subscription.get("notification");
      for (String readOnly : Subscriptions.READ_ONLY) {
        if (old != null && old.containsKey(readOnly)) {
          stored.put(readOnly, old.get(readOnly));
        }
      }
      patch = new LinkedHashMap<>(patch);
      patch.put("notification", stored);
    }
    patches.put((String) subscription.get("id"), patch);
    subscription.putAll(patch);
    if (patch.get("isActive") instanceof Boolean active) {
      subscription.put("status", active ? "active" : "paused");
    }
    return status(204);
  }

  private List<Object> matching(Map<String, String> store, String idPattern, String type) {
    Pattern pattern = Pattern.compile(idPattern);
    List<Object> result = new ArrayList<>();
    store.forEach(
        (id, entityType) -> {
          if ((ignoreIdPattern || pattern.matcher(id).find())
              && (type == null || type.equals(entityType))) {
            result.add(Map.of("id", id, "type", entityType));
          }
        });
    return result;
  }

  private static List<Object> page(List<?> items, HttpUrl url) {
    int limit = Integer.parseInt(url.queryParameter("limit"));
    String offsetParameter = url.queryParameter("offset");
    int offset = offsetParameter == null ? 0 : Integer.parseInt(offsetParameter);
    return new ArrayList<>(
        items.subList(Math.min(offset, items.size()), Math.min(offset + limit, items.size())));
  }

  private static Map<String, Object> body(RecordedRequest request) {
    try {
      return PayloadConverter.readMap(request.getBody().toByteArray());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<?> readList(RecordedRequest request) {
    try {
      return PayloadConverter.readValue(request.getBody().toByteArray(), List.class);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static MockResponse json(Object body) {
    if (body == null) {
      return status(404);
    }
    try {
      return new MockResponse.Builder()
          .code(200)
          .addHeader("Content-Type", "application/json")
          .body(PayloadConverter.objectMapper().writeValueAsString(body))
          .build();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static MockResponse status(int code) {
    return new MockResponse.Builder().code(code).build();
  }
}
