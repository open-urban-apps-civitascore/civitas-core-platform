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

  private static final String CONTEXT_INTERNAL_BASE =
      "http://civitas-portal-backend:8089/v1/contexts";
  private static final String CONTEXT_ID =
      "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0"
          + ":WeatherObserved";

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
                CONTEXT_INTERNAL_BASE + "/")));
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

  @Nested
  class Provision {

    @Test
    void checksThatScorpioAnswersAndCreatesNothing() {
      SagaCommandResult result =
          execute("PROVISION", release(api("a", "NGSI_LD", false), api("b", "NGSI_LD", true)));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(List.of("GET /ngsi-ld/v1/types"), platform.requests, "switch on: no change");
      assertEquals(Map.of(), result.compensationData());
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
    void compensationDeletesNothing() {
      platform.entities.put(entity(DS, "T", "1"), "T");

      SagaCommandResult result = handle("COMPENSATE_STEP", "UNPROVISION", dataset(DS));

      assertEquals("COMPENSATION_COMPLETED", result.type());
      assertTrue(platform.requests.isEmpty());
      assertEquals(1, platform.entities.size());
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
              + CONTEXT_ID
              + ">; rel=\"http://www.w3.org/ns/json-ld#context\"; type=\"application/ld+json\"",
          platform.patchLinks.get(sub(DS, ALICE, "typed")),
          "Scorpio replaces the stored context on PATCH (Q23)");
      assertNull(platform.patchLinks.get(sub(DS, ALICE, "core")), "core context: no Link");
      assertNull(platform.patchLinks.get(sub(DS, ALICE, "forged")), "no valid context ID: no Link");
      assertEquals(3, platform.patchLinks.size());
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
              .startsWith("<" + CONTEXT_INTERNAL_BASE + "/" + CONTEXT_ID + ">;"));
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
