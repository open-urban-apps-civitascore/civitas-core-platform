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

import com.fasterxml.jackson.core.JsonProcessingException;
import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import de.civitascore.configadapter.model.dataset.NgsiLdContextId;
import de.civitascore.configadapter.model.dataset.NgsiLdContextUrls;
import de.civitascore.configadapter.model.dataset.NgsiLdIds;
import de.civitascore.configadapter.util.OkHttpJson;
import de.civitascore.configadapter.util.PayloadConverter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * The calls to Scorpio's NGSI-LD API. All datasets share the default tenant, so no request carries
 * an {@code NGSILD-Tenant} header; the dataset prefix of the IDs selects the data of a dataset.
 */
// One method per Scorpio call plus the shared request helpers.
@SuppressWarnings("PMD.TooManyMethods")
class ScorpioClient {

  /** Page size of the list and query calls; Scorpio's maximum. */
  static final int PAGE_SIZE = 1000;

  private static final String API = "ngsi-ld/v1/";
  private static final String SUBSCRIPTIONS_PATH = API + "subscriptions";
  private static final String ENTITIES_PATH = API + "entities";
  private static final String TEMPORAL_ENTITIES_PATH = API + "temporal/entities";
  private static final String TYPES_PATH = API + "types";
  private static final String BATCH_DELETE_PATH = API + "entityOperations/delete";
  private static final String BATCH_QUERY_PATH = API + "entityOperations/query";
  private static final String TEMPORAL_QUERY_PATH = API + "temporal/entityOperations/query";
  private static final String LIMIT = "limit";
  private static final String CONTEXTS_SEGMENT = "/jsonldContexts/";
  private static final int BAD_REQUEST = 400;
  private static final int NOT_FOUND = 404;
  private static final int MULTI_STATUS = 207;

  private final Supplier<OkHttpClient> client;
  private final String baseUrl;
  private final boolean historyEnabled;
  private final String contextInternalBase;

  /**
   * @param historyEnabled whether Scorpio keeps the history; then a temporal API that answers 400
   *     or 404 is an error and not "history off"
   * @param contextInternalBase root URL of the read listener of the context backend, where Scorpio
   *     resolves the {@code @context} documents ({@code <base>/<datasetId>/<context ID>})
   */
  ScorpioClient(
      Supplier<OkHttpClient> client,
      String baseUrl,
      boolean historyEnabled,
      String contextInternalBase) {
    this.client = client;
    this.baseUrl = baseUrl;
    this.historyEnabled = historyEnabled;
    this.contextInternalBase = contextInternalBase;
  }

