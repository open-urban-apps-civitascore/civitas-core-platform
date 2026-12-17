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
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class SupersetResourceClientTest {

  @Test
  void restoreDashboard_restoresADeletedDashboardByItsUuid() throws Exception {
    String coreId = "94da2a04-f1c9-4cdf-903f-9458f3507917";
    AtomicReference<String> restoredPath = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dashboard/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          int status = 404;
          String response = "{\"message\":\"OK\"}";
          if ("POST".equals(exchange.getRequestMethod()) && path.endsWith("/restore")) {
            restoredPath.set(path);
            status = path.contains(coreId) ? 200 : 404;
          } else if ("GET".equals(exchange.getRequestMethod())) {
            status = 200;
            response = "{\"result\":[{\"id\":42,\"created_by\":{\"id\":7}}]}";
          }
          byte[] body = response.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(status, body.length);
          try (var responseBody = exchange.getResponseBody()) {
            responseBody.write(body);
          }
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = serviceSession();
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      assertTrue(resources.restoreDashboard(coreId));
      assertEquals("/api/v1/dashboard/" + coreId + "/restore", restoredPath.get());
      assertFalse(resources.restoreDashboard("0e1a6a5e-9a4f-4c55-9a39-4f3c1b0d2f11"));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void ensureDatasetCreatorRole_keepsTheExistingPermissionOfTheRole() throws Exception {
    AtomicReference<String> grantedBody = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          String body;
          if (path.equals("/api/v1/security/roles/")) {
            body =
                "{\"count\":1,\"result\":[{\"id\":5,\"name\":\"CORE Dashboard Dataset Creator\"}]}";
          } else if (path.equals("/api/v1/database/7")) {
            body = "{\"result\":{\"id\":7,\"perm\":\"[CORE].(id:7)\"}}";
          } else if (path.equals("/api/v1/security/permissions-resources/")) {
            body =
                "{\"count\":2,\"result\":["
                    + "{\"id\":11,\"permission\":{\"name\":\"database_access\"},"
                    + "\"view_menu\":{\"name\":\"[CORE].(id:7)\"}},"
                    + "{\"id\":12,\"permission\":{\"name\":\"can_write\"},"
                    + "\"view_menu\":{\"name\":\"Dataset\"}}]}";
          } else if (path.equals("/api/v1/security/roles/5/permissions/")) {
            body = "{\"result\":[{\"id\":12}]}";
          } else if (path.equals("/api/v1/security/roles/5/permissions")
              && "POST".equals(exchange.getRequestMethod())) {
            grantedBody.set(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            body = "{}";
          } else {
            body = "{\"count\":0,\"result\":[]}";
          }
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          try (var responseBody = exchange.getResponseBody()) {
            responseBody.write(bytes);
          }
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      resources.ensureDatasetCreatorRole(7);

      assertEquals(
          List.of(12, 11),
          new ObjectMapper()
              .convertValue(
                  new ObjectMapper().readTree(grantedBody.get()).path("permission_view_menu_ids"),
                  List.class));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void createDashboard_withCoreUuid_setsStableSupersetUuid() throws Exception {
    String coreId = "94da2a04-f1c9-4cdf-903f-9458f3507917";
    AtomicReference<String> createdBody = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dashboard/",
        exchange -> {
          byte[] body;
          if ("POST".equals(exchange.getRequestMethod())) {
            createdBody.set(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            body = "{\"id\":42}".getBytes(StandardCharsets.UTF_8);
          } else {
            body = "{\"result\":[]}".getBytes(StandardCharsets.UTF_8);
          }
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (var responseBody = exchange.getResponseBody()) {
            responseBody.write(body);
          }
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      assertEquals(
          42,
          resources.createDashboard(coreId, "Dashboard", null, List.of(), List.of(), false, null));
      assertEquals(coreId, new ObjectMapper().readTree(createdBody.get()).path("uuid").asText());
    } finally {
      server.stop(0);
    }
  }

  @Test
  void createDashboard_withCoreUuid_reusesExistingDashboard() throws Exception {
    AtomicInteger posts = new AtomicInteger();
    AtomicInteger updates = new AtomicInteger();
    AtomicReference<String> updateBody = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dashboard/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          byte[] body;
          if (path.endsWith("/42") && "GET".equals(exchange.getRequestMethod())) {
            body = "{\"result\":{\"id\":42}}".getBytes(StandardCharsets.UTF_8);
          } else if (path.endsWith("/42") && "PUT".equals(exchange.getRequestMethod())) {
            updates.incrementAndGet();
            updateBody.set(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            body = "{\"result\":{\"id\":42}}".getBytes(StandardCharsets.UTF_8);
          } else if ("POST".equals(exchange.getRequestMethod())) {
            posts.incrementAndGet();
            body = "{\"id\":43}".getBytes(StandardCharsets.UTF_8);
          } else {
            body =
                "{\"result\":[{\"id\":42,\"created_by\":{\"id\":7}}]}"
                    .getBytes(StandardCharsets.UTF_8);
          }
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (var responseBody = exchange.getResponseBody()) {
            responseBody.write(body);
          }
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = serviceSession();
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      assertEquals(
          42,
          resources.createDashboard(
              "94da2a04-f1c9-4cdf-903f-9458f3507917",
              "Dashboard",
              null,
              List.of(),
              List.of(),
              false,
              null));
      assertEquals(1, updates.get());
      assertEquals(0, posts.get());
      assertFalse(new ObjectMapper().readTree(updateBody.get()).has("published"));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void createDashboard_writesTheCorePublicationState() throws Exception {
    AtomicReference<String> createdBody = new AtomicReference<>();
    AtomicReference<String> updateBody = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dashboard/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          String method = exchange.getRequestMethod();
          byte[] body;
          if (path.endsWith("/42") && "GET".equals(method)) {
            body = "{\"result\":{\"id\":42}}".getBytes(StandardCharsets.UTF_8);
          } else if (path.endsWith("/42") && "PUT".equals(method)) {
            updateBody.set(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            body = "{\"result\":{\"id\":42}}".getBytes(StandardCharsets.UTF_8);
          } else if ("POST".equals(method)) {
            createdBody.set(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            body = "{\"id\":43}".getBytes(StandardCharsets.UTF_8);
          } else {
            body = "{\"result\":[]}".getBytes(StandardCharsets.UTF_8);
          }
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (var responseBody = exchange.getResponseBody()) {
            responseBody.write(body);
          }
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);
      ObjectMapper mapper = new ObjectMapper();

      assertEquals(
          43,
          resources.createDashboard(
              "94da2a04-f1c9-4cdf-903f-9458f3507917",
              "Dashboard",
              null,
              List.of(),
              List.of(),
              false,
              true));
      assertTrue(mapper.readTree(createdBody.get()).path("published").asBoolean());

      assertTrue(
          resources.syncDashboardAccess(42, "Dashboard", null, List.of(), List.of(), false, false));
      assertTrue(mapper.readTree(updateBody.get()).has("published"));
      assertFalse(mapper.readTree(updateBody.get()).path("published").asBoolean());
    } finally {
      server.stop(0);
    }
  }

  @Test
  void unpublishDashboard_withdrawsPublicationAndRemovesOnlyThePublicViewer() throws Exception {
    AtomicReference<String> updateBody = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dashboard/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          String method = exchange.getRequestMethod();
          byte[] body;
          if (path.endsWith("/42") && "GET".equals(method)) {
            body =
                ("{\"result\":{\"id\":42,\"published\":true,\"viewers\":["
                        + "{\"id\":7,\"label\":\"Public\",\"type\":2},"
                        + "{\"id\":8,\"label\":\"Leser\",\"type\":3}]}}")
                    .getBytes(StandardCharsets.UTF_8);
          } else if (path.endsWith("/42") && "PUT".equals(method)) {
            updateBody.set(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            body = "{\"result\":{\"id\":42}}".getBytes(StandardCharsets.UTF_8);
          } else {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
          }
          respond(exchange, body);
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);
      ObjectMapper mapper = new ObjectMapper();

      assertTrue(resources.unpublishDashboard(42));
      var update = mapper.readTree(updateBody.get());
      assertFalse(update.path("published").asBoolean(true));
      assertEquals(List.of(8), mapper.convertValue(update.path("viewers"), List.class));

      assertFalse(resources.unpublishDashboard(99));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void findPostgisDatasetsByCivitasId_withMultiplePages_findsLaterDataset() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    AtomicInteger requests = new AtomicInteger();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dataset/",
        exchange -> {
          String query =
              URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
          int page = query.contains("page:1") ? 1 : 0;
          requests.incrementAndGet();
          String datasetId = page == 0 ? "other" : "target";
          byte[] body =
              mapper.writeValueAsBytes(
                  Map.of(
                      "count",
                      2,
                      "result",
                      List.of(
                          Map.of(
                              "id",
                              page + 1,
                              "table_name",
                              "table_" + page,
                              "extra",
                              mapper.writeValueAsString(Map.of("civitasDatasetId", datasetId))))));
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (var responseBody = exchange.getResponseBody()) {
            responseBody.write(body);
          }
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      assertEquals(Map.of("table_1", 2), resources.findPostgisDatasetsByCivitasId("target"));
      assertEquals(2, requests.get());
    } finally {
      server.stop(0);
    }
  }

  /** A session of the service account with the Superset user id 7. */
  private static SupersetSession serviceSession() {
    SupersetSession session = mock(SupersetSession.class);
    when(session.getAccessToken()).thenReturn("test-token");
    when(session.getUserId()).thenReturn(7);
    return session;
  }

  @Test
  void findDashboardByUuid_withDashboardOfOtherUser_throwsConflict() throws Exception {
    AtomicInteger writes = new AtomicInteger();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dashboard/",
        exchange -> {
          if (!"GET".equals(exchange.getRequestMethod())) {
            writes.incrementAndGet();
          }
          // A Superset user (id 12) made a dashboard with the CORE dashboard id as UUID.
          respond(
              exchange,
              "{\"result\":[{\"id\":42,\"created_by\":{\"id\":12}}]}"
                  .getBytes(StandardCharsets.UTF_8));
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, serviceSession(), "http://127.0.0.1:" + server.getAddress().getPort(), 1);
      String uuid = "94da2a04-f1c9-4cdf-903f-9458f3507917";

      SagaApiException e =
          assertThrows(SagaApiException.class, () -> resources.findDashboardByUuid(uuid));
      assertEquals(409, e.statusCode());
      assertFalse(SupersetSagaHandler.isTransient(e));
      assertThrows(
          SagaApiException.class,
          () ->
              resources.createDashboard(uuid, "Dashboard", null, List.of(), List.of(), true, true));
      assertEquals(0, writes.get());
    } finally {
      server.stop(0);
    }
  }

  @Test
  void restoreDashboard_withDashboardOfOtherUser_deletesItAgainAndThrows() throws Exception {
    String coreId = "94da2a04-f1c9-4cdf-903f-9458f3507917";
    List<String> requests = new CopyOnWriteArrayList<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dashboard/",
        exchange -> {
          requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
          respond(
              exchange,
              "{\"result\":[{\"id\":42,\"created_by\":{\"id\":12}}]}"
                  .getBytes(StandardCharsets.UTF_8));
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, serviceSession(), "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      SagaApiException e =
          assertThrows(SagaApiException.class, () -> resources.restoreDashboard(coreId));

      assertEquals(409, e.statusCode());
      assertEquals(
          List.of(
              "POST /api/v1/dashboard/" + coreId + "/restore",
              "GET /api/v1/dashboard/",
              "DELETE /api/v1/dashboard/42"),
          requests);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void deleteDashboardByUuid_deletesOnlyADashboardOfTheServiceAccount() throws Exception {
    String own = "5d1c8a4e-2f3b-4c6d-9e8f-0a1b2c3d4e5f";
    String foreign = "6e2d9b5f-3a4c-4d7e-8f90-1b2c3d4e5f60";
    List<String> deletes = new CopyOnWriteArrayList<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          if ("DELETE".equals(exchange.getRequestMethod())) {
            deletes.add(path);
            respond(exchange, "{}".getBytes(StandardCharsets.UTF_8));
            return;
          }
          String rawQuery = exchange.getRequestURI().getRawQuery();
          String query =
              rawQuery == null ? "" : URLDecoder.decode(rawQuery, StandardCharsets.UTF_8);
          String body;
          if (path.equals("/api/v1/dashboard/") && query.contains(own)) {
            body = "{\"result\":[{\"id\":31,\"created_by\":{\"id\":7}}]}";
          } else if (path.equals("/api/v1/dashboard/") && query.contains(foreign)) {
            body = "{\"result\":[{\"id\":32,\"created_by\":{\"id\":12}}]}";
          } else if (path.equals("/api/v1/dashboard/31/charts")) {
            body = "{\"result\":[{\"id\":5}]}";
          } else if (path.equals("/api/v1/chart/5")) {
            body = "{\"result\":{\"dashboards\":[{\"id\":31}]}}";
          } else {
            body = "{\"result\":[]}";
          }
          respond(exchange, body.getBytes(StandardCharsets.UTF_8));
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, serviceSession(), "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      resources.deleteDashboardByUuid(own);
      resources.deleteDashboardByUuid(foreign);
      resources.deleteDashboardByUuid("7f3e0c60-4b5d-4e8f-9a01-2c3d4e5f6071");

      assertEquals(List.of("/api/v1/chart/5", "/api/v1/dashboard/31"), deletes);
    } finally {
      server.stop(0);
    }
  }

  private static void respond(com.sun.net.httpserver.HttpExchange exchange, byte[] body)
      throws java.io.IOException {
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(200, body.length);
    try (var responseBody = exchange.getResponseBody()) {
      responseBody.write(body);
    }
  }

  private static final String GROUP_A = "11111111-1111-1111-1111-111111111111";
  private static final String GROUP_B = "22222222-2222-2222-2222-222222222222";

  /** Answers the editor-subject lookup for CORE groups A (subject 31) and B (subject 32). */
  private static void serveEditorSubjects(HttpServer server, ObjectMapper mapper) {
    server.createContext(
        "/api/v1/dashboard/related/editors",
        exchange ->
            respond(
                exchange,
                mapper.writeValueAsBytes(
                    Map.of(
                        "result",
                        List.of(
                            Map.of(
                                "value",
                                31,
                                "extra",
                                Map.of(
                                    "secondary_label",
                                    "Managed by CIVITAS CORE; group id=" + GROUP_A)),
                            Map.of(
                                "value",
                                32,
                                "extra",
                                Map.of(
                                    "secondary_label",
                                    "Managed by CIVITAS CORE; group id=" + GROUP_B)))))));
  }

  @Test
  void reconcileDatasetCreatorGroups_grantsAndRevokesAcrossAllGroupPages() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    Map<String, String> puts = new ConcurrentHashMap<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    serveEditorSubjects(server, mapper);
    server.createContext(
        "/api/v1/security/roles/",
        exchange ->
            respond(
                exchange,
                mapper.writeValueAsBytes(
                    Map.of(
                        "count",
                        1,
                        "result",
                        List.of(Map.of("id", 5, "name", "CORE Dashboard Dataset Creator"))))));
    server.createContext(
        "/api/v1/security/groups/",
        exchange -> {
          if ("PUT".equals(exchange.getRequestMethod())) {
            puts.put(
                exchange.getRequestURI().getPath(),
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, "{}".getBytes(StandardCharsets.UTF_8));
            return;
          }
          String query =
              URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
          List<Map<String, Object>> page =
              query.contains("page:1")
                  ? List.of(
                      Map.of("id", 3, "name", "manual-group", "roles", List.of(Map.of("id", 9))))
                  : List.of(
                      Map.of("id", 1, "name", "core-" + GROUP_A, "roles", List.of(Map.of("id", 9))),
                      Map.of(
                          "id",
                          2,
                          "name",
                          "core-" + GROUP_B,
                          "roles",
                          List.of(Map.of("id", 5), Map.of("id", 9))));
          respond(exchange, mapper.writeValueAsBytes(Map.of("count", 3, "result", page)));
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      resources.reconcileDatasetCreatorGroups(List.of(GROUP_A));

      assertEquals(
          List.of(9, 5),
          mapper.convertValue(
              mapper.readTree(puts.get("/api/v1/security/groups/1")).path("roles"),
              new com.fasterxml.jackson.core.type.TypeReference<List<Integer>>() {}));
      assertEquals(
          List.of(9),
          mapper.convertValue(
              mapper.readTree(puts.get("/api/v1/security/groups/2")).path("roles"),
              new com.fasterxml.jackson.core.type.TypeReference<List<Integer>>() {}));
      assertFalse(puts.containsKey("/api/v1/security/groups/3"));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void syncDatasetEditors_replacesEditorsWithCoreGroups() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    AtomicReference<String> putBody = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    serveEditorSubjects(server, mapper);
    server.createContext(
        "/api/v1/dataset/",
        exchange -> {
          if ("PUT".equals(exchange.getRequestMethod())) {
            putBody.set(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          }
          // A manually assigned editor (subject 99) must not survive the sync.
          respond(
              exchange,
              mapper.writeValueAsBytes(
                  Map.of("result", Map.of("editors", List.of(Map.of("id", 99))))));
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      resources.syncDatasetEditors(7, List.of(GROUP_B));

      assertEquals(
          List.of(32),
          mapper.convertValue(
              mapper.readTree(putBody.get()).path("editors"),
              new com.fasterxml.jackson.core.type.TypeReference<List<Integer>>() {}));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void syncDatasetEditors_resolvesAllCoreGroupsWithOneLookup() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    AtomicInteger lookups = new AtomicInteger();
    AtomicReference<String> putBody = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    serveEditorSubjects(server, mapper);
    server.removeContext("/api/v1/dashboard/related/editors");
    server.createContext(
        "/api/v1/dashboard/related/editors",
        exchange -> {
          lookups.incrementAndGet();
          respond(
              exchange,
              mapper.writeValueAsBytes(
                  Map.of(
                      "result",
                      List.of(
                          Map.of(
                              "value",
                              31,
                              "extra",
                              Map.of(
                                  "secondary_label",
                                  "Managed by CIVITAS CORE; group id=" + GROUP_A)),
                          Map.of(
                              "value",
                              32,
                              "extra",
                              Map.of(
                                  "secondary_label",
                                  "Managed by CIVITAS CORE; group id=" + GROUP_B))))));
        });
    server.createContext(
        "/api/v1/dataset/",
        exchange -> {
          if ("PUT".equals(exchange.getRequestMethod())) {
            putBody.set(
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          }
          respond(
              exchange, mapper.writeValueAsBytes(Map.of("result", Map.of("editors", List.of()))));
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      resources.syncDatasetEditors(7, List.of(GROUP_A, GROUP_B));
      resources.syncDatasetEditors(8, List.of(GROUP_B));

      assertEquals(1, lookups.get());
      assertEquals(
          List.of(32),
          mapper.convertValue(
              mapper.readTree(putBody.get()).path("editors"),
              new com.fasterxml.jackson.core.type.TypeReference<List<Integer>>() {}));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void syncDatasetEditors_withSubjectsOnTwoPages_findsGroupOnSecondPage() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    List<String> queries = new CopyOnWriteArrayList<>();
    AtomicInteger groupPosts = new AtomicInteger();
    AtomicReference<String> putBody = new AtomicReference<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dashboard/related/editors",
        exchange -> {
          String query =
              URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
          queries.add(query);
          // Superset caps the page size, so group B is on the second page.
          String groupId = query.contains("page:1,") ? GROUP_B : GROUP_A;
          int subjectId = query.contains("page:1,") ? 32 : 31;
          respond(
              exchange,
              mapper.writeValueAsBytes(
                  Map.of(
                      "count",
                      2,
                      "result",
                      List.of(
                          Map.of(
                              "value",
                              subjectId,
                              "extra",
                              Map.of(
                                  "secondary_label",
                                  "Managed by CIVITAS CORE; group id=" + groupId))))));
        });
    server.createContext(
        "/api/v1/security/groups/",
        exchange -> {
          groupPosts.incrementAndGet();
          respond(exchange, "{}".getBytes(StandardCharsets.UTF_8));
        });
    server.createContext(
        "/api/v1/dataset/",
        exchange -> {
          putBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          respond(exchange, "{}".getBytes(StandardCharsets.UTF_8));
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      assertTrue(resources.syncDatasetEditors(7, List.of(GROUP_B)));

      assertEquals(
          List.of(32),
          mapper.convertValue(
              mapper.readTree(putBody.get()).path("editors"),
              new com.fasterxml.jackson.core.type.TypeReference<List<Integer>>() {}));
      assertEquals(0, groupPosts.get());
      assertEquals(2, queries.size());
      assertTrue(queries.stream().allMatch(query -> query.contains("page_size:100)")));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void deleteDashboardAndUnusedCharts_whenChartDeleteFails_retryDeletesChartAndDashboard()
      throws Exception {
    List<String> deletes = new CopyOnWriteArrayList<>();
    AtomicInteger chartDeleteAttempts = new AtomicInteger();
    Set<String> deleted = ConcurrentHashMap.newKeySet();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/",
        exchange -> {
          String path = exchange.getRequestURI().getPath();
          String method = exchange.getRequestMethod();
          if (deleted.contains(path)) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
          }
          if ("DELETE".equals(method)) {
            // The first delete of chart 2 fails, for example with a Superset timeout.
            if (path.equals("/api/v1/chart/2") && chartDeleteAttempts.incrementAndGet() == 1) {
              exchange.sendResponseHeaders(500, -1);
              exchange.close();
              return;
            }
            deletes.add(path);
            deleted.add(path);
            if (path.equals("/api/v1/dashboard/42")) {
              deleted.add("/api/v1/dashboard/42/charts");
            }
            respond(exchange, "{}".getBytes(StandardCharsets.UTF_8));
            return;
          }
          String body =
              switch (path) {
                case "/api/v1/dashboard/42/charts" ->
                    deleted.contains("/api/v1/chart/2")
                        ? "{\"result\":[{\"id\":1}]}"
                        : "{\"result\":[{\"id\":1},{\"id\":2}]}";
                // Chart 1 is also on dashboard 43 and must stay.
                case "/api/v1/chart/1" -> "{\"result\":{\"dashboards\":[{\"id\":42},{\"id\":43}]}}";
                case "/api/v1/chart/2" -> "{\"result\":{\"dashboards\":[{\"id\":42}]}}";
                default -> "{}";
              };
          respond(exchange, body.getBytes(StandardCharsets.UTF_8));
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);

      assertThrows(SagaApiException.class, () -> resources.deleteDashboardAndUnusedCharts(42));
      assertTrue(deletes.isEmpty(), "the dashboard must stay until its charts are gone");

      resources.deleteDashboardAndUnusedCharts(42);

      assertEquals(List.of("/api/v1/chart/2", "/api/v1/dashboard/42"), deletes);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void rateLimitedRequestIsSentAgainAfterRetryAfter() throws Exception {
    AtomicInteger calls = new AtomicInteger();
    List<Long> pauses = new java.util.ArrayList<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dashboard/",
        exchange -> {
          if (calls.incrementAndGet() <= 2) {
            exchange.getResponseHeaders().set("Retry-After", "2");
            exchange.sendResponseHeaders(429, -1);
            exchange.close();
            return;
          }
          respond(
              exchange,
              "{\"result\":[{\"id\":42,\"created_by\":{\"id\":7}}]}"
                  .getBytes(StandardCharsets.UTF_8));
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = serviceSession();
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);
      resources.setSleeper(pauses::add);

      assertEquals(42, resources.findDashboardByUuid("94da2a04-f1c9-4cdf-903f-9458f3507917"));
      assertEquals(3, calls.get());
      assertEquals(List.of(2000L, 2000L), pauses);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void withRateLimitRetry_whenStepBudgetIsUsedUp_failsWithRetryableStatus() throws Exception {
    AtomicInteger calls = new AtomicInteger();
    List<Long> pauses = new CopyOnWriteArrayList<>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/dashboard/",
        exchange -> {
          calls.incrementAndGet();
          exchange.getResponseHeaders().set("Retry-After", "30");
          exchange.sendResponseHeaders(429, -1);
          exchange.close();
        });
    server.start();
    try (Client client = ClientBuilder.newClient()) {
      SupersetSession session = mock(SupersetSession.class);
      when(session.getAccessToken()).thenReturn("test-token");
      SupersetResourceClient resources =
          new SupersetResourceClient(
              client, session, "http://127.0.0.1:" + server.getAddress().getPort(), 1);
      resources.setSleeper(pauses::add);
      String uuid = "94da2a04-f1c9-4cdf-903f-9458f3507917";

      resources.startRateLimitBudget("message-1");
      SagaApiException first =
          assertThrows(SagaApiException.class, () -> resources.findDashboardByUuid(uuid));
      assertEquals(429, first.statusCode());
      assertEquals(List.of(30_000L, 30_000L), pauses);
      assertEquals(3, calls.get());

      // A new attempt of the same step has no wait time left.
      resources.startRateLimitBudget("message-1");
      assertThrows(SagaApiException.class, () -> resources.findDashboardByUuid(uuid));
      assertEquals(2, pauses.size());

      // The next step gets a new budget.
      resources.startRateLimitBudget("message-2");
      assertThrows(SagaApiException.class, () -> resources.findDashboardByUuid(uuid));
      assertEquals(4, pauses.size());
      assertTrue(SupersetSagaHandler.isTransient(first));
    } finally {
      server.stop(0);
    }
  }

  @Test
  void rateLimitPauseGrowsWithoutRetryAfterAndHasALimit() {
    for (int retry = 0; retry < SupersetResourceClient.MAX_RATE_LIMIT_RETRIES; retry++) {
      long base = Math.min(500L << retry, 30_000L);
      long delay = SupersetResourceClient.rateLimitDelayMs(null, retry);
      assertTrue(delay >= base / 2 && delay <= base, "retry " + retry + ": " + delay);
    }
    assertEquals(30_000L, SupersetResourceClient.rateLimitDelayMs("120", 0));
    assertEquals(0L, SupersetResourceClient.rateLimitDelayMs("-1", 0));
  }

  private static SupersetResourceClient.TrinoDatabaseConfig trinoConfig(String password) {
    return new SupersetResourceClient.TrinoDatabaseConfig(
        "CORE",
        URI.create("https://trino:8443"),
        "superset_trino",
        password,
        "geodata",
        "information_schema",
        "https",
        true);
  }

  @Test
  void trinoConfigFingerprint_detectsRotatedPasswordWithoutStoringIt() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    Map<String, Object> payload = trinoConfig("old-secret").toSupersetPayload();
    String extra = (String) payload.get("extra");
    var stored =
        mapper.readTree(extra).path(SupersetResourceClient.TrinoDatabaseConfig.FINGERPRINT_KEY);

    assertTrue(trinoConfig("old-secret").matches(stored));
    assertFalse(trinoConfig("new-secret").matches(stored));
    assertFalse(trinoConfig("old-secret").matches(null));
    assertFalse(extra.contains("old-secret"));
  }

  @Test
  void toSupersetPayload_withConfig_cachesQueryResultsPerUser() throws Exception {
    Map<String, Object> payload = trinoConfig("secret").toSupersetPayload();

    // Trino decides per impersonated user, so the cache key must contain the user.
    assertEquals(true, payload.get("impersonate_user"));
    assertTrue(
        new ObjectMapper()
            .readTree((String) payload.get("extra"))
            .path("per_user_caching")
            .asBoolean(false));
  }

  @Test
  void toSupersetPayload_withHttp_sendsNoAllowInsecureAuth() throws Exception {
    SupersetResourceClient.TrinoDatabaseConfig config =
        new SupersetResourceClient.TrinoDatabaseConfig(
            "CORE",
            URI.create("http://trino:8080"),
            "superset_trino",
            "secret",
            "geodata",
            "information_schema",
            "http",
            true);

    var connectArgs =
        new ObjectMapper()
            .readTree((String) config.toSupersetPayload().get("extra"))
            .path("engine_params")
            .path("connect_args");

    // Trino accepts no password over HTTP, and trino clients before 0.340.0 refuse the argument.
    assertEquals("http", connectArgs.path("http_scheme").asText());
    assertFalse(connectArgs.has("allow_insecure_auth"));
  }

  @Test
  void toSupersetPayload_withHttps_doesNotAllowInsecureAuth() throws Exception {
    var connectArgs =
        new ObjectMapper()
            .readTree((String) trinoConfig("secret").toSupersetPayload().get("extra"))
            .path("engine_params")
            .path("connect_args");

    assertEquals("https", connectArgs.path("http_scheme").asText());
    assertFalse(connectArgs.has("allow_insecure_auth"));
  }

  @Test
  void toSupersetPayload_withConfig_doesNotSendTopLevelMultiCatalogFlag() throws Exception {
    Map<String, Object> payload = trinoConfig("secret").toSupersetPayload();

    // Superset reads this flag only from extra; the connection allows one catalog.
    assertFalse(payload.containsKey("allow_multi_catalog"));
    assertFalse(
        new ObjectMapper().readTree((String) payload.get("extra")).has("allow_multi_catalog"));
  }

  private static SupersetResourceClient.TrinoDatabaseConfig trinoConfigWithServerCert(
      String serverCert) {
    return new SupersetResourceClient.TrinoDatabaseConfig(
        "CORE",
        URI.create("https://trino:8443"),
        "superset_trino",
        "secret",
        "geodata",
        "information_schema",
        "https",
        true,
        serverCert);
  }

  @Test
  void toSupersetPayload_withServerCert_sendsServerCert() {
    Map<String, Object> payload =
        trinoConfigWithServerCert("-----BEGIN CERTIFICATE-----\nCA\n-----END CERTIFICATE-----\n")
            .toSupersetPayload();

    // Superset verifies Trino against this CA certificate.
    assertEquals(
        "-----BEGIN CERTIFICATE-----\nCA\n-----END CERTIFICATE-----\n", payload.get("server_cert"));
  }

  @Test
  void toSupersetPayload_withoutServerCert_sendsNoServerCert() {
    assertFalse(trinoConfig("secret").toSupersetPayload().containsKey("server_cert"));
    assertFalse(trinoConfigWithServerCert(" ").toSupersetPayload().containsKey("server_cert"));
  }

  @Test
  void trinoConfigFingerprint_detectsChangedServerCert() throws Exception {
    String extra = (String) trinoConfigWithServerCert("old-ca").toSupersetPayload().get("extra");
    var stored =
        new ObjectMapper()
            .readTree(extra)
            .path(SupersetResourceClient.TrinoDatabaseConfig.FINGERPRINT_KEY);

    assertTrue(trinoConfigWithServerCert("old-ca").matches(stored));
    assertFalse(trinoConfigWithServerCert("new-ca").matches(stored));
    assertFalse(trinoConfig("secret").matches(stored));
  }

  @Test
  void trinoConfig_withServerCertAndHttp_isRejected() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new SupersetResourceClient.TrinoDatabaseConfig(
                "CORE",
                URI.create("http://trino:8080"),
                "superset_trino",
                "secret",
                "geodata",
                "information_schema",
                "http",
                true,
                "ca"));
  }
}
