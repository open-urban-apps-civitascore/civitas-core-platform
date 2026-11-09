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

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import de.civitascore.configadapter.util.OkHttpJson;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Reads the two facts OPA bases its decisions on, from the same authz-repository endpoints: the
 * user context (groups, Assignments, Permissions) and the authorization attributes of a dataset
 * (Data pool, open data flag, and when the endpoint provides them the dataset status, whether a
 * saga runs, and the settings of its {@code NGSI_LD} named API).
 */
class AuthzClient {

  private static final int BAD_REQUEST = 400;
  private static final int NOT_FOUND = 404;

  private final Supplier<OkHttpClient> client;
  private final String userContextUrl;
  private final String datasetStateUrl;

  AuthzClient(Supplier<OkHttpClient> client, String userContextUrl, String datasetStateUrl) {
    this.client = client;
    this.userContextUrl = userContextUrl;
    this.datasetStateUrl = datasetStateUrl;
  }

  /**
   * The state of a dataset: {@code GET {datasetStateUrl}/{datasetId}} → {@code {"poolId",
   * "openDataAccess", "status"?, "subscriptionsEnabled"?, "ngsiLdSlug"?, "notificationAllowlist"?,
   * "sagaInFlight"?}}.
   *
   * @return empty if the dataset does not exist (404, 400 for an ID that is no UUID)
   * @throws SagaApiException on any other error, so the caller changes nothing
   */
  Optional<DatasetState> datasetState(String datasetId) {
    return get(datasetStateUrl, datasetId, "dataset state").map(DatasetState::from);
  }

  /**
   * The user context of a user, in the format OPA reads ({@code groups[].assignments[]}).
   *
   * @return empty if the user does not exist (404, 400 for an ID that is no UUID)
   * @throws SagaApiException on any other error, so the caller changes nothing
   */
  Optional<Map<String, Object>> userContext(String externalId) {
    return get(userContextUrl, externalId, "user context");
  }

  private Optional<Map<String, Object>> get(String baseUrl, String id, String what) {
    HttpUrl url = HttpUrl.get(baseUrl).newBuilder().addPathSegment(id).build();
    Request request = OkHttpJson.jsonRequest(url).get().build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      if (response.code() == NOT_FOUND || response.code() == BAD_REQUEST) {
        return Optional.empty();
      }
      if (!response.isSuccessful()) {
        throw new SagaApiException(
            "Read " + what + " failed: HTTP " + response.code(), response.code());
      }
      return Optional.of(OkHttpJson.readJsonMap(response));
    }
  }

  /**
   * The authorization attributes of an existing dataset. A flag the endpoint does not tell is null,
   * so that RECONCILE deletes nothing on an unknown fact.
   *
   * @param poolId the Data pool, or null
   * @param openData whether the dataset is open data, or null
   * @param released true if released, false if not, or null
   * @param subscriptionsEnabled whether at least one {@code NGSI_LD} named API of the dataset has
   *     the switch "Enable subscriptions" on (AC-55), or null
   * @param notificationAllowlist the allowlist of notification targets of the {@code NGSI_LD} named
   *     API, or null without such an API or when unknown
   * @param slug the slug of the {@code NGSI_LD} named API, or null
   * @param sagaInFlight whether a saga of the dataset runs, or null
   */
  record DatasetState(
      String poolId,
      Boolean openData,
      Boolean released,
      Boolean subscriptionsEnabled,
      List<String> notificationAllowlist,
      String slug,
      Boolean sagaInFlight) {

    /** The dataset status of a released dataset. */
    static final String RELEASED_STATUS = "AVAILABLE";

    static DatasetState from(Map<String, Object> body) {
      Object poolId = body.get("poolId");
      Object status = body.get("status");
      Object openData = body.get("openDataAccess");
      Object subscriptions = body.get("subscriptionsEnabled");
      Object slug = body.get("ngsiLdSlug");
      Object saga = body.get("sagaInFlight");
      return new DatasetState(
          poolId instanceof String pool ? pool : null,
          openData instanceof Boolean flag ? flag : null,
          status instanceof String value ? RELEASED_STATUS.equals(value) : null,
          subscriptions instanceof Boolean flag ? flag : null,
          allowlistOf(body.get("notificationAllowlist")),
          slug instanceof String value ? value : null,
          saga instanceof Boolean flag ? flag : null);
    }

    /** The entries of a JSON array of strings; null for any other value, which is unknown. */
    // Null is "unknown" and deletes nothing; an empty allowlist deletes every subscription.
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    private static List<String> allowlistOf(Object value) {
      if (!(value instanceof List<?> raw)) {
        return null;
      }
      List<String> entries = new ArrayList<>(raw.size());
      for (Object item : raw) {
        if (!(item instanceof String entry)) {
          return null;
        }
        entries.add(entry);
      }
      return List.copyOf(entries);
    }
  }
}