  /**
   * Checks that Scorpio answers {@code GET /ngsi-ld/v1/types} with 200.
   *
   * @throws SagaApiException otherwise
   */
  void checkReachable() {
    Request request = OkHttpJson.jsonRequest(url(TYPES_PATH).build()).get().build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      check(response, "Scorpio reachability check");
    }
  }

  /** All subscriptions of the broker, read page by page. */
  List<Map<String, Object>> subscriptions() {
    List<Map<String, Object>> all = new ArrayList<>();
    for (int offset = 0; ; offset += PAGE_SIZE) {
      HttpUrl url = page(url(SUBSCRIPTIONS_PATH), offset).build();
      List<Map<String, Object>> page = getList(url, "List Scorpio subscriptions");
      all.addAll(page);
      if (page.size() < PAGE_SIZE) {
        return all;
      }
    }
  }

  /**
   * Changes members of a subscription ({@code PATCH}, JSON without {@code @context}). Scorpio
   * replaces the stored context of the subscription with the context of each PATCH, so the request
   * carries the internal URL of its context in the {@code Link} header, like the guard plugin does
   * (Q23). Without one, Scorpio compacts the notifications with the core context.
   *
   * @param subscription the subscription as Scorpio returns it
   */
  void patchSubscription(Map<String, Object> subscription, Map<String, Object> members) {
    String id = Subscriptions.idOf(subscription);
    HttpUrl url = url(SUBSCRIPTIONS_PATH).addPathSegment(id).build();
    Request.Builder builder = OkHttpJson.jsonRequest(url).patch(scorpioBody(members));
    internalContext(subscription, contextInternalBase)
        .ifPresent(context -> builder.header("Link", contextLink(context)));
    Request request = builder.build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      check(response, "Patch Scorpio subscription " + Subscriptions.masked(id));
    }
  }

  /**
   * Deletes a subscription.
   *
   * @return false if it did not exist
   */
  boolean deleteSubscription(String id) {
    return delete(
        url(SUBSCRIPTIONS_PATH).addPathSegment(id).build(),
        "Delete Scorpio subscription " + Subscriptions.masked(id),
        false);
  }

  /**
   * One page of the entities whose ID starts with the prefix, of any type, with {@code POST
   * /entityOperations/query} and only an {@code idPattern}.
   *
   * @return empty if Scorpio rejects a query without type (HTTP 400)
   */
  Optional<List<Map<String, Object>>> entitiesByIdPattern(String idPrefix, int offset) {
    HttpUrl url = page(url(BATCH_QUERY_PATH), offset).build();
    Request request =
        OkHttpJson.jsonRequest(url).post(scorpioBody(idPatternQuery(idPrefix))).build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      if (response.code() == BAD_REQUEST) {
        return Optional.empty();
      }
      check(response, "Query Scorpio entities by idPattern");
      return Optional.of(readList(response));
    }
  }

  /**
   * One page of the entities with history whose ID starts with the prefix, of any type, also of
   * entities that no longer exist, with {@code POST /temporal/entityOperations/query} and only an
   * {@code idPattern}. {@code lastN=1} keeps the answer small; only the ID and type are used.
   *
   * @return empty if Scorpio has no temporal API (HTTP 400 or 404) and the history is off
   * @throws SagaApiException for HTTP 400 or 404 when the history is on
   */
  Optional<List<Map<String, Object>>> temporalEntitiesByIdPattern(String idPrefix, int offset) {
    HttpUrl url = page(url(TEMPORAL_QUERY_PATH), offset).addQueryParameter("lastN", "1").build();
    Request request =
        OkHttpJson.jsonRequest(url).post(scorpioBody(idPatternQuery(idPrefix))).build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      if (!historyEnabled && (response.code() == BAD_REQUEST || response.code() == NOT_FOUND)) {
        return Optional.empty();
      }
      check(response, "Query Scorpio temporal entities by idPattern");
      return Optional.of(readList(response));
    }
  }

  private static Map<String, Object> idPatternQuery(String idPrefix) {
    return Map.of("type", "Query", "entities", List.of(Map.of("idPattern", "^" + idPrefix + ".*")));
  }

  /** One page of the entities of a type whose ID starts with the prefix. */
  List<Map<String, Object>> entitiesOfType(String idPrefix, String type, int offset) {
    HttpUrl url =
        page(url(ENTITIES_PATH), offset)
            .addQueryParameter("type", type)
            .addQueryParameter("idPattern", "^" + idPrefix + ".*")
            .build();
    return getList(url, "Query Scorpio entities of type " + type);
  }

  /** The entity types of the whole broker, {@code GET /types} ({@code typeList}). */
  List<String> types() {
    Request request = OkHttpJson.jsonRequest(url(TYPES_PATH).build()).get().build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      check(response, "List Scorpio entity types");
      Object typeList = OkHttpJson.readJsonMap(response).get("typeList");
      List<String> types = new ArrayList<>();
      if (typeList instanceof List<?> list) {
        for (Object type : list) {
          if (type instanceof String name) {
            types.add(name);
          }
        }
      }
      return types;
    }
  }

  /**
   * Deletes entities with one batch request; IDs that do not exist are no error.
   *
   * @throws SagaApiException if the request fails, or if Scorpio answers 207 with an error other
   *     than "not found" for one of the entities
   */
  void deleteEntities(List<String> ids) {
    RequestBody body = scorpioBody(ids);
    Request request = OkHttpJson.jsonRequest(url(BATCH_DELETE_PATH).build()).post(body).build();
    String operation = "Batch delete of " + ids.size() + " Scorpio entities";
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      check(response, operation);
      if (response.code() == MULTI_STATUS) {
        long failed = failedEntities(response, operation);
        if (failed > 0) {
          throw new SagaApiException(
              operation + " failed for " + failed + " entity(ies): HTTP 207", MULTI_STATUS);
        }
      }
    }
  }

  /**
   * The number of entries in {@code errors} of a 207 answer that are not "not found". Only the
   * count goes into the error: the entries name entity IDs and can echo broker internals.
   */
  // The parse error can quote the body, so it is not kept as the cause.
  @SuppressWarnings("PMD.PreserveStackTrace")
  private static long failedEntities(Response response, String operation) {
    Object errors;
    try {
      errors = OkHttpJson.readJsonMap(response).get("errors");
    } catch (UncheckedIOException | IllegalArgumentException e) {
      throw new SagaApiException(operation + " failed: unreadable HTTP 207 answer", MULTI_STATUS);
    }
    if (!(errors instanceof List<?> entries)) {
      return 0;
    }
    return entries.stream().filter(entry -> !isNotFound(entry)).count();
  }

  private static boolean isNotFound(Object entry) {
    if (!(entry instanceof Map<?, ?> map) || !(map.get("error") instanceof Map<?, ?> error)) {
      return false;
    }
    return error.get("status") instanceof Number status && status.intValue() == NOT_FOUND
        || error.get("type") instanceof String type && type.endsWith("/ResourceNotFound");
  }

  /**
   * Deletes the history of an entity.
   *
   * @return false if Scorpio has no history of it (404), or no temporal API (400) and the history
   *     is off
   */
  boolean deleteTemporalEntity(String id) {
    return delete(
        url(TEMPORAL_ENTITIES_PATH).addPathSegment(id).build(),
        "Delete Scorpio temporal entity " + id,
        !historyEnabled);
  }

  private boolean delete(HttpUrl url, String operation, boolean badRequestIsAbsent) {
    Request request = OkHttpJson.jsonRequest(url).delete().build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      if (response.code() == NOT_FOUND || badRequestIsAbsent && response.code() == BAD_REQUEST) {
        return false;
      }
      check(response, operation);
      return true;
    }
  }

  private List<Map<String, Object>> getList(HttpUrl url, String operation) {
    Request request = OkHttpJson.jsonRequest(url).get().build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      check(response, operation);
      return readList(response);
    }
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> readList(Response response) {
    List<?> items;
    try {
      items = PayloadConverter.readValue(response.body().bytes(), List.class);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<Map<String, Object>> maps = new ArrayList<>(items.size());
    for (Object item : items) {
      if (item instanceof Map<?, ?> map) {
        maps.add((Map<String, Object>) map);
      }
    }
    return maps;
  }

  private static HttpUrl.Builder page(HttpUrl.Builder url, int offset) {
    return url.addQueryParameter(LIMIT, String.valueOf(PAGE_SIZE))
        .addQueryParameter("offset", String.valueOf(offset));
  }

  private HttpUrl.Builder url(String path) {
    return OkHttpJson.url(baseUrl, path).newBuilder();
  }

  /**
   * Throws for a status other than 2xx. The message has the status code and the reason phrase only:
   * the body of the broker can echo stored data and goes neither into the logs nor into the saga
   * error.
   */
  private static void check(Response response, String operation) {
    if (!response.isSuccessful()) {
      String reason = response.message().isBlank() ? "" : " " + response.message();
      throw new SagaApiException(
          operation + " failed: HTTP " + response.code() + reason, response.code());
    }
  }

  /**
   * The internal URL of the {@code @context} of the subscription (Q23, D16). Its {@code
   * jsonldContext} is the public URL {@code <public base>/<slug>/ngsi-ld/v1/jsonldContexts/<context
   * ID>}; the internal URL is {@code <internal base>/<datasetId>/<context ID>}, with the Dataset of
   * the subscription ID. Scorpio replaces the stored context of a subscription on each PATCH, so a
   * PATCH must send it again.
   *
   * @return empty for the core context, for a {@code jsonldContext} of another form, or for a
   *     subscription ID without a Dataset that is a UUID
   */
  private static Optional<String> internalContext(
      Map<String, Object> subscription, String internalBase) {
    if (!(subscription.get("jsonldContext") instanceof String url)) {
      return Optional.empty();
    }
    int at = url.lastIndexOf(CONTEXTS_SEGMENT);
    if (at < 0) {
      return Optional.empty();
    }
    Optional<String> datasetId =
        NgsiLdIds.parseSubscriptionId(Subscriptions.idOf(subscription))
            .map(NgsiLdIds.SubscriptionId::datasetId)
            .filter(NgsiLdContextUrls::isDatasetId);
    if (datasetId.isEmpty()) {
      return Optional.empty();
    }
    return NgsiLdContextId.parse(url.substring(at + CONTEXTS_SEGMENT.length()))
        .map(id -> NgsiLdContextUrls.contextUrl(internalBase, datasetId.get(), id));
  }

  private static String contextLink(String context) {
    return "<"
        + context
        + ">; rel=\"http://www.w3.org/ns/json-ld#context\"; type=\"application/ld+json\"";
  }

  /**
   * JSON body with the content type {@code application/json} and no charset parameter. OkHttp adds
   * {@code ; charset=utf-8} to a String body, and Scorpio rejects that with 415 on PATCH.
   */
  private static RequestBody scorpioBody(Object value) {
    try {
      return RequestBody.create(
          PayloadConverter.objectMapper().writeValueAsBytes(value), OkHttpJson.JSON);
    } catch (JsonProcessingException e) {
      throw new UncheckedIOException(e);
    }
  }
}
