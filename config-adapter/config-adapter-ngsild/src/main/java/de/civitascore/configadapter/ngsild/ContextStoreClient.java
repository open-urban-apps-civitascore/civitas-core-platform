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
import de.civitascore.configadapter.ngsild.NgsiLdSettings.ContextStore;
import de.civitascore.configadapter.util.OkHttpJson;
import de.civitascore.configadapter.util.PayloadConverter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * The calls to the write listener of the context backend (contract C12, spec D11): NGINX with the
 * WebDAV module and Basic Auth. One folder for each released Dataset, one {@code @context} document
 * for each entity type: {@code <store>/<datasetId>/<context ID>}.
 *
 * <ul>
 *   <li>{@code PUT <store>/<datasetId>/<context ID>}: writes a document; NGINX creates the folder.
 *   <li>{@code DELETE <store>/<datasetId>/} with {@code Depth: infinity}: deletes the folder.
 *   <li>{@code GET <store>/}: the NGINX autoindex listing as JSON, for RECONCILE.
 * </ul>
 *
 * <p>The Dataset ID must be a UUID and the context ID follows {@link NgsiLdContextId}; both are
 * checked before a URL is built, so no request can leave the folder of its Dataset. Errors carry
 * the status code and reason phrase only, never the body, the URL credentials or the password.
 */
class ContextStoreClient {

  /** Content type of a JSON-LD document. */
  static final MediaType JSON_LD = MediaType.get("application/ld+json");

  private static final int NOT_FOUND = 404;
  private static final String DIRECTORY = "directory";

  private final Supplier<OkHttpClient> client;
  private final HttpUrl root;
  private final String authorization;

  /**
   * A folder of the listing.
   *
   * @param name the folder name, for a folder of the platform the Dataset ID
   * @param modified the modification time; empty if the listing has none or an unreadable one
   */
  record Folder(String name, Optional<Instant> modified) {}

  ContextStoreClient(Supplier<OkHttpClient> client, ContextStore store) {
    this.client = client;
    this.root = HttpUrl.get(store.url());
    this.authorization =
        Credentials.basic(store.username(), store.password(), StandardCharsets.UTF_8);
  }

  /**
   * Writes the {@code @context} document of one entity type of the Dataset.
   *
   * @return the ID of the written document
   * @throws IllegalArgumentException if the Dataset ID is no UUID
   * @throws SagaApiException if the backend does not answer 2xx
   */
  String put(String datasetId, NgsiLdContextId contextId, Map<String, Object> document) {
    String id = contextId.value();
    HttpUrl url = folder(datasetId).addPathSegment(id).build();
    Request request =
        new Request.Builder()
            .url(url)
            .header("Authorization", authorization)
            .put(RequestBody.create(json(document), JSON_LD))
            .build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      check(response, "Write of an @context document of dataset " + datasetId);
    }
    return id;
  }

  /**
   * Deletes the folder of the Dataset with all its documents.
   *
   * @return false if the folder did not exist (404); that is no error
   * @throws IllegalArgumentException if the Dataset ID is no UUID
   * @throws SagaApiException if the backend answers another error
   */
  boolean deleteFolder(String datasetId) {
    // A WebDAV collection URL ends with a slash; NGINX answers 409 without it.
    HttpUrl url = folder(datasetId).addPathSegment("").build();
    Request request =
        new Request.Builder()
            .url(url)
            .header("Authorization", authorization)
            .header("Depth", "infinity")
            .delete()
            .build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      if (response.code() == NOT_FOUND) {
        return false;
      }
      check(response, "Delete of the @context folder of dataset " + datasetId);
      return true;
    }
  }

  /**
   * The folders in the root, from the NGINX autoindex listing in JSON ({@code [{"name", "type":
   * "directory"|"file", "mtime": "<RFC 1123 date>", ...}]}). Files and entries without a name are
   * left out.
   *
   * @throws SagaApiException if the backend does not answer 2xx
   * @throws UncheckedIOException if the listing is no JSON array
   */
  List<Folder> folders() {
    Request request =
        // The listing of a collection needs the trailing slash, as the folder URLs.
        OkHttpJson.jsonRequest(root.newBuilder().addPathSegment("").build())
            .header("Authorization", authorization)
            .get()
            .build();
    try (Response response = OkHttpJson.execute(client.get(), request)) {
      check(response, "List of the @context folders");
      List<Folder> folders = new ArrayList<>();
      for (Object entry : readList(response)) {
        if (entry instanceof Map<?, ?> item
            && DIRECTORY.equals(item.get("type"))
            && item.get("name") instanceof String name) {
          folders.add(new Folder(name, modified(item.get("mtime"))));
        }
      }
      return folders;
    }
  }

  /** The {@code mtime} of a listing entry, in the RFC 1123 form of NGINX. */
  private static Optional<Instant> modified(Object mtime) {
    if (!(mtime instanceof String text)) {
      return Optional.empty();
    }
    try {
      return Optional.of(Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(text)));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }

  private HttpUrl.Builder folder(String datasetId) {
    return root.newBuilder().addPathSegment(NgsiLdContextUrls.requireDatasetId(datasetId));
  }

  private static byte[] json(Map<String, Object> document) {
    try {
      return PayloadConverter.objectMapper().writeValueAsBytes(document);
    } catch (JsonProcessingException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<?> readList(Response response) {
    try {
      return PayloadConverter.readValue(response.body().bytes(), List.class);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Throws for a status other than 2xx, with the status code and the reason phrase only. */
  private static void check(Response response, String operation) {
    if (!response.isSuccessful()) {
      String reason = response.message().isBlank() ? "" : " " + response.message();
      throw new SagaApiException(
          operation + " failed: HTTP " + response.code() + reason, response.code());
    }
  }
}
