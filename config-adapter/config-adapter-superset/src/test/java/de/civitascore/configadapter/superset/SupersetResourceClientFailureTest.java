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

import static de.civitascore.configadapter.superset.SupersetSessionTest.respond;
import static de.civitascore.configadapter.superset.SupersetSessionTest.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Failure paths of the Superset client against a fake Superset on the JDK HTTP server. */
class SupersetResourceClientFailureTest {

  private static final String UUID_A = "94da2a04-f1c9-4cdf-903f-9458f3507917";

  private HttpServer server;
  private Client client;
  private String baseUrl;

  @BeforeEach
  void setUp() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    client = ClientBuilder.newClient();
    baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @AfterEach
  void tearDown() {
    client.close();
    server.stop(0);
  }

  private static SupersetSession mockSession() {
    SupersetSession session = mock(SupersetSession.class);
    when(session.getAccessToken()).thenReturn("test-token");
    return session;
  }

  /** Login gives the tokens t1, t2, ...; the given login number answers with HTTP 403. */
  private AtomicInteger serveLogin(int failingLogin) {
    AtomicInteger logins = new AtomicInteger();
    server.createContext(
        "/api/v1/security/login",
        exchange -> {
          int login = logins.incrementAndGet();
          if (login == failingLogin) {
            respond(exchange, 403, "{}");
            return;
          }
          respond(
              exchange, 200, "{\"access_token\":\"" + token("{\"sub\":\"" + login + "\"}") + "\"}");
        });
    server.createContext(
        "/api/v1/security/csrf_token/", exchange -> respond(exchange, 200, "{\"result\":\"c\"}"));
    return logins;
  }

  @Test
  void findDashboardByUuid_whenSessionExpired_logsInAgainAndRetries() throws Exception {
    AtomicInteger logins = serveLogin(0);
    List<String> tokens = new CopyOnWriteArrayList<>();
    server.createContext(
        "/api/v1/dashboard/",
        exchange -> {
          String authorization = exchange.getRequestHeaders().getFirst("Authorization");
          tokens.add(authorization);
          // The token of the first login has expired.
          if (authorization.equals("Bearer " + token("{\"sub\":\"1\"}"))) {
            respond(exchange, 401, "{}");
            return;
          }
          respond(exchange, 200, "{\"result\":[]}");
        });
    server.start();
    SupersetSession session = new SupersetSession(client, baseUrl, "service", "secret");
    session.authenticate();
    SupersetResourceClient resources = new SupersetResourceClient(client, session, baseUrl, 1);

    assertNull(resources.findDashboardByUuid(UUID_A));

    assertEquals(2, logins.get());
    assertEquals(2, tokens.size());
    assertFalse(tokens.get(0).equals(tokens.get(1)));
  }

  @Test
  void findDashboardByUuid_whenNewLoginFails_throwsRetryableStatus() throws Exception {
    serveLogin(2);
    server.createContext("/api/v1/dashboard/", exchange -> respond(exchange, 401, "{}"));
    server.start();
    SupersetSession session = new SupersetSession(client, baseUrl, "service", "secret");
    session.authenticate();
    SupersetResourceClient resources = new SupersetResourceClient(client, session, baseUrl, 1);

    SagaApiException e =
        assertThrows(SagaApiException.class, () -> resources.findDashboardByUuid(UUID_A));

    assertEquals(401, e.statusCode());
    assertTrue(SupersetSagaHandler.isTransient(e));
    assertFalse(session.isAuthenticated());
  }

  @Test
  void createDataset_whenDatasetExists_returnsExistingId() throws Exception {
    List<String> puts = new CopyOnWriteArrayList<>();
    server.createContext(
        "/api/v1/dataset/",
        exchange -> {
          String method = exchange.getRequestMethod();
          if ("POST".equals(method)) {
            respond(exchange, 422, "{\"message\":{\"table\":[\"already exists\"]}}");
          } else if ("PUT".equals(method)) {
            puts.add(exchange.getRequestURI().getPath());
            respond(exchange, 200, "{}");
          } else {
            respond(
                exchange,
                200,
                "{\"count\":1,\"result\":[{\"id\":9,\"table_name\":\"measurements\"}]}");
          }
        });
    server.start();
    SupersetResourceClient resources =
        new SupersetResourceClient(client, mockSession(), baseUrl, 1);

    int id =
        resources.createDataset(
            "geodata", "air_quality_7c1d9e10", "measurements", null, Map.of(), List.of());

    assertEquals(9, id);
    assertEquals(List.of("/api/v1/dataset/9"), puts);
  }

