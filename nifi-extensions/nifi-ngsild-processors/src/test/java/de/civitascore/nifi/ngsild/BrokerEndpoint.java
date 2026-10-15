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
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** An NGSI-LD upsert endpoint on the loopback interface that records what arrives. */
final class BrokerEndpoint implements AutoCloseable {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** One request as it arrived. */
  record Request(String query, String contentType, String tenant, JsonNode body) {}

  private final HttpServer server;
  private final List<Request> requests = new ArrayList<>();

  private BrokerEndpoint(HttpServer server) {
    this.server = server;
  }

  /** Starts an endpoint that answers every request with the status and body. */
  static BrokerEndpoint answering(int status, String body) {
    try {
      HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      BrokerEndpoint endpoint = new BrokerEndpoint(server);
      server.createContext(
          "/ngsi-ld/v1/entityOperations/upsert",
          exchange -> endpoint.handle(exchange, status, body));
      server.start();
      return endpoint;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private void handle(HttpExchange exchange, int status, String answer) throws IOException {
    requests.add(
        new Request(
            exchange.getRequestURI().getRawQuery(),
            exchange.getRequestHeaders().getFirst("Content-Type"),
            exchange.getRequestHeaders().getFirst("NGSILD-Tenant"),
            MAPPER.readTree(exchange.getRequestBody().readAllBytes())));
    byte[] body = answer.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
    if (body.length > 0) {
      exchange.getResponseBody().write(body);
    }
    exchange.close();
  }

  String baseUrl() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  List<Request> requests() {
    return List.copyOf(requests);
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
