/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.nifi.ngsild;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.OptionalLong;
import org.apache.nifi.web.client.api.HttpResponseEntity;
import org.apache.nifi.web.client.api.WebClientService;
import org.apache.nifi.web.client.api.WebClientServiceException;

/**
 * Sends one batch upsert to the broker tenant of the Dataset and reads the answer.
 *
 * <p>The transport belongs to the web client service: TLS, proxy and timeouts are its properties.
 */
final class NgsiLdClient {

  private static final String UPSERT_PATH = "/ngsi-ld/v1/entityOperations/upsert?options=update";

  /** The header that selects the broker tenant. */
  static final String TENANT_HEADER = "NGSILD-Tenant";

  /**
   * The largest answer the client reads (R-27). A 207 for 1000 entities with an error each is about
   * 0.5 MiB. A larger answer is not read, so a wrong or hostile endpoint cannot fill the memory of
   * NiFi.
   */
  static final int MAX_ANSWER_BYTES = 1 << 20;

  private final WebClientService webClient;
  private final ObjectMapper mapper;
  private final URI upsertUri;
  private final String tenant;

  /**
   * @param tenant the Dataset ID, the broker tenant of every request
   */
  NgsiLdClient(WebClientService webClient, ObjectMapper mapper, String brokerUrl, String tenant) {
    this.webClient = webClient;
    this.mapper = mapper;
    this.tenant = tenant;
    String base =
        brokerUrl.endsWith("/") ? brokerUrl.substring(0, brokerUrl.length() - 1) : brokerUrl;
    this.upsertUri = URI.create(base + UPSERT_PATH);
  }

  URI upsertUri() {
    return upsertUri;
  }

  /**
   * Sends the entity array.
   *
   * @throws IOException when the exchange did not complete, which the caller answers with a retry
   */
  Exchange upsert(byte[] entities) throws IOException {
    try (HttpResponseEntity response =
        webClient
            .post()
            .uri(upsertUri)
            .header("Content-Type", "application/ld+json")
            .header("Accept", "application/json")
            .header(TENANT_HEADER, tenant)
            .body(new ByteArrayInputStream(entities), OptionalLong.of(entities.length))
            .retrieve()) {
      return new Exchange(response.statusCode(), read(response));
    } catch (WebClientServiceException e) {
      throw new IOException("the NGSI-LD upsert request did not complete", e);
    }
  }

  private JsonNode read(HttpResponseEntity response) {
    try (InputStream body = response.body()) {
      if (body == null) {
        return null;
      }
      byte[] raw = body.readNBytes(MAX_ANSWER_BYTES + 1);
      if (raw.length == 0 || raw.length > MAX_ANSWER_BYTES) {
        // No answer, or an answer above the limit. The status decides what happens next.
        return null;
      }
      return mapper.readTree(raw);
    } catch (IOException e) {
      // Not JSON, for example a proxy error page. The status decides what happens next.
      return null;
    }
  }

  /**
   * The answer to an upsert.
   *
   * @param status the HTTP status
   * @param body the parsed answer, or null when there was none to parse
   */
  record Exchange(int status, JsonNode body) {

    /** A ProblemDetails text for a message, or the status when the body has none. */
    String reason() {
      return problem(body, status);
    }

    static String problem(JsonNode problem, int status) {
      if (problem != null) {
        for (String key : new String[] {"detail", "title"}) {
          JsonNode text = problem.get(key);
          if (text != null && text.isTextual() && !text.asText().isBlank()) {
            return text.asText();
          }
        }
        if (!problem.isMissingNode()) {
          return problem.toString();
        }
      }
      return "the broker answered with status " + status;
    }
  }
}