  @Test
  void createDataset_whenRejectedWithoutMatchingDataset_throws() throws Exception {
    server.createContext(
        "/api/v1/dataset/",
        exchange -> {
          if ("POST".equals(exchange.getRequestMethod())) {
            respond(exchange, 422, "{\"message\":\"table could not be read\"}");
          } else {
            respond(
                exchange, 200, "{\"count\":1,\"result\":[{\"id\":9,\"table_name\":\"other\"}]}");
          }
        });
    server.start();
    SupersetResourceClient resources =
        new SupersetResourceClient(client, mockSession(), baseUrl, 1);

    SagaApiException e =
        assertThrows(
            SagaApiException.class,
            () ->
                resources.createDataset(
                    "geodata", "air_quality_7c1d9e10", "measurements", null, Map.of(), List.of()));

    assertEquals(422, e.statusCode());
    assertFalse(SupersetSagaHandler.isTransient(e));
  }

  private static SupersetResourceClient.TrinoDatabaseConfig trinoConfig() {
    return new SupersetResourceClient.TrinoDatabaseConfig(
        "CORE",
        URI.create("https://trino:8443"),
        "superset_trino",
        "secret",
        "geodata",
        "information_schema",
        "https",
        true);
  }

  /**
   * A fake database API. {@code listAnswers} are the answers to the list calls in order (the last
   * one repeats); {@code storedExtra} is the extra of database 6.
   */
  private List<String> serveDatabases(int postStatus, String storedExtra, String... listAnswers) {
    List<String> writes = new CopyOnWriteArrayList<>();
    AtomicInteger lists = new AtomicInteger();
    ObjectMapper mapper = new ObjectMapper();
    server.createContext(
        "/api/v1/database/",
        exchange -> {
          String method = exchange.getRequestMethod();
          String path = exchange.getRequestURI().getPath();
          if ("POST".equals(method)) {
            writes.add("POST " + path);
            respond(exchange, postStatus, postStatus == 201 ? "{\"id\":5}" : "{}");
          } else if ("PUT".equals(method)) {
            writes.add("PUT " + path);
            respond(exchange, 200, "{}");
          } else if (path.equals("/api/v1/database/6")) {
            respond(
                exchange,
                200,
                mapper.writeValueAsString(Map.of("result", Map.of("id", 6, "extra", storedExtra))));
          } else {
            int call = Math.min(lists.getAndIncrement(), listAnswers.length - 1);
            respond(exchange, 200, listAnswers[call]);
          }
        });
    return writes;
  }

  private static final String NO_DATABASE = "{\"count\":0,\"result\":[]}";
  private static final String CORE_DATABASE =
      "{\"count\":1,\"result\":[{\"id\":6,\"database_name\":\"CORE\"}]}";

  @Test
  void ensureTrinoDatabase_withoutConnection_createsIt() {
    List<String> writes = serveDatabases(201, "", NO_DATABASE);
    server.start();
    SupersetResourceClient resources =
        new SupersetResourceClient(client, mockSession(), baseUrl, trinoConfig());

    assertEquals(5, resources.ensureTrinoDatabase());
    assertEquals(List.of("POST /api/v1/database/"), writes);
  }

  @Test
  void ensureTrinoDatabase_whenAnotherReplicaCreatedIt_reconcilesTheExistingOne() {
    // The POST loses the race with another replica; the connection has no fingerprint yet.
    List<String> writes = serveDatabases(422, "{}", NO_DATABASE, CORE_DATABASE);
    server.start();
    SupersetResourceClient resources =
        new SupersetResourceClient(client, mockSession(), baseUrl, trinoConfig());

    assertEquals(6, resources.ensureTrinoDatabase());
    assertEquals(List.of("POST /api/v1/database/", "PUT /api/v1/database/6"), writes);
  }

  @Test
  void ensureTrinoDatabase_withChangedOrSameConfiguration_rewritesOnlyAChangedOne() {
    String sameExtra = (String) trinoConfig().toSupersetPayload().get("extra");
    List<String> writes = serveDatabases(201, sameExtra, CORE_DATABASE);
    server.start();
    SupersetResourceClient resources =
        new SupersetResourceClient(client, mockSession(), baseUrl, trinoConfig());

    assertEquals(6, resources.ensureTrinoDatabase());
    assertTrue(writes.isEmpty(), "a connection with the same configuration stays as it is");

    SupersetResourceClient rotated =
        new SupersetResourceClient(
            client,
            mockSession(),
            baseUrl,
            new SupersetResourceClient.TrinoDatabaseConfig(
                "CORE",
                URI.create("https://trino:8443"),
                "superset_trino",
                "rotated",
                "geodata",
                "information_schema",
                "https",
                true));
    assertEquals(6, rotated.ensureTrinoDatabase());
    assertEquals(List.of("PUT /api/v1/database/6"), writes);
  }
}
