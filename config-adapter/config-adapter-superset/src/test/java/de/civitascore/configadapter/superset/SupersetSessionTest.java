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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class SupersetSessionTest {

  /** An unsigned token with the given claims; the session reads only the claims. */
  static String token(String claims) {
    Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
    return encoder.encodeToString("{\"alg\":\"HS256\"}".getBytes(StandardCharsets.UTF_8))
        + "."
        + encoder.encodeToString(claims.getBytes(StandardCharsets.UTF_8))
        + ".signature";
  }

  static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    try (var responseBody = exchange.getResponseBody()) {
      responseBody.write(bytes);
    }
  }

  @Test
  void getUserId_afterLogin_returnsSubjectOfAccessToken() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/security/login",
        exchange ->
            respond(
                exchange,
                200,
                "{\"access_token\":\"" + token("{\"sub\":\"7\",\"fresh\":true}") + "\"}"));
    server.createContext(
        "/api/v1/security/csrf_token/", exchange -> respond(exchange, 200, "{\"result\":\"c\"}"));
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session =
          new SupersetSession(
              client, "http://127.0.0.1:" + server.getAddress().getPort(), "service", "secret");

      session.authenticate();

      assertTrue(session.isAuthenticated());
      assertEquals(7, session.getUserId());
    } finally {
      server.stop(0);
    }
  }

  @Test
  void getUserId_withoutUsableToken_returnsNull() {
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = new SupersetSession(client, "http://127.0.0.1:1", "a", "b");

      assertNull(session.getUserId());
    }
  }
}
