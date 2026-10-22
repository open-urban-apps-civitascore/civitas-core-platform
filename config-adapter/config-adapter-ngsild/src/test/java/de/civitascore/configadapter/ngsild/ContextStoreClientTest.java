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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import de.civitascore.configadapter.model.dataset.NgsiLdContextId;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ContextStoreClientTest {

  private static final String DS = NgsiLdSagaHandlerTest.DS;
  private static final NgsiLdContextId CONTEXT_ID =
      new NgsiLdContextId(NgsiLdSagaHandlerTest.ELEMENT, "WeatherObserved");

  private final OkHttpClient http = new OkHttpClient();
  private MockWebServer server;
  private FakePlatform platform;

  @BeforeEach
  void setUp() throws IOException {
    server = new MockWebServer();
    platform = new FakePlatform();
    server.setDispatcher(platform);
    server.start();
  }

  @AfterEach
  void tearDown() throws IOException {
    server.close();
  }

  private ContextStoreClient client(String path, String password) {
    return new ContextStoreClient(
        () -> http,
        new NgsiLdSettings.ContextStore(
            server.url(path).toString(), FakePlatform.STORE_USER, password));
  }

  private ContextStoreClient client() {
    return client("/context-store", FakePlatform.STORE_PASSWORD);
  }

  @Test
  void put_withValidIds_writesTheDocumentBelowTheDatasetFolder() {
    client().put(DS, CONTEXT_ID, Map.of("@context", Map.of("a", "https://example.org/a")));

    assertEquals(
        Map.of(DS, Map.of(CONTEXT_ID.value(), "{\"@context\":{\"a\":\"https://example.org/a\"}}")),
        platform.contextFolders);
    assertEquals(
        List.of(
            "PUT /context-store/" + DS + "/" + CONTEXT_ID.value() + " application/ld+json null"),
        platform.storeRequests);
  }

  @Test
  void put_withADatasetIdThatIsNoUuid_isRejectedBeforeAnyRequest() {
    ContextStoreClient client = client();
    for (String id : List.of("..", "../x", "ds-1", DS + "/x")) {
      assertThrows(IllegalArgumentException.class, () -> client.put(id, CONTEXT_ID, Map.of()), id);
      assertThrows(IllegalArgumentException.class, () -> client.deleteFolder(id), id);
    }
    assertEquals(0, server.getRequestCount());
  }

  @Test
  void deleteFolder_whenAbsent_isNoError() {
    assertFalse(client().deleteFolder(DS));
  }

  @Test
  void deleteFolder_whenPresent_deletesTheCollectionWithDepthInfinity() {
    platform.contextFolders.put(DS, new LinkedHashMap<>(Map.of("x:T", "{}")));

    assertTrue(client().deleteFolder(DS));
    assertEquals(
        List.of("DELETE /context-store/" + DS + "/ null infinity"), platform.storeRequests);
  }

  @Test
  void folders_listsTheDirectoriesOnly() {
    platform.contextFolders.put(DS, new LinkedHashMap<>());
    platform.contextRootFiles.add("readme.txt");

    assertEquals(
        List.of(DS),
        client("/context-store/", FakePlatform.STORE_PASSWORD).folders().stream()
            .map(ContextStoreClient.Folder::name)
            .toList());
    assertEquals(List.of("GET /context-store/ null null"), platform.storeRequests);
  }

  /** D17: the age of a folder comes from the {@code mtime} of the NGINX listing (RFC 1123). */
  @Test
  void folders_readsTheModificationTimeOfEachFolder() {
    platform.contextFolders.put(DS, new LinkedHashMap<>());
    platform.contextMtimes.put(DS, "Thu, 22 Oct 2026 19:50:06 GMT");

    assertEquals(
        List.of(
            new ContextStoreClient.Folder(DS, Optional.of(Instant.parse("2026-10-22T19:50:06Z")))),
        client().folders());
  }

  @Test
  void folders_withoutOrWithAnUnparsableModificationTime_haveNone() {
    String other = "6f1c2a3e-0000-4000-8000-000000000002";
    String third = "6f1c2a3e-0000-4000-8000-000000000003";
    platform.contextFolders.put(DS, new LinkedHashMap<>());
    platform.contextFolders.put(other, new LinkedHashMap<>());
    platform.contextFolders.put(third, new LinkedHashMap<>());
    platform.contextMtimes.put(DS, null);
    platform.contextMtimes.put(other, "yesterday");
    platform.contextMtimes.put(third, "2026-10-22T19:50:06Z");

    for (ContextStoreClient.Folder folder : client().folders()) {
      assertEquals(Optional.empty(), folder.modified(), folder.name());
    }
  }

  @Test
  void anyCall_withWrongCredentials_failsWith401WithoutThePassword() {
    ContextStoreClient client = client("/context-store", "wrong-secret");

    SagaApiException e = assertThrows(SagaApiException.class, client::folders);

    assertEquals(401, e.statusCode());
    assertFalse(e.getMessage().contains("wrong-secret"), e.getMessage());
  }

  @Test
  void anyCall_onAnError_carriesNoBody() {
    platform.failing.add(FakePlatform.CONTEXT_STORE);

    SagaApiException e =
        assertThrows(SagaApiException.class, () -> client().put(DS, CONTEXT_ID, Map.of()));

    assertEquals(500, e.statusCode());
    assertFalse(e.getMessage().contains("broker internals"), e.getMessage());
  }

  @Test
  void requests_carryBasicAuth() throws Exception {
    try (MockWebServer plain = new MockWebServer()) {
      plain.enqueue(new MockResponse.Builder().code(200).body("[]").build());
      plain.start();
      new ContextStoreClient(
              () -> http, new NgsiLdSettings.ContextStore(plain.url("/").toString(), "u", "p"))
          .folders();

      RecordedRequest request = plain.takeRequest();
      assertEquals(okhttp3.Credentials.basic("u", "p"), request.getHeaders().get("Authorization"));
      assertEquals("/", request.getUrl().encodedPath());
    }
  }
}
