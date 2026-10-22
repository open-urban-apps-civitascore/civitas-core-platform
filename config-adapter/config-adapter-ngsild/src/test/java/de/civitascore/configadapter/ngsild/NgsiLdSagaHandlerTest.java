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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.adapter.SagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.configuration.AdapterConfig;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import mockwebserver3.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class NgsiLdSagaHandlerTest {

  static final String DS = "6f1c2a3e-0000-4000-8000-000000000001";
  static final String OTHER = "6f1c2a3e-0000-4000-8000-000000000002";
  static final String POOL = "aa000000-0000-4000-8000-000000000001";
  static final String ALICE = "11111111-0000-4000-8000-000000000001";
  static final Instant NOW = Instant.parse("2026-10-15T12:00:00Z");

  private MockWebServer server;
  private FakePlatform platform;
  private NgsiLdSagaHandler handler;

  static String sub(String datasetId, String owner, String local) {
    return "urn:ngsi-ld:Subscription:" + datasetId + ":" + owner + ":" + local;
  }

  static String entity(String datasetId, String type, String local) {
    return "urn:ngsi-ld:" + datasetId + ":" + type + ":" + local;
  }

  private static final String CONTEXT_INTERNAL_BASE = "http://civitas-context-backend:8080";
  static final String ELEMENT =
      "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0";
  private static final String CONTEXT_ID = ELEMENT + ":WeatherObserved";

  static AdapterConfig config(Map<String, String> properties) {
    AdapterConfig config = mock(AdapterConfig.class);
    properties.forEach((key, value) -> when(config.getProperty(key)).thenReturn(value));
    return config;
  }

  @BeforeEach
  void setUp() throws IOException {
    server = new MockWebServer();
    platform = new FakePlatform();
    server.setDispatcher(platform);
    server.start();
    handler = handler("false");
  }

  private NgsiLdSagaHandler handler(String historyEnabled) {
    String base = server.url("/").toString();
    NgsiLdSagaHandler created = new NgsiLdSagaHandler(Clock.fixed(NOW, ZoneOffset.UTC));
    created.initialize(
        config(
            Map.of(
                "ngsild.scorpio.url",
                base,
                "ngsild.authz.user-context.url",
                base + "authz/user-context",
                "ngsild.portal.dataset-state.url",
                base + "authz/dataset-pool/",
                "ngsild.history.enabled",
                historyEnabled,
                "ngsild.context.internal.base",
                CONTEXT_INTERNAL_BASE + "/",
                "ngsild.context.store.url",
                base + "context-store/",
                "ngsild.context.store.username",
                FakePlatform.STORE_USER,
                "ngsild.context.store.password",
                FakePlatform.STORE_PASSWORD)));
    return created;
  }

  /** A handler with {@code ngsild.context.reconcile.grace} set (D17). */
  private NgsiLdSagaHandler handlerWithGrace(String grace) {
    return handlerWith("ngsild.context.reconcile.grace", grace);
  }

  /** A handler with the complete settings and one property set to the given value. */
  private NgsiLdSagaHandler handlerWith(String key, String value) {
    String base = server.url("/").toString();
    NgsiLdSagaHandler created = new NgsiLdSagaHandler(Clock.fixed(NOW, ZoneOffset.UTC));
    Map<String, String> properties = new HashMap<>();
    properties.put("ngsild.scorpio.url", base);
    properties.put("ngsild.authz.user-context.url", base + "authz/user-context");
    properties.put("ngsild.portal.dataset-state.url", base + "authz/dataset-pool/");
    properties.put("ngsild.context.internal.base", CONTEXT_INTERNAL_BASE);
    properties.put("ngsild.context.store.url", base + "context-store");
    properties.put("ngsild.context.store.username", FakePlatform.STORE_USER);
    properties.put("ngsild.context.store.password", FakePlatform.STORE_PASSWORD);
    properties.put(key, value);
    created.initialize(config(properties));
    return created;
  }

  /** Scorpio keeps the history ({@code ngsild.history.enabled=true}). */
  private void historyOn() {
    handler.close();
    handler = handler("true");
  }

  @AfterEach
  void tearDown() throws IOException {
    handler.close();
    server.close();
  }

  private SagaCommandResult handle(String type, String operation, Map<String, Object> payload) {
    return handler.handle(
        new SagaCommandMessage(type, "m-1", "saga-1", "ngsild-step", "ngsild", operation, payload));
  }

  private SagaCommandResult execute(String operation, Map<String, Object> payload) {
    return handle("EXECUTE_STEP", operation, payload);
  }

  private static Map<String, Object> dataset(String datasetId) {
    Map<String, Object> payload = new HashMap<>();
    payload.put("datasetId", datasetId);
    return payload;
  }

  @Test
  @DisplayName("is discovered by ServiceLoader under the adapter name 'ngsild'")
  void isDiscoveredByServiceLoader() {
    boolean found =
        ServiceLoader.load(SagaCommandHandler.class).stream()
            .anyMatch(provider -> provider.type() == NgsiLdSagaHandler.class);
    assertTrue(found);
    assertEquals("ngsild", handler.adapter());
  }

  @Test
  void unknownOperationFails() {
    assertEquals("STEP_FAILED", execute("FOO", dataset(DS)).type());
  }

  @Test
  void rejectsADatasetIdThatIsNoUuid() {
    SagaCommandResult result = execute("PAUSE", dataset("x.*|urn"));

    assertEquals("STEP_FAILED", result.type());
    assertTrue(platform.requests.isEmpty());
  }

  /** A release payload whose named APIs have the given standards and subscription switches. */
  @SafeVarargs
  private static Map<String, Object> release(Map<String, Object>... namedApis) {
    Map<String, Object> payload = dataset(DS);
    payload.put("namedApis", List.of(namedApis));
    return payload;
  }

  private static Map<String, Object> api(String slug, String standard, Object enabled) {
    Map<String, Object> api = new HashMap<>();
    api.put("slug", slug);
    api.put("standard", standard);
    if (enabled != null) {
      api.put("subscriptionsEnabled", enabled);
    }
    return api;
  }

  /** Adds one complete NGSI_LD sink with a context document for each entity type (C13). */
  static Map<String, Object> withSinks(Map<String, Object> payload, String... entityTypes) {
    List<Object> sinks = new java.util.ArrayList<>();
    for (String type : entityTypes) {
      Map<String, Object> sink = new HashMap<>();
      sink.put("type", "NGSI_LD");
      sink.put("configuration", Map.of("element", ELEMENT, "entityType", type));
      sink.put("dataStructure", Map.of("type", "object", "properties", Map.of()));
      sink.put("context", Map.of("@context", List.of(Map.of(type, "https://example.org/" + type))));
      sinks.add(sink);
    }
    payload.put("datasinks", sinks);
    return payload;
  }

  private NgsiLdSagaHandler handlerWithStorePassword(String password) {
    return handlerWith("ngsild.context.store.password", password);
  }

  @Nested
  class Provision {

    @Test
    void checksThatScorpioAnswersAndCreatesNothingInScorpio() {
      SagaCommandResult result =
          execute("PROVISION", release(api("a", "NGSI_LD", false), api("b", "NGSI_LD", true)));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(
          List.of("GET /ngsi-ld/v1/types", "DELETE /context-store/" + DS + "/"),
          platform.requests,
          "switch on: no change; no NGSI_LD sink: an empty folder");
      assertEquals(Map.of(), result.compensationData());
    }

    @Test
    void writesTheContextDocumentOfEachEntityTypeIntoTheDatasetFolder() {
      SagaCommandResult result =
          execute("PROVISION", withSinks(release(api("a", "NGSI_LD", true)), "A", "B"));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(List.of(DS), List.copyOf(platform.contextFolders.keySet()));
      Map<String, String> documents = platform.contextFolders.get(DS);
      assertEquals(List.of(ELEMENT + ":A", ELEMENT + ":B"), List.copyOf(documents.keySet()));
      assertEquals(
          "{\"@context\":[{\"A\":\"https://example.org/A\"}]}", documents.get(ELEMENT + ":A"));
      assertEquals(
          List.of(
              "DELETE /context-store/" + DS + "/ null infinity",
              "PUT /context-store/" + DS + "/" + ELEMENT + ":A application/ld+json null",
              "PUT /context-store/" + DS + "/" + ELEMENT + ":B application/ld+json null"),
          platform.storeRequests,
          "the folder is emptied first; JSON-LD documents");
    }

    @Test
    void removesDocumentsOfAnEarlierReleaseAndDoesNotTouchOtherDatasets() {
      platform.contextFolders.put(DS, new java.util.LinkedHashMap<>(Map.of("old:Gone", "{}")));
      platform.contextFolders.put(OTHER, new java.util.LinkedHashMap<>(Map.of("x:Y", "{}")));

      assertEquals("STEP_COMPLETED", execute("PROVISION", withSinks(dataset(DS), "A")).type());

      assertEquals(List.of(ELEMENT + ":A"), List.copyOf(platform.contextFolders.get(DS).keySet()));
      assertEquals(Map.of("x:Y", "{}"), platform.contextFolders.get(OTHER));
    }

    @Test
    void failsWithoutAContextDocumentAndWritesNothing() {
      Map<String, Object> payload = withSinks(dataset(DS), "A");
      @SuppressWarnings("unchecked")
      Map<String, Object> sink =
          (Map<String, Object>) ((List<Object>) payload.get("datasinks")).get(0);
      sink.remove("context");

      SagaCommandResult result = execute("PROVISION", payload);

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("@context"), result.error());
      assertTrue(platform.storeRequests.isEmpty());
    }

    @Test
    void failsWhenTheContextBackendFailsWithoutBodyOrPassword() {
      platform.failing.add(FakePlatform.CONTEXT_STORE + DS + "/" + ELEMENT);

      SagaCommandResult result = execute("PROVISION", withSinks(dataset(DS), "A"));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("HTTP 500"), result.error());
      assertFalse(result.error().contains("broker internals"), result.error());
      assertFalse(result.error().contains(FakePlatform.STORE_PASSWORD), result.error());
    }

    @Test
    void failsWithWrongCredentialsOfTheContextBackend() {
      handler.close();
      handler = handlerWithStorePassword("wrong");

      SagaCommandResult result = execute("PROVISION", withSinks(dataset(DS), "A"));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("HTTP 401"), result.error());
      assertFalse(result.error().contains("wrong"), result.error());
      assertTrue(platform.contextFolders.isEmpty());
    }

    @Test
    void releaseWithSubscriptionsOffPausesTheActiveSubscriptionsOfTheDataset() {
      platform.subscription(sub(DS, ALICE, "1"), Map.of("isActive", true));
      platform.subscription(sub(DS, "anonymous", "2"), Map.of());
      platform.subscription(sub(DS, ALICE, "self-paused"), Map.of("isActive", false));
      platform.subscription(sub(OTHER, ALICE, "1"), Map.of("isActive", true));

      SagaCommandResult result =
          execute("PROVISION", release(api("a", "NGSI_LD", false), api("m", "OWS", true)));

      assertEquals("STEP_COMPLETED", result.type());
      for (String id : List.of(sub(DS, ALICE, "1"), sub(DS, "anonymous", "2"))) {
        assertEquals(false, platform.subscriptions.get(id).get("isActive"));
        assertTrue(Subscriptions.pausedByPlatform(platform.subscriptions.get(id)));
      }
      assertEquals(
          List.of(sub(DS, ALICE, "1"), sub(DS, "anonymous", "2")),
          List.copyOf(platform.patches.keySet()),
          "no client-paused subscription, no other dataset");
      assertEquals(Map.of(), result.compensationData());
    }

    @Test
    void releaseWithoutTheFlagOrWithoutNamedApisPausesToo() {
      platform.subscription(sub(DS, ALICE, "1"), Map.of("isActive", true));

      assertEquals(
          "STEP_COMPLETED",
          execute("PROVISION", release(api("a", "NGSI_LD", null), api("b", "NGSI_LD", "true")))
              .type());
      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "1")).get("isActive"));

      platform.subscription(sub(DS, ALICE, "1"), Map.of("isActive", true));
      platform.patches.clear();
      assertEquals("STEP_COMPLETED", execute("PROVISION", dataset(DS)).type());
      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "1")).get("isActive"));
    }

    @Test
    void releaseWithSubscriptionsOnChangesNoSubscription() {
      platform.subscription(sub(DS, ALICE, "1"), Map.of("isActive", true));
      platform.subscription(sub(DS, ALICE, "2"), FakePlatform.pausedByPlatform());

      SagaCommandResult result =
          execute("PROVISION", release(api("a", "ngsi_ld", true), api("b", "NGSI_LD", false)));

      assertEquals("STEP_COMPLETED", result.type());
      assertTrue(platform.patches.isEmpty(), "RECONCILE resumes, not the release");
      assertFalse(platform.requests.stream().anyMatch(r -> r.contains("subscriptions")));
    }

    @Test
    void aFailingSubscriptionDoesNotStopTheOthersAndFailsTheStep() {
      platform.subscription(sub(DS, ALICE, "1"), Map.of("isActive", true));
      platform.subscription(sub(DS, ALICE, "2"), Map.of("isActive", true));
      platform.failing.add(
          server
              .url(FakePlatform.SCORPIO + "subscriptions/")
              .newBuilder()
              .addPathSegment(sub(DS, ALICE, "1"))
              .build()
              .encodedPath());

      SagaCommandResult result = execute("PROVISION", release(api("a", "NGSI_LD", false)));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("HTTP 500"), result.error());
      assertFalse(result.error().contains(ALICE), result.error());
      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "2")).get("isActive"));
    }

    @Test
    void failsWhenScorpioFails() {
      platform.failing.add("/ngsi-ld/v1/types");

      assertEquals("STEP_FAILED", execute("PROVISION", dataset(DS)).type());
    }

    @Test
    void compensationDeletesOnlyTheContextFolder() {
      platform.entities.put(entity(DS, "T", "1"), "T");
      platform.contextFolders.put(DS, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));
      platform.contextFolders.put(OTHER, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));

      SagaCommandResult result = handle("COMPENSATE_STEP", "UNPROVISION", dataset(DS));

      assertEquals("COMPENSATION_COMPLETED", result.type());
      assertEquals(List.of("DELETE /context-store/" + DS + "/"), platform.requests);
      assertEquals(1, platform.entities.size(), "never the data in Scorpio");
      assertEquals(List.of(OTHER), List.copyOf(platform.contextFolders.keySet()));
    }

    @Test
    void compensationWithoutFolderSucceeds() {
      assertEquals(
          "COMPENSATION_COMPLETED", handle("COMPENSATE_STEP", "UNPROVISION", dataset(DS)).type());
    }

    @Test
    void compensationRejectsADatasetIdThatIsNoUuid() {
      SagaCommandResult result = handle("COMPENSATE_STEP", "UNPROVISION", dataset(".."));

      assertEquals("COMPENSATION_FAILED", result.type());
      assertTrue(platform.requests.isEmpty());
    }
  }

  @Nested
  class Pause {

    @Test
    void pausesActiveSubscriptionsOfTheDatasetWithTheMarker() {
      platform.subscription(sub(DS, ALICE, "1"), Map.of("isActive", true));
      platform.subscription(sub(DS, "anonymous", "2"), Map.of());

      assertEquals("STEP_COMPLETED", execute("PAUSE", dataset(DS)).type());

      for (String id : List.of(sub(DS, ALICE, "1"), sub(DS, "anonymous", "2"))) {
        Map<String, Object> subscription = platform.subscriptions.get(id);
        assertEquals(false, subscription.get("isActive"));
        assertTrue(Subscriptions.pausedByPlatform(subscription));
        @SuppressWarnings("unchecked")
        Map<String, Object> notification = (Map<String, Object>) subscription.get("notification");
        assertEquals("keyValues", notification.get("format"), "other members stay");
        assertEquals(3, notification.get("timesSent"));
        assertTrue(notification.toString().contains("X-Client"), "other receiverInfo stays");
      }
    }

    @Test
    void sendsTheInternalContextOfTheSubscriptionWithThePatch() {
      platform.subscription(
          sub(DS, ALICE, "typed"),
          Map.of(
              "jsonldContext",
              "https://api.stadt-x.de/weather/ngsi-ld/v1/jsonldContexts/" + CONTEXT_ID));
      platform.subscription(
          sub(DS, ALICE, "core"),
          Map.of(
              "jsonldContext", "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld"));
      platform.subscription(
          sub(DS, ALICE, "forged"),
          Map.of(
              "jsonldContext", "https://evil.example/x>, <https://evil.example/jsonldContexts/x"));

      assertEquals("STEP_COMPLETED", execute("PAUSE", dataset(DS)).type());

      assertEquals(
          "<"
              + CONTEXT_INTERNAL_BASE
              + "/"
              + DS
              + "/"
              + CONTEXT_ID
              + ">; rel=\"http://www.w3.org/ns/json-ld#context\"; type=\"application/ld+json\"",
          platform.patchLinks.get(sub(DS, ALICE, "typed")),
          "Scorpio replaces the stored context on PATCH (Q23)");
      assertNull(platform.patchLinks.get(sub(DS, ALICE, "core")), "core context: no Link");
      assertNull(platform.patchLinks.get(sub(DS, ALICE, "forged")), "no valid context ID: no Link");
      assertEquals(3, platform.patchLinks.size());
    }

    @Test
    void deletesTheContextFolderOfTheDatasetOnly() {
      platform.contextFolders.put(DS, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));
      platform.contextFolders.put(OTHER, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));

      assertEquals("STEP_COMPLETED", execute("PAUSE", dataset(DS)).type());

      assertEquals(List.of(OTHER), List.copyOf(platform.contextFolders.keySet()));
    }

    @Test
    void pausesTheSubscriptionsAlsoWhenTheFolderDeleteFailsAndReportsIt() {
      platform.subscription(sub(DS, ALICE, "1"), Map.of("isActive", true));
      platform.failing.add(FakePlatform.CONTEXT_STORE);

      SagaCommandResult result = execute("PAUSE", dataset(DS));

      assertEquals("STEP_FAILED", result.type());
      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "1")).get("isActive"));
    }

    @Test
    void deletesTheFolderAlsoWhenScorpioFails() {
      platform.contextFolders.put(DS, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));
      platform.failing.add("/ngsi-ld/v1/subscriptions");

      assertEquals("STEP_FAILED", execute("PAUSE", dataset(DS)).type());
      assertTrue(platform.contextFolders.isEmpty());
    }

    /**
     * K-1 (D11 point 4): an earlier unrelease step failed, so the Dataset stays released. The step
     * pauses the subscriptions (RECONCILE resumes them) and keeps the {@code @context} folder.
     */
    @Test
    void pauseSubscriptions_afterAFailedUnreleaseStep_keepsTheContextFolder() {
      platform.subscription(sub(DS, ALICE, "1"), Map.of("isActive", true));
      platform.contextFolders.put(DS, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));

      assertEquals("STEP_COMPLETED", execute("PAUSE_SUBSCRIPTIONS", dataset(DS)).type());

      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "1")).get("isActive"));
      assertEquals(List.of(DS), List.copyOf(platform.contextFolders.keySet()));
      assertTrue(platform.storeRequests.isEmpty(), "no call to the context backend");
    }

    @Test
    void pauseSubscriptions_whenScorpioFails_failsAndKeepsTheContextFolder() {
      platform.contextFolders.put(DS, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));
      platform.failing.add("/ngsi-ld/v1/subscriptions");

      assertEquals("STEP_FAILED", execute("PAUSE_SUBSCRIPTIONS", dataset(DS)).type());
      assertEquals(List.of(DS), List.copyOf(platform.contextFolders.keySet()));
    }

    @Test
    void leavesSubscriptionsOfOtherDatasetsAndClientPausedOnesAlone() {
      platform.subscription(sub(OTHER, ALICE, "1"), Map.of("isActive", true));
      platform.subscription(sub(DS, ALICE, "self-paused"), Map.of("isActive", false));
      platform.subscription("urn:ngsi-ld:Subscription:foreign", Map.of());

      assertEquals("STEP_COMPLETED", execute("PAUSE", dataset(DS)).type());

      assertTrue(platform.patches.isEmpty(), "no other dataset, no client-paused subscription");
    }
  }

  @Nested
  class Unprovision {

    @BeforeEach
    void data() {
      platform.subscription(sub(DS, ALICE, "1"), Map.of());
      platform.subscription(sub(OTHER, ALICE, "1"), Map.of());
      for (int i = 0; i < 2500; i++) {
        platform.entities.put(entity(DS, "WeatherObserved", "w" + i), "WeatherObserved");
      }
      platform.entities.put(entity(DS, "Device", "d1"), "Device");
      platform.entities.put(entity(OTHER, "WeatherObserved", "w1"), "WeatherObserved");
      platform.temporal.put(entity(DS, "WeatherObserved", "w1"), "WeatherObserved");
      platform.temporal.put(entity(OTHER, "WeatherObserved", "w1"), "WeatherObserved");
      // History of an entity that no longer exists as a current entity (F-10).
      platform.temporal.put(entity(DS, "WeatherObserved", "gone"), "WeatherObserved");
    }

    private Map<String, Object> payload() {
      Map<String, Object> payload = dataset(DS);
      payload.put(
          "datasinks",
          List.of(
              Map.of("type", "NGSI_LD", "configuration", Map.of("entityType", "WeatherObserved"))));
      return payload;
    }

    @Test
    void deletesSubscriptionsEntitiesAndHistoryOfTheDatasetOnly() {
      SagaCommandResult result = execute("UNPROVISION", payload());

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(List.of(sub(OTHER, ALICE, "1")), List.copyOf(platform.subscriptions.keySet()));
      assertEquals(
          List.of(entity(OTHER, "WeatherObserved", "w1")), List.copyOf(platform.entities.keySet()));
      assertEquals(
          List.of(entity(OTHER, "WeatherObserved", "w1")),
          List.copyOf(platform.temporal.keySet()),
          "also the history of an entity that no longer exists");
      assertTrue(
          platform.requests.contains("POST /ngsi-ld/v1/entityOperations/query"),
          "the entities are found by the ID prefix, without type");
    }

    @Test
    void deletesTheContextFolderOfTheDatasetOnly() {
      platform.contextFolders.put(DS, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));
      platform.contextFolders.put(OTHER, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());

      assertEquals(List.of(OTHER), List.copyOf(platform.contextFolders.keySet()));
    }

    @Test
    void deletesTheDataAlsoWhenTheFolderDeleteFails() {
      platform.failing.add(FakePlatform.CONTEXT_STORE);

      assertEquals("STEP_FAILED", execute("UNPROVISION", payload()).type());
      assertEquals(1, platform.entities.size());
    }

    @Test
    void isIdempotent() {
      execute("UNPROVISION", payload());

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());
    }

    @Test
    void findsTheTypesPerTypeWhenAQueryWithoutTypeIsRejected() {
      platform.rejectUntypedQuery = true;

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", dataset(DS)).type());
      assertEquals(
          List.of(entity(OTHER, "WeatherObserved", "w1")), List.copyOf(platform.entities.keySet()));
      assertTrue(platform.requests.contains("GET /ngsi-ld/v1/types"));
    }

    @Test
    void toleratesAnInstallationWithoutHistory() {
      platform.historyOffStatus = 400;

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());
      assertEquals(
          List.of(entity(OTHER, "WeatherObserved", "w1")), List.copyOf(platform.entities.keySet()));
    }

    @Test
    void toleratesA404FromTheTemporalApi() {
      platform.historyOffStatus = 404;

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());
      assertEquals(1, platform.entities.size());
    }

    @Test
    void deletesTheHistoryWhenTheHistoryIsOn() {
      historyOn();

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());
      assertEquals(
          List.of(entity(OTHER, "WeatherObserved", "w1")), List.copyOf(platform.temporal.keySet()));
    }

    @Test
    void failsWhenTheHistoryIsOnAndTheTemporalApiAnswers400() {
      historyOn();
      platform.historyOffStatus = 400;

      SagaCommandResult result = execute("UNPROVISION", payload());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("HTTP 400"), result.error());
    }

    @Test
    void failsWhenTheHistoryIsOnAndTheTemporalQueryAnswers400() {
      historyOn();
      platform.entities.clear();
      platform.historyOffStatus = 400;

      SagaCommandResult result = execute("UNPROVISION", payload());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(
          result.error().contains("Query Scorpio temporal entities by idPattern failed: HTTP 400"),
          result.error());
    }

    /** H-11: with the history on, a 404 of the temporal query is an error, not "history off". */
    @Test
    void failsWhenTheHistoryIsOnAndTheTemporalQueryAnswers404() {
      historyOn();
      platform.entities.clear();
      platform.historyOffStatus = 404;

      SagaCommandResult result = execute("UNPROVISION", payload());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(
          result.error().contains("Query Scorpio temporal entities by idPattern failed: HTTP 404"),
          result.error());
    }

    @Test
    void failsWhenABatchDeleteAnswers207WithAnErrorOtherThanNotFound() {
      platform.batchDeleteErrors.put(
          entity(DS, "Device", "d1"), "https://uri.etsi.org/ngsi-ld/errors/InternalError");

      SagaCommandResult result = execute("UNPROVISION", payload());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("failed for 1 entity(ies): HTTP 207"), result.error());
      assertFalse(result.error().contains("broker internals"), result.error());
      assertFalse(result.error().contains("InternalError"), result.error());
      assertFalse(result.error().contains(ALICE), result.error());
      assertTrue(platform.entities.containsKey(entity(DS, "Device", "d1")));
    }

    @Test
    void acceptsABatchDeleteThatAnswers207WithNotFoundOnly() {
      platform.batchDeleteErrors.put(
          entity(DS, "Device", "d1"), "https://uri.etsi.org/ngsi-ld/errors/ResourceNotFound");

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());
      assertEquals(
          List.of(entity(OTHER, "WeatherObserved", "w1")), List.copyOf(platform.entities.keySet()));
    }

    @Test
    void neverDeletesEntitiesOutsideTheDatasetWhenTheBrokerIgnoresTheIdPattern() {
      platform.ignoreIdPattern = true;

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());

      assertEquals(
          List.of(entity(OTHER, "WeatherObserved", "w1")), List.copyOf(platform.entities.keySet()));
      assertEquals(
          List.of(entity(OTHER, "WeatherObserved", "w1")), List.copyOf(platform.temporal.keySet()));
      assertFalse(
          platform.requests.contains(
              "DELETE /ngsi-ld/v1/temporal/entities/" + entity(OTHER, "WeatherObserved", "w1")));
    }

    @Test
    void theSagaErrorHasNeitherTheBrokerBodyNorTheOwner() {
      platform.failing.add("/ngsi-ld/v1/subscriptions/");

      SagaCommandResult result = execute("UNPROVISION", payload());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("HTTP 500"), result.error());
      assertFalse(result.error().contains("broker internals"), result.error());
      assertFalse(result.error().contains(ALICE), result.error());
      assertTrue(result.error().contains("11111111***"), result.error());
    }

    @Test
    void runsEveryPartAndReportsTheFailure() {
      platform.failing.add("/ngsi-ld/v1/subscriptions");

      SagaCommandResult result = execute("UNPROVISION", payload());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("UNPROVISION"));
      assertEquals(1, platform.entities.size(), "entities are deleted although subscriptions fail");
    }
  }

  @Nested
  class Prune {

    @BeforeEach
    void data() {
      platform.subscription(sub(DS, ALICE, "1"), Map.of());
      for (int i = 0; i < 1500; i++) {
        platform.entities.put(entity(DS, "WeatherObserved", "w" + i), "WeatherObserved");
      }
      platform.entities.put(entity(DS, "Device", "d1"), "Device");
      platform.entities.put(entity(OTHER, "Device", "d1"), "Device");
      platform.temporal.put(entity(DS, "Device", "d1"), "Device");
      platform.temporal.put(entity(DS, "WeatherObserved", "w1"), "WeatherObserved");
      // History of entities that no longer exist as current entities (F-10).
      platform.temporal.put(entity(DS, "Device", "gone"), "Device");
      platform.temporal.put(entity(DS, "WeatherObserved", "gone"), "WeatherObserved");
    }

    private Map<String, Object> payload(String... entityTypes) {
      Map<String, Object> payload = dataset(DS);
      payload.put(
          "datasinks",
          java.util.Arrays.stream(entityTypes)
              .map(
                  type ->
                      (Object)
                          Map.of("type", "NGSI_LD", "configuration", Map.of("entityType", type)))
              .toList());
      return payload;
    }

    @Test
    void deletesOnlyTheEntitiesOfTheRemovedType() {
      SagaCommandResult result = execute("PRUNE", payload("WeatherObserved"));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(1501, platform.entities.size());
      assertFalse(platform.entities.containsKey(entity(DS, "Device", "d1")));
      assertTrue(platform.entities.containsKey(entity(OTHER, "Device", "d1")), "other dataset");
      assertEquals(
          List.of(entity(DS, "WeatherObserved", "w1"), entity(DS, "WeatherObserved", "gone")),
          List.copyOf(platform.temporal.keySet()),
          "the history of removed types goes, also of entities that no longer exist");
      assertEquals(1, platform.subscriptions.size(), "subscriptions stay");
      assertFalse(platform.requests.stream().anyMatch(r -> r.contains("subscriptions")));
    }

    @Test
    void neverDeletesEntitiesOutsideTheDatasetWhenTheBrokerIgnoresTheIdPattern() {
      platform.ignoreIdPattern = true;

      assertEquals("STEP_COMPLETED", execute("PRUNE", payload("WeatherObserved")).type());

      assertTrue(platform.entities.containsKey(entity(OTHER, "Device", "d1")), "other dataset");
      assertFalse(platform.entities.containsKey(entity(DS, "Device", "d1")));
    }

    @Test
    void toleratesAnInstallationWithoutHistory() {
      platform.historyOffStatus = 404;

      assertEquals("STEP_COMPLETED", execute("PRUNE", payload("WeatherObserved")).type());
      assertFalse(platform.entities.containsKey(entity(DS, "Device", "d1")));
    }

    @Test
    void deletesOnlyTheRemovedTypeAlsoPerType() {
      platform.rejectUntypedQuery = true;

      assertEquals("STEP_COMPLETED", execute("PRUNE", payload("WeatherObserved")).type());
      assertEquals(1501, platform.entities.size());
      assertFalse(platform.entities.containsKey(entity(DS, "Device", "d1")));
    }

    @Test
    void deletesNothingWithoutNgsiLdSink() {
      Map<String, Object> payload = dataset(DS);
      payload.put("datasinks", List.of(Map.of("type", "POSTGIS")));

      assertEquals("STEP_COMPLETED", execute("PRUNE", payload).type());

      assertEquals(1502, platform.entities.size());
      assertEquals(4, platform.temporal.size());
      assertTrue(platform.requests.isEmpty());
    }

    @Test
    void keepsEverythingWhenAllTypesRemain() {
      assertEquals("STEP_COMPLETED", execute("PRUNE", payload("WeatherObserved", "Device")).type());
      assertEquals(1502, platform.entities.size());
      assertEquals(4, platform.temporal.size());
      assertFalse(platform.requests.stream().anyMatch(r -> r.startsWith("DELETE")));
      assertFalse(platform.requests.stream().anyMatch(r -> r.contains("delete")));
    }

    @Test
    void failsWhenScorpioFails() {
      platform.failing.add("/ngsi-ld/v1/");

      assertEquals("STEP_FAILED", execute("PRUNE", payload("WeatherObserved")).type());
      assertEquals(1502, platform.entities.size());
    }
  }

  @Nested
  class Reconcile {

    private Map<String, Object> assignment(String scopeType, String scopeId, String permission) {
      Map<String, Object> assignment = new HashMap<>();
      assignment.put("scopeType", scopeType);
      assignment.put("scopeId", scopeId);
      assignment.put("permissions", List.of(permission));
      return assignment;
    }

    private void user(String id, Map<String, Object> assignment) {
      platform.userContexts.put(
          id,
          Map.of(
              "userId",
              id,
              "externalId",
              id,
              "groups",
              List.of(Map.of("assignments", List.of(assignment)))));
    }

    private void dataset(String id, boolean openData, String status) {
      dataset(id, openData, status, true);
    }

    /** {@code subscriptionsEnabled} null leaves the field out, like an older authz-repository. */
    private void dataset(String id, boolean openData, String status, Boolean subscriptions) {
      Map<String, Object> state = new HashMap<>();
      state.put("poolId", POOL);
      state.put("openDataAccess", openData);
      state.put("status", status);
      if (subscriptions != null) {
        state.put("subscriptionsEnabled", subscriptions);
      }
      platform.datasetStates.put(id, state);
    }

    @Test
    void pausesAndNeverResumesWhileSubscriptionsAreOff() {
      dataset(DS, true, "AVAILABLE", false);
      user(ALICE, assignment("DATAPOOL", POOL, "DATASET_PAYLOAD_READ"));
      platform.subscription(sub(DS, ALICE, "active"), Map.of("isActive", true));
      platform.subscription(sub(DS, ALICE, "paused"), FakePlatform.pausedByPlatform());
      platform.subscription(sub(DS, ALICE, "self"), Map.of("isActive", false));
      platform.subscription(
          sub(DS, "anonymous", "valid"), Map.of("expiresAt", "2026-10-15T12:30:00Z"));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(
          List.of(sub(DS, ALICE, "active"), sub(DS, "anonymous", "valid")),
          List.copyOf(platform.patches.keySet()));
      assertTrue(
          Subscriptions.pausedByPlatform(platform.subscriptions.get(sub(DS, ALICE, "active"))));
      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "paused")).get("isActive"));
      assertEquals(2, result.resultData().get("paused"));
      assertEquals(0, result.resultData().get("resumed"));
      assertFalse(
          platform.requests.stream().anyMatch(r -> r.contains("/user-context/")),
          "the rights cannot change the decision");
    }

    @Test
    void treatsADatasetStateWithoutTheFlagAsOff() {
      dataset(DS, false, "AVAILABLE", null);
      user(ALICE, assignment("DATAPOOL", POOL, "DATASET_PAYLOAD_READ"));
      platform.subscription(sub(DS, ALICE, "active"), Map.of("isActive", true));
      platform.subscription(sub(DS, ALICE, "paused"), FakePlatform.pausedByPlatform());

      execute("RECONCILE", Map.of());

      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "active")).get("isActive"));
      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "paused")).get("isActive"));
    }

    @Test
    void deletesEndedAnonymousSubscriptionsAlsoWhileSubscriptionsAreOff() {
      dataset(DS, false, "AVAILABLE", false);
      dataset(OTHER, true, "AVAILABLE", false);
      platform.subscription(sub(DS, "anonymous", "closed"), Map.of());
      platform.subscription(
          sub(OTHER, "anonymous", "expired"), Map.of("expiresAt", "2026-10-15T11:59:59Z"));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertTrue(platform.subscriptions.isEmpty());
      assertEquals(2, result.resultData().get("deleted"));
    }

    @Test
    void resumesAPlatformPausedAnonymousSubscriptionWhenSubscriptionsAreOn() {
      dataset(DS, true, "AVAILABLE", true);
      Map<String, Object> paused = new HashMap<>(FakePlatform.pausedByPlatform());
      paused.put("expiresAt", "2026-10-15T12:30:00Z");
      platform.subscription(sub(DS, "anonymous", "1"), paused);

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals(true, platform.subscriptions.get(sub(DS, "anonymous", "1")).get("isActive"));
      assertEquals(1, result.resultData().get("resumed"));
    }

    @Test
    void resumesAPlatformPausedSubscriptionOfAReleasedDatasetWithRights() {
      dataset(DS, false, "AVAILABLE");
      user(ALICE, assignment("DATAPOOL", POOL, "DATASET_PAYLOAD_READ"));
      platform.subscription(sub(DS, ALICE, "1"), FakePlatform.pausedByPlatform());
      platform.subscription(sub(DS, ALICE, "self"), Map.of("isActive", false));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      Map<String, Object> resumed = platform.subscriptions.get(sub(DS, ALICE, "1"));
      assertEquals(true, resumed.get("isActive"));
      assertFalse(Subscriptions.pausedByPlatform(resumed));
      assertTrue(resumed.get("notification").toString().contains("X-Client"), "other entry stays");
      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "self")).get("isActive"));
      assertEquals(1, result.resultData().get("resumed"));
    }

    @Test
    void resumeSendsTheInternalContextOfTheSubscription() {
      dataset(DS, false, "AVAILABLE");
      user(ALICE, assignment("DATAPOOL", POOL, "DATASET_PAYLOAD_READ"));
      Map<String, Object> paused = new HashMap<>(FakePlatform.pausedByPlatform());
      paused.put(
          "jsonldContext",
          "https://api.stadt-x.de/weather/ngsi-ld/v1/jsonldContexts/" + CONTEXT_ID);
      platform.subscription(sub(DS, ALICE, "1"), paused);

      execute("RECONCILE", Map.of());

      assertTrue(
          platform
              .patchLinks
              .get(sub(DS, ALICE, "1"))
              .startsWith("<" + CONTEXT_INTERNAL_BASE + "/" + DS + "/" + CONTEXT_ID + ">;"));
    }

    @Test
    void neverResumesAnExpiredSubscription() {
      dataset(DS, false, "AVAILABLE");
      user(ALICE, assignment("DATAPOOL", POOL, "DATASET_PAYLOAD_READ"));
      Map<String, Object> expired = new HashMap<>(FakePlatform.pausedByPlatform());
      expired.put("expiresAt", "2026-10-15T11:59:59Z");
      Map<String, Object> valid = new HashMap<>(FakePlatform.pausedByPlatform());
      valid.put("expiresAt", "2026-10-15T12:30:00Z");
      platform.subscription(sub(DS, ALICE, "expired"), expired);
      platform.subscription(sub(DS, ALICE, "valid"), valid);

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "expired")).get("isActive"));
      assertEquals(true, platform.subscriptions.get(sub(DS, ALICE, "valid")).get("isActive"));
      assertEquals(1, result.resultData().get("resumed"));
    }

    @Test
    void pausesWhenTheOwnerLostTheReadPermission() {
      dataset(DS, false, "AVAILABLE");
      user(ALICE, assignment("DATASET", OTHER, "DATASET_PAYLOAD_READ"));
      platform.subscription(sub(DS, ALICE, "1"), Map.of("isActive", true));

      execute("RECONCILE", Map.of());

      assertEquals(false, platform.patches.get(sub(DS, ALICE, "1")).get("isActive"));
      assertTrue(Subscriptions.pausedByPlatform(platform.subscriptions.get(sub(DS, ALICE, "1"))));
    }

    @Test
    void pausesWhenTheOwnerNoLongerExists() {
      dataset(DS, false, "AVAILABLE");
      platform.subscription(sub(DS, ALICE, "1"), Map.of());

      execute("RECONCILE", Map.of());

      assertEquals(false, platform.subscriptions.get(sub(DS, ALICE, "1")).get("isActive"));
    }

    @Test
    void pausesSubscriptionsOfAnUnreleasedOrDeletedDataset() {
      dataset(DS, true, "READY");
      platform.subscription(sub(DS, "anonymous", "1"), Map.of());
      platform.subscription(sub(OTHER, ALICE, "1"), Map.of());

      execute("RECONCILE", Map.of());

      assertEquals(false, platform.subscriptions.get(sub(DS, "anonymous", "1")).get("isActive"));
      assertEquals(false, platform.subscriptions.get(sub(OTHER, ALICE, "1")).get("isActive"));
    }

    @Test
    void deletesAnonymousSubscriptionsWhenOpenDataEndsOrTheyExpire() {
      dataset(DS, false, "AVAILABLE");
      dataset(OTHER, true, "AVAILABLE");
      platform.subscription(sub(DS, "anonymous", "closed"), Map.of());
      platform.subscription(
          sub(OTHER, "anonymous", "expired"), Map.of("expiresAt", "2026-10-15T11:59:59Z"));
      platform.subscription(
          sub(OTHER, "anonymous", "valid"), Map.of("expiresAt", "2026-10-15T12:30:00Z"));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals(
          List.of(sub(OTHER, "anonymous", "valid")), List.copyOf(platform.subscriptions.keySet()));
      assertEquals(2, result.resultData().get("deleted"));
    }

    @Test
    void neverResumesWhenTheDatasetStateHasNoStatus() {
      dataset(DS, false, null);
      user(ALICE, assignment("TENANT", null, "DATASET_PAYLOAD_READ"));
      platform.subscription(sub(DS, ALICE, "1"), FakePlatform.pausedByPlatform());

      execute("RECONCILE", Map.of());

      assertTrue(platform.patches.isEmpty());
    }

    @Test
    void changesNothingWhenTheAuthzRepositoryFailsAndReportsIt() {
      dataset(DS, false, "AVAILABLE");
      platform.failing.add(FakePlatform.USER_CONTEXT);
      platform.subscription(sub(DS, ALICE, "1"), Map.of("isActive", true));
      platform.subscription(sub(DS, ALICE, "2"), FakePlatform.pausedByPlatform());

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(platform.patches.isEmpty());
    }

    private void folder(String datasetId) {
      platform.contextFolders.put(datasetId, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));
    }

    /** D14: the folder of a dataset that is not released or unknown goes; released stays. */
    @Test
    void deletesTheContextFoldersOfDatasetsThatAreNotReleased() {
      String unknown = "6f1c2a3e-0000-4000-8000-000000000003";
      String noStatus = "6f1c2a3e-0000-4000-8000-000000000004";
      dataset(DS, false, "AVAILABLE");
      dataset(OTHER, false, "READY");
      dataset(noStatus, false, null);
      folder(DS);
      folder(OTHER);
      folder(unknown);
      folder(noStatus);
      folder("lost+found");
      platform.contextRootFiles.add("6f1c2a3e-0000-4000-8000-000000000005");

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(
          List.of(DS, noStatus, "lost+found"),
          List.copyOf(platform.contextFolders.keySet()),
          "released and without status kept; no UUID not touched");
      assertEquals(4, result.resultData().get("contextFoldersChecked"));
      assertEquals(2, result.resultData().get("contextFoldersDeleted"));
      assertFalse(
          platform.requests.contains("GET /authz/dataset-pool/lost+found"),
          "a folder that is no UUID is not looked up");
      assertFalse(
          platform.storeRequests.stream()
              .anyMatch(
                  r -> r.startsWith("DELETE /context-store/6f1c2a3e-0000-4000-8000-000000000005")),
          "a file is no dataset folder");
    }

    /** Four minutes before {@link #NOW}: younger than the default grace period of five minutes. */
    private static final String YOUNG = "Thu, 15 Oct 2026 11:56:00 GMT";

    /** Six minutes before {@link #NOW}: older than the default grace period. */
    private static final String OLDER = "Thu, 15 Oct 2026 11:54:00 GMT";

    /**
     * D17 (K-2): the authz-repository can be behind the release saga, so a young folder of a
     * Dataset that is not released or unknown stays; after the grace period it goes.
     */
    @Test
    void reconcile_folderYoungerThanTheGracePeriod_isKeptEvenWhenNotReleasedOrUnknown() {
      String unknown = "6f1c2a3e-0000-4000-8000-000000000003";
      dataset(OTHER, false, "READY");
      folder(OTHER);
      folder(unknown);
      platform.contextMtimes.put(OTHER, YOUNG);
      platform.contextMtimes.put(unknown, YOUNG);

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(List.of(OTHER, unknown), List.copyOf(platform.contextFolders.keySet()));
      assertEquals(0, result.resultData().get("contextFoldersDeleted"));
    }

    @Test
    void reconcile_folderOlderThanTheGracePeriod_isDeletedWhenNotReleased() {
      dataset(OTHER, false, "READY");
      folder(OTHER);
      platform.contextMtimes.put(OTHER, OLDER);

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertTrue(platform.contextFolders.isEmpty());
      assertEquals(1, result.resultData().get("contextFoldersDeleted"));
    }

    /** D17: without a modification time the age is unknown, so the folder stays. */
    @Test
    void reconcile_folderWithoutOrWithAnUnparsableModificationTime_isKept() {
      String unknown = "6f1c2a3e-0000-4000-8000-000000000003";
      dataset(OTHER, false, "READY");
      folder(OTHER);
      folder(unknown);
      platform.contextMtimes.put(OTHER, null);
      platform.contextMtimes.put(unknown, "not a date");

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(List.of(OTHER, unknown), List.copyOf(platform.contextFolders.keySet()));
    }

    @Test
    void reconcile_withAShorterGracePeriod_deletesTheYoungFolder() {
      handler.close();
      handler = handlerWithGrace("PT1M");
      dataset(OTHER, false, "READY");
      folder(OTHER);
      platform.contextMtimes.put(OTHER, YOUNG);

      assertEquals("STEP_COMPLETED", execute("RECONCILE", Map.of()).type());
      assertTrue(platform.contextFolders.isEmpty());
    }

    @Test
    void aFailingFolderDoesNotStopTheOthersAndFailsTheStep() {
      String failingDataset = "6f1c2a3e-0000-4000-8000-000000000003";
      dataset(OTHER, false, "READY");
      folder(failingDataset);
      folder(OTHER);
      platform.failing.add(FakePlatform.DATASET_STATE + failingDataset);

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_FAILED", result.type());
      assertEquals(List.of(failingDataset), List.copyOf(platform.contextFolders.keySet()));
    }

    @Test
    void reconcilesTheFoldersAlsoWhenScorpioFails() {
      dataset(OTHER, false, "READY");
      folder(OTHER);
      platform.failing.add("/ngsi-ld/v1/subscriptions");

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(platform.contextFolders.isEmpty());
    }

    @Test
    void reconcilesTheSubscriptionsAlsoWhenTheContextBackendFails() {
      dataset(DS, true, "READY");
      platform.subscription(sub(DS, "anonymous", "1"), Map.of());
      platform.failing.add(FakePlatform.CONTEXT_STORE);

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_FAILED", result.type());
      assertEquals(false, platform.subscriptions.get(sub(DS, "anonymous", "1")).get("isActive"));
    }

    @Test
    void ignoresSubscriptionsWithoutDatasetInTheId() {
      platform.subscription("urn:ngsi-ld:Subscription:legacy", Map.of());

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(0, result.resultData().get("checked"));
      assertNull(platform.patches.get("urn:ngsi-ld:Subscription:legacy"));
      assertFalse(platform.requests.stream().anyMatch(r -> r.contains("/authz/")));
    }
  }
}
