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
import java.util.Set;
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

  static String sub(String owner, String local) {
    return "urn:ngsi-ld:Subscription:" + owner + ":" + local;
  }

  static String entity(String type, String local) {
    return "urn:ngsi-ld:" + type + ":" + local;
  }

  static final String ELEMENT =
      "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0";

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
    SagaCommandResult result = execute("REMOVE_CONTEXTS", dataset("x.*|urn"));

    assertEquals("STEP_FAILED", result.type());
    assertTrue(platform.requests.isEmpty());
  }

  /**
   * A release payload whose named APIs have the given standards and subscription switches, with one
   * NGSI_LD sink of the entity type T.
   */
  @SafeVarargs
  private static Map<String, Object> release(Map<String, Object>... namedApis) {
    Map<String, Object> payload = withSinks(dataset(DS), "T");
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

  /** An NGSI_LD named API with subscriptions on and the given allowlist. */
  private static Map<String, Object> ngsiLdApi(String slug, List<String> allowlist) {
    Map<String, Object> api = api(slug, "NGSI_LD", true);
    api.put("notificationAllowlist", allowlist);
    return api;
  }

  /**
   * The members of a subscription to the target, made through the API {@code slug} of DS with the
   * context of the entity type T.
   */
  static Map<String, Object> to(String target, String slug) {
    return to(target, slug, ELEMENT + ":T");
  }

  /** The members of a subscription to the target, made through the API {@code slug} of DS. */
  static Map<String, Object> to(String target, String slug, String contextId) {
    Map<String, Object> members = new HashMap<>();
    members.put("notification", Map.of("endpoint", Map.of("uri", target)));
    if (slug != null) {
      members.put("jsonldContext", contextUrl(DS, slug, contextId));
    }
    return members;
  }

  static String contextUrl(String datasetId, String slug, String contextId) {
    return "https://api.example.org/v1/datasets/"
        + datasetId
        + "/"
        + slug
        + "/ngsi-ld/v1/jsonldContexts/"
        + contextId;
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
      Map<String, Object> payload = release(ngsiLdApi("b", List.of("https://*.stadt-x.de/")));
      payload.remove("datasinks");

      SagaCommandResult result = execute("PROVISION", payload);

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(
          List.of(
              "GET /ngsi-ld/v1/types",
              "DELETE /context-store/" + DS + "/",
              "GET /ngsi-ld/v1/subscriptions"),
          platform.requests,
          "switch on: the subscriptions are only read; no NGSI_LD sink: an empty folder");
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
    void releaseWithSubscriptionsOffDeletesTheSubscriptionsOfTheDataset() {
      platform.subscription(DS, sub(ALICE, "1"), Map.of("isActive", true));
      platform.subscription(DS, sub("anonymous", "2"), Map.of());
      platform.subscription(DS, sub(ALICE, "self-paused"), Map.of("isActive", false));
      platform.subscription(OTHER, sub(ALICE, "1"), Map.of("isActive", true));

      SagaCommandResult result =
          execute("PROVISION", release(api("a", "NGSI_LD", false), api("m", "OWS", true)));

      assertEquals("STEP_COMPLETED", result.type());
      assertTrue(platform.tenant(DS).subscriptions.isEmpty());
      assertEquals(
          List.of(sub(ALICE, "1")),
          List.copyOf(platform.tenant(OTHER).subscriptions.keySet()),
          "no other dataset");
      assertEquals(Map.of(), result.compensationData());
    }

    @Test
    void releaseWithoutTheFlagOrWithoutNamedApisDeletesToo() {
      platform.subscription(DS, sub(ALICE, "1"), Map.of("isActive", true));

      assertEquals(
          "STEP_COMPLETED",
          execute("PROVISION", release(api("a", "NGSI_LD", null), api("b", "NGSI_LD", "true")))
              .type());
      assertTrue(platform.tenant(DS).subscriptions.isEmpty());

      platform.subscription(DS, sub(ALICE, "1"), Map.of("isActive", true));
      assertEquals("STEP_COMPLETED", execute("PROVISION", dataset(DS)).type());
      assertTrue(platform.tenant(DS).subscriptions.isEmpty());
    }

    @Test
    void releaseWithSubscriptionsOnKeepsTheAllowedSubscriptions() {
      platform.subscription(DS, sub(ALICE, "1"), Map.of("isActive", true));
      platform.subscription(DS, sub(ALICE, "2"), to("https://hook.stadt-x.de/n", "ngsi-ld"));

      SagaCommandResult result =
          execute(
              "PROVISION",
              release(
                  api("m", "OWS", false), ngsiLdApi("ngsi-ld", List.of("https://*.stadt-x.de/"))));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(2, platform.tenant(DS).subscriptions.size(), "only the NGSI-LD API decides");
      assertFalse(platform.requests.stream().anyMatch(r -> r.startsWith("DELETE /ngsi-ld/")));
    }

    /** A host removed from the allowlist: its subscriptions go at the next release. */
    @Test
    void releaseDeletesTheSubscriptionsWhoseTargetTheAllowlistNoLongerAllows() {
      platform.subscription(DS, sub(ALICE, "removed-host"), to("https://hook.stadt-x.de/n", null));
      platform.subscription(
          DS, sub("anonymous", "kept"), to("https://partner.example.org/n", null));
      platform.subscription(DS, "urn:ngsi-ld:Subscription:legacy", Map.of());
      platform.subscription(OTHER, sub(ALICE, "removed-host"), Map.of());

      SagaCommandResult result =
          execute(
              "PROVISION", release(ngsiLdApi("ngsi-ld", List.of("https://partner.example.org/"))));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(
          Set.of(sub("anonymous", "kept"), "urn:ngsi-ld:Subscription:legacy"),
          platform.tenant(DS).subscriptions.keySet(),
          "a subscription of another ID form was not made through the platform");
      assertEquals(1, platform.tenant(OTHER).subscriptions.size(), "no other dataset");
    }

    @Test
    void releaseWithAnEmptyAllowlistDeletesEverySubscriptionOfThePlatform() {
      platform.subscription(DS, sub(ALICE, "1"), Map.of());
      platform.subscription(DS, sub("anonymous", "2"), Map.of());

      assertEquals(
          "STEP_COMPLETED", execute("PROVISION", release(ngsiLdApi("ngsi-ld", List.of()))).type());
      assertTrue(platform.tenant(DS).subscriptions.isEmpty());
    }

    /** The API was removed and another one added under a new slug. */
    @Test
    void releaseDeletesTheSubscriptionsOfAnApiWithAnotherSlug() {
      platform.subscription(DS, sub(ALICE, "old"), to("https://hook.stadt-x.de/n", "old-api"));
      platform.subscription(DS, sub(ALICE, "current"), to("https://hook.stadt-x.de/n", "ngsi-ld"));
      Map<String, Object> core = new HashMap<>(to("https://hook.stadt-x.de/n", null));
      core.put("jsonldContext", "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld");
      platform.subscription(DS, sub(ALICE, "core"), core);

      SagaCommandResult result =
          execute("PROVISION", release(ngsiLdApi("ngsi-ld", List.of("https://*.stadt-x.de/"))));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(
          Set.of(sub(ALICE, "current"), sub(ALICE, "core")),
          platform.tenant(DS).subscriptions.keySet(),
          "a context without the slug of an API tells nothing");
    }

    /** The API path changed in Draft: every subscription was made through the old path. */
    @Test
    void releaseWithAnotherSlugThanAtTheLastReleaseDeletesEverySubscriptionOfThePlatform() {
      platform.subscription(DS, sub(ALICE, "old"), to("https://hook.stadt-x.de/n", "old-api"));
      Map<String, Object> core = new HashMap<>(to("https://hook.stadt-x.de/n", null));
      core.put("jsonldContext", "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld");
      platform.subscription(DS, sub(ALICE, "core"), core);
      platform.subscription(DS, "urn:ngsi-ld:Subscription:legacy", Map.of());
      Map<String, Object> payload = release(ngsiLdApi("ngsi-ld", List.of("https://*.stadt-x.de/")));
      payload.put("releasedNgsiLdSlug", "old-api");

      SagaCommandResult result = execute("PROVISION", payload);

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(
          Set.of("urn:ngsi-ld:Subscription:legacy"), platform.tenant(DS).subscriptions.keySet());
      assertEquals(Map.of("ngsiLdSlug", "ngsi-ld"), result.resultData());
    }

    /** The Data storage switched to a new Data structure version in Draft. */
    @Test
    void releaseDeletesTheSubscriptionsWithTheContextOfAnotherVersion() {
      String oldElement = ELEMENT.replace(":1.0.0", ":0.9.0");
      String target = "https://hook.stadt-x.de/n";
      platform.subscription(DS, sub(ALICE, "old"), to(target, "ngsi-ld", oldElement + ":T"));
      platform.subscription(DS, sub(ALICE, "current"), to(target, "ngsi-ld"));
      Map<String, Object> core = new HashMap<>(to(target, null));
      core.put("jsonldContext", "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld");
      platform.subscription(DS, sub(ALICE, "core"), core);
      Map<String, Object> legacy = to(target, "ngsi-ld", oldElement + ":T");
      platform.subscription(DS, "urn:ngsi-ld:Subscription:legacy", legacy);

      SagaCommandResult result =
          execute("PROVISION", release(ngsiLdApi("ngsi-ld", List.of("https://*.stadt-x.de/"))));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(
          Set.of(sub(ALICE, "current"), sub(ALICE, "core"), "urn:ngsi-ld:Subscription:legacy"),
          platform.tenant(DS).subscriptions.keySet(),
          "only subscriptions of the platform; the core context stays");
    }

    /** The Data storage switched to another entity type in Draft. */
    @Test
    void releaseDeletesTheSubscriptionsWithTheContextOfARemovedEntityType() {
      String target = "https://hook.stadt-x.de/n";
      platform.subscription(DS, sub(ALICE, "removed"), to(target, "ngsi-ld", ELEMENT + ":Old"));
      platform.subscription(DS, sub(ALICE, "current"), to(target, "ngsi-ld"));

      SagaCommandResult result =
          execute("PROVISION", release(ngsiLdApi("ngsi-ld", List.of("https://*.stadt-x.de/"))));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(Set.of(sub(ALICE, "current")), platform.tenant(DS).subscriptions.keySet());
    }

    /** Only the Data storage of the entity type A switched to a new Data structure version. */
    @Test
    void releaseKeepsTheSubscriptionsOfAnotherEntityType() {
      String oldElement = ELEMENT.replace(":1.0.0", ":0.9.0");
      String target = "https://hook.stadt-x.de/n";
      platform.subscription(DS, sub(ALICE, "a-old"), to(target, "ngsi-ld", oldElement + ":A"));
      platform.subscription(DS, sub(ALICE, "a-current"), to(target, "ngsi-ld", ELEMENT + ":A"));
      platform.subscription(DS, sub(ALICE, "b-current"), to(target, "ngsi-ld", ELEMENT + ":B"));
      Map<String, Object> payload =
          withSinks(release(ngsiLdApi("ngsi-ld", List.of("https://*.stadt-x.de/"))), "A", "B");

      SagaCommandResult result = execute("PROVISION", payload);

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(
          Set.of(sub(ALICE, "a-current"), sub(ALICE, "b-current")),
          platform.tenant(DS).subscriptions.keySet());
    }

    @Test
    void releaseWithTheSlugOfTheLastReleaseKeepsTheAllowedSubscriptions() {
      Map<String, Object> core = new HashMap<>(to("https://hook.stadt-x.de/n", null));
      core.put("jsonldContext", "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld");
      platform.subscription(DS, sub(ALICE, "core"), core);
      Map<String, Object> payload = release(ngsiLdApi("ngsi-ld", List.of("https://*.stadt-x.de/")));
      payload.put("releasedNgsiLdSlug", "ngsi-ld");

      SagaCommandResult result = execute("PROVISION", payload);

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(Set.of(sub(ALICE, "core")), platform.tenant(DS).subscriptions.keySet());
    }

    @Test
    void releaseWithoutAnNgsiLdApiReturnsNoSlug() {
      SagaCommandResult result = execute("PROVISION", release(api("m", "OWS", false)));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(Map.of(), result.resultData(), "the recorded slug stays");
    }

    @Test
    void aFailingSubscriptionDoesNotStopTheOthersAndFailsTheStep() {
      platform.subscription(DS, sub(ALICE, "1"), Map.of("isActive", true));
      platform.subscription(DS, sub(ALICE, "2"), Map.of("isActive", true));
      platform.failing.add(
          server
              .url(FakePlatform.SCORPIO + "subscriptions/")
              .newBuilder()
              .addPathSegment(sub(ALICE, "1"))
              .build()
              .encodedPath());

      SagaCommandResult result = execute("PROVISION", release(api("a", "NGSI_LD", false)));

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("HTTP 500"), result.error());
      assertFalse(result.error().contains(ALICE), result.error());
      assertFalse(platform.tenant(DS).subscriptions.containsKey(sub(ALICE, "2")));
    }

    @Test
    void failsWhenScorpioFails() {
      platform.failing.add("/ngsi-ld/v1/types");

      assertEquals("STEP_FAILED", execute("PROVISION", dataset(DS)).type());
    }

    @Test
    void compensationDeletesOnlyTheContextFolder() {
      platform.tenant(DS).entities.put(entity("T", "1"), "T");
      platform.contextFolders.put(DS, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));
      platform.contextFolders.put(OTHER, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));

      SagaCommandResult result = handle("COMPENSATE_STEP", "UNPROVISION", dataset(DS));

      assertEquals("COMPENSATION_COMPLETED", result.type());
      assertEquals(List.of("DELETE /context-store/" + DS + "/"), platform.requests);
      assertEquals(1, platform.tenant(DS).entities.size(), "never the data in Scorpio");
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
  class RemoveContexts {

    @Test
    void deletesTheContextFolderOfTheDatasetOnly() {
      platform.contextFolders.put(DS, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));
      platform.contextFolders.put(OTHER, new java.util.LinkedHashMap<>(Map.of("x:T", "{}")));

      assertEquals("STEP_COMPLETED", execute("REMOVE_CONTEXTS", dataset(DS)).type());

      assertEquals(List.of(OTHER), List.copyOf(platform.contextFolders.keySet()));
    }

    /** Unrelease keeps the data and the subscriptions and does not call the broker. */
    @Test
    void keepsTheSubscriptionsAndTheData() {
      platform.subscription(DS, sub(ALICE, "1"), Map.of("isActive", true));
      platform.tenant(DS).entities.put(entity("WeatherObserved", "1"), "WeatherObserved");

      assertEquals("STEP_COMPLETED", execute("REMOVE_CONTEXTS", dataset(DS)).type());

      assertEquals(1, platform.tenant(DS).subscriptions.size());
      assertEquals(1, platform.tenant(DS).entities.size());
      assertTrue(platform.requests.stream().noneMatch(r -> r.contains("/ngsi-ld/")));
    }

    @Test
    void failsWhenTheFolderDeleteFails() {
      platform.failing.add(FakePlatform.CONTEXT_STORE);

      assertEquals("STEP_FAILED", execute("REMOVE_CONTEXTS", dataset(DS)).type());
    }
  }

  @Nested
  class Unprovision {

    @BeforeEach
    void data() {
      platform.subscription(DS, sub(ALICE, "1"), Map.of());
      platform.subscription(OTHER, sub(ALICE, "1"), Map.of());
      for (int i = 0; i < 2500; i++) {
        platform.tenant(DS).entities.put(entity("WeatherObserved", "w" + i), "WeatherObserved");
      }
      platform.tenant(DS).entities.put(entity("Device", "d1"), "Device");
      platform.tenant(OTHER).entities.put(entity("WeatherObserved", "w1"), "WeatherObserved");
      platform.tenant(DS).temporal.put(entity("WeatherObserved", "w1"), "WeatherObserved");
      platform.tenant(OTHER).temporal.put(entity("WeatherObserved", "w1"), "WeatherObserved");
      // History of an entity that no longer exists as a current entity (F-10).
      platform.tenant(DS).temporal.put(entity("WeatherObserved", "gone"), "WeatherObserved");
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
      assertEquals(
          List.of(sub(ALICE, "1")), List.copyOf(platform.tenant(OTHER).subscriptions.keySet()));
      assertEquals(
          List.of(entity("WeatherObserved", "w1")),
          List.copyOf(platform.tenant(OTHER).entities.keySet()));
      assertEquals(
          List.of(entity("WeatherObserved", "w1")),
          List.copyOf(platform.tenant(OTHER).temporal.keySet()));
      assertTrue(platform.tenant(DS).subscriptions.isEmpty());
      assertTrue(platform.tenant(DS).entities.isEmpty());
      assertTrue(
          platform.tenant(DS).temporal.isEmpty(),
          "also the history of an entity that no longer exists");
      assertTrue(
          platform.requests.contains("POST /ngsi-ld/v1/entityOperations/query"),
          "the entities are found without type");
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
      assertTrue(platform.tenant(DS).entities.isEmpty());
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
          List.of(entity("WeatherObserved", "w1")),
          List.copyOf(platform.tenant(OTHER).entities.keySet()));
      assertTrue(platform.requests.contains("GET /ngsi-ld/v1/types"));
    }

    @Test
    void toleratesAnInstallationWithoutHistory() {
      platform.historyOffStatus = 400;

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());
      assertEquals(
          List.of(entity("WeatherObserved", "w1")),
          List.copyOf(platform.tenant(OTHER).entities.keySet()));
    }

    @Test
    void toleratesA404FromTheTemporalApi() {
      platform.historyOffStatus = 404;

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());
      assertTrue(platform.tenant(DS).entities.isEmpty());
    }

    @Test
    void deletesTheHistoryWhenTheHistoryIsOn() {
      historyOn();

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());
      assertEquals(
          List.of(entity("WeatherObserved", "w1")),
          List.copyOf(platform.tenant(OTHER).temporal.keySet()));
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
      platform.tenant(DS).entities.clear();
      platform.historyOffStatus = 400;

      SagaCommandResult result = execute("UNPROVISION", payload());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(
          result.error().contains("Query Scorpio temporal entities failed: HTTP 400"),
          result.error());
    }

    /** H-11: with the history on, a 404 of the temporal query is an error, not "history off". */
    @Test
    void failsWhenTheHistoryIsOnAndTheTemporalQueryAnswers404() {
      historyOn();
      platform.tenant(DS).entities.clear();
      platform.historyOffStatus = 404;

      SagaCommandResult result = execute("UNPROVISION", payload());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(
          result.error().contains("Query Scorpio temporal entities failed: HTTP 404"),
          result.error());
    }

    @Test
    void failsWhenABatchDeleteAnswers207WithAnErrorOtherThanNotFound() {
      platform.batchDeleteErrors.put(
          entity("Device", "d1"), "https://uri.etsi.org/ngsi-ld/errors/InternalError");

      SagaCommandResult result = execute("UNPROVISION", payload());

      assertEquals("STEP_FAILED", result.type());
      assertTrue(result.error().contains("failed for 1 entity(ies): HTTP 207"), result.error());
      assertFalse(result.error().contains("broker internals"), result.error());
      assertFalse(result.error().contains("InternalError"), result.error());
      assertFalse(result.error().contains(ALICE), result.error());
      assertTrue(platform.tenant(DS).entities.containsKey(entity("Device", "d1")));
    }

    @Test
    void acceptsABatchDeleteThatAnswers207WithNotFoundOnly() {
      platform.batchDeleteErrors.put(
          entity("Device", "d1"), "https://uri.etsi.org/ngsi-ld/errors/ResourceNotFound");

      assertEquals("STEP_COMPLETED", execute("UNPROVISION", payload()).type());
      assertEquals(
          List.of(entity("WeatherObserved", "w1")),
          List.copyOf(platform.tenant(OTHER).entities.keySet()));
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
      assertTrue(
          platform.tenant(DS).entities.isEmpty(),
          "entities are deleted although subscriptions fail");
    }
  }

  @Nested
  class Prune {

    @BeforeEach
    void data() {
      platform.subscription(DS, sub(ALICE, "1"), Map.of());
      for (int i = 0; i < 1500; i++) {
        platform.tenant(DS).entities.put(entity("WeatherObserved", "w" + i), "WeatherObserved");
      }
      platform.tenant(DS).entities.put(entity("Device", "d1"), "Device");
      platform.tenant(OTHER).entities.put(entity("Device", "d1"), "Device");
      platform.tenant(DS).temporal.put(entity("Device", "d1"), "Device");
      platform.tenant(DS).temporal.put(entity("WeatherObserved", "w1"), "WeatherObserved");
      // History of entities that no longer exist as current entities (F-10).
      platform.tenant(DS).temporal.put(entity("Device", "gone"), "Device");
      platform.tenant(DS).temporal.put(entity("WeatherObserved", "gone"), "WeatherObserved");
    }

    private Map<String, Object> payload(String... entityTypes) {
      Map<String, Object> payload = dataset(DS);
      payload.put(
          "datasinks",
          java.util.Arrays.stream(entityTypes)
              .map(type ->
                  (Object) Map.of("type", "NGSI_LD", "configuration", Map.of("entityType", type)))
              .toList());
      return payload;
    }

    @Test
    void deletesOnlyTheEntitiesOfTheRemovedType() {
      SagaCommandResult result = execute("PRUNE", payload("WeatherObserved"));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(1500, platform.tenant(DS).entities.size());
      assertFalse(platform.tenant(DS).entities.containsKey(entity("Device", "d1")));
      assertTrue(
          platform.tenant(OTHER).entities.containsKey(entity("Device", "d1")), "other dataset");
      assertEquals(
          List.of(entity("WeatherObserved", "w1"), entity("WeatherObserved", "gone")),
          List.copyOf(platform.tenant(DS).temporal.keySet()),
          "the history of removed types goes, also of entities that no longer exist");
      assertEquals(1, platform.tenant(DS).subscriptions.size(), "subscriptions stay");
      assertFalse(platform.requests.stream().anyMatch(r -> r.contains("subscriptions")));
    }

    @Test
    void toleratesAnInstallationWithoutHistory() {
      platform.historyOffStatus = 404;

      assertEquals("STEP_COMPLETED", execute("PRUNE", payload("WeatherObserved")).type());
      assertFalse(platform.tenant(DS).entities.containsKey(entity("Device", "d1")));
    }

    @Test
    void deletesOnlyTheRemovedTypeAlsoPerType() {
      platform.rejectUntypedQuery = true;

      assertEquals("STEP_COMPLETED", execute("PRUNE", payload("WeatherObserved")).type());
      assertEquals(1500, platform.tenant(DS).entities.size());
      assertFalse(platform.tenant(DS).entities.containsKey(entity("Device", "d1")));
    }

    @Test
    void deletesNothingWithoutNgsiLdSink() {
      Map<String, Object> payload = dataset(DS);
      payload.put("datasinks", List.of(Map.of("type", "POSTGIS")));

      assertEquals("STEP_COMPLETED", execute("PRUNE", payload).type());

      assertEquals(1501, platform.tenant(DS).entities.size());
      assertEquals(4, platform.tenant(DS).temporal.size());
      assertTrue(platform.requests.isEmpty());
    }

    @Test
    void keepsEverythingWhenAllTypesRemain() {
      assertEquals("STEP_COMPLETED", execute("PRUNE", payload("WeatherObserved", "Device")).type());
      assertEquals(1501, platform.tenant(DS).entities.size());
      assertEquals(4, platform.tenant(DS).temporal.size());
      assertFalse(platform.requests.stream().anyMatch(r -> r.startsWith("DELETE")));
      assertFalse(platform.requests.stream().anyMatch(r -> r.contains("delete")));
    }

    @Test
    void failsWhenScorpioFails() {
      platform.failing.add("/ngsi-ld/v1/");

      assertEquals("STEP_FAILED", execute("PRUNE", payload("WeatherObserved")).type());
      assertEquals(1501, platform.tenant(DS).entities.size());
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

    /**
     * {@code subscriptionsEnabled} null leaves the field out, like an older authz-repository. The
     * dataset gets a folder in the context backend, so RECONCILE visits its tenant.
     */
    private void dataset(String id, boolean openData, String status, Boolean subscriptions) {
      folder(id);
      Map<String, Object> state = new HashMap<>();
      state.put("poolId", POOL);
      state.put("openDataAccess", openData);
      state.put("status", status);
      state.put("sagaInFlight", false);
      if (subscriptions != null) {
        state.put("subscriptionsEnabled", subscriptions);
      }
      platform.datasetStates.put(id, state);
    }

    @Test
    void deletesEverySubscriptionWhileSubscriptionsAreOff() {
      dataset(DS, true, "AVAILABLE", false);
      user(ALICE, assignment("DATAPOOL", POOL, "DATASET_PAYLOAD_READ"));
      platform.subscription(DS, sub(ALICE, "active"), Map.of("isActive", true));
      platform.subscription(DS, sub(ALICE, "self"), Map.of("isActive", false));
      platform.subscription(
          DS, sub("anonymous", "valid"), Map.of("expiresAt", "2026-10-15T12:30:00Z"));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertTrue(platform.tenant(DS).subscriptions.isEmpty());
      assertEquals(3, result.resultData().get("deleted"));
      assertEquals(3, result.resultData().get("checked"));
      assertFalse(
          platform.requests.stream().anyMatch(r -> r.contains("/user-context/")),
          "the rights cannot change the decision");
    }

    /** Only a known fact deletes: a dataset state without the flag changes nothing. */
    @Test
    void keepsTheSubscriptionsWhenTheFlagIsUnknown() {
      dataset(DS, false, "AVAILABLE", null);
      user(ALICE, assignment("DATAPOOL", POOL, "DATASET_PAYLOAD_READ"));
      platform.subscription(DS, sub(ALICE, "active"), Map.of("isActive", true));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals(1, platform.tenant(DS).subscriptions.size());
      assertEquals(0, result.resultData().get("deleted"));
    }

    @Test
    void keepsTheSubscriptionsOfAnOwnerWithTheReadPermission() {
      dataset(DS, false, "AVAILABLE");
      user(ALICE, assignment("DATAPOOL", POOL, "DATASET_PAYLOAD_READ"));
      platform.subscription(DS, sub(ALICE, "1"), Map.of("isActive", true));
      platform.subscription(DS, sub(ALICE, "self"), Map.of("isActive", false));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(2, platform.tenant(DS).subscriptions.size());
      assertEquals(
          false, platform.tenant(DS).subscriptions.get(sub(ALICE, "self")).get("isActive"));
      assertEquals(0, result.resultData().get("deleted"));
    }

    @Test
    void keepsAValidAnonymousSubscriptionOfOpenData() {
      dataset(DS, true, "AVAILABLE", true);
      platform.subscription(DS, sub("anonymous", "1"), Map.of("expiresAt", "2026-10-15T12:30:00Z"));

      execute("RECONCILE", Map.of());

      assertEquals(1, platform.tenant(DS).subscriptions.size());
    }

    @Test
    void deletesWhenTheOwnerLostTheReadPermission() {
      dataset(DS, false, "AVAILABLE");
      user(ALICE, assignment("DATASET", OTHER, "DATASET_PAYLOAD_READ"));
      platform.subscription(DS, sub(ALICE, "1"), Map.of("isActive", true));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertTrue(platform.tenant(DS).subscriptions.isEmpty());
      assertEquals(1, result.resultData().get("deleted"));
    }

    @Test
    void deletesWhenTheOwnerNoLongerExists() {
      dataset(DS, false, "AVAILABLE");
      platform.subscription(DS, sub(ALICE, "1"), Map.of());

      execute("RECONCILE", Map.of());

      assertTrue(platform.tenant(DS).subscriptions.isEmpty());
    }

    /**
     * The platform never pauses: a dataset that is not released keeps its subscriptions (no route,
     * no Pipeline, so no notification), and a dataset without a known state changes nothing.
     */
    @Test
    void keepsTheSubscriptionsOfAnUnreleasedOrUnknownDataset() {
      dataset(DS, true, "READY");
      folder(OTHER);
      platform.subscription(DS, sub("anonymous", "1"), Map.of());
      platform.subscription(OTHER, sub(ALICE, "1"), Map.of());

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals(1, platform.tenant(DS).subscriptions.size());
      assertEquals(1, platform.tenant(OTHER).subscriptions.size());
      assertEquals(0, result.resultData().get("deleted"));
    }

    @Test
    void deletesAnonymousSubscriptionsWhenOpenDataEndsOrTheyExpire() {
      dataset(DS, false, "AVAILABLE");
      dataset(OTHER, true, "AVAILABLE");
      platform.subscription(DS, sub("anonymous", "closed"), Map.of());
      platform.subscription(
          OTHER, sub("anonymous", "expired"), Map.of("expiresAt", "2026-10-15T11:59:59Z"));
      platform.subscription(
          OTHER, sub("anonymous", "valid"), Map.of("expiresAt", "2026-10-15T12:30:00Z"));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertTrue(platform.tenant(DS).subscriptions.isEmpty());
      assertEquals(
          List.of(sub("anonymous", "valid")),
          List.copyOf(platform.tenant(OTHER).subscriptions.keySet()));
      assertEquals(2, result.resultData().get("deleted"));
    }

    @Test
    void keepsAnAnonymousSubscriptionWhenTheOpenDataFlagIsUnknown() {
      folder(DS);
      platform.datasetStates.put(
          DS, Map.of("poolId", POOL, "status", "AVAILABLE", "subscriptionsEnabled", true));
      platform.subscription(DS, sub("anonymous", "1"), Map.of());

      execute("RECONCILE", Map.of());

      assertEquals(1, platform.tenant(DS).subscriptions.size());
    }

    @Test
    void changesNothingWhenTheAuthzRepositoryFailsAndReportsIt() {
      dataset(DS, false, "AVAILABLE");
      platform.failing.add(FakePlatform.USER_CONTEXT);
      platform.subscription(DS, sub(ALICE, "1"), Map.of("isActive", true));
      platform.subscription(DS, sub(ALICE, "2"), Map.of("isActive", false));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_FAILED", result.type());
      assertEquals(2, platform.tenant(DS).subscriptions.size());
    }

    /** The settings of the NGSI_LD named API in the state of a dataset. */
    private void settings(String id, List<String> allowlist, String slug) {
      Map<String, Object> state = new HashMap<>(platform.datasetStates.get(id));
      state.put("notificationAllowlist", allowlist);
      state.put("ngsiLdSlug", slug);
      platform.datasetStates.put(id, state);
    }

    @Test
    void deletesTheSubscriptionsOutsideTheAllowlistOrOfAnotherApi() {
      dataset(DS, false, "AVAILABLE");
      settings(DS, List.of("https://*.stadt-x.de/"), "ngsi-ld");
      user(ALICE, assignment("DATAPOOL", POOL, "DATASET_PAYLOAD_READ"));
      platform.subscription(DS, sub(ALICE, "allowed"), to("https://hook.stadt-x.de/n", "ngsi-ld"));
      platform.subscription(DS, sub(ALICE, "outside"), to("https://evil.example/n", "ngsi-ld"));
      platform.subscription(DS, sub(ALICE, "removed-api"), to("https://hook.stadt-x.de/n", "old"));

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(Set.of(sub(ALICE, "allowed")), platform.tenant(DS).subscriptions.keySet());
      assertEquals(2, result.resultData().get("deleted"));
    }

    /** An unrelease sets the status at once; its saga removes the folder after the wait. */
    @Test
    void keepsTheFolderOfADatasetWhileASagaRuns() {
      dataset(OTHER, false, "READY");
      Map<String, Object> state = new HashMap<>(platform.datasetStates.get(OTHER));
      state.put("sagaInFlight", true);
      platform.datasetStates.put(OTHER, state);
      platform.contextMtimes.put(OTHER, OLDER);

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertTrue(platform.contextFolders.containsKey(OTHER));
      assertEquals(0, result.resultData().get("contextFoldersDeleted"));
    }

    @Test
    void keepsTheFolderWhenItIsUnknownWhetherASagaRuns() {
      dataset(OTHER, false, "READY");
      platform.datasetStates.get(OTHER).remove("sagaInFlight");
      platform.contextMtimes.put(OTHER, OLDER);

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertTrue(platform.contextFolders.containsKey(OTHER));
      assertEquals(0, result.resultData().get("contextFoldersDeleted"));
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
    void changesNoSubscriptionWhenTheContextBackendCannotListTheDatasets() {
      dataset(DS, true, "AVAILABLE", false);
      platform.subscription(DS, sub("anonymous", "1"), Map.of());
      platform.failing.add(FakePlatform.CONTEXT_STORE);

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_FAILED", result.type());
      assertEquals(
          1, platform.tenant(DS).subscriptions.size(), "the datasets to visit are the folders");
    }

    @Test
    void ignoresSubscriptionsOfAnotherIdForm() {
      folder(DS);
      platform.contextMtimes.put(DS, YOUNG);
      platform.subscription(DS, "urn:ngsi-ld:Subscription:legacy", Map.of());

      SagaCommandResult result = execute("RECONCILE", Map.of());

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(0, result.resultData().get("checked"));
      assertTrue(platform.tenant(DS).subscriptions.containsKey("urn:ngsi-ld:Subscription:legacy"));
      assertFalse(platform.requests.stream().anyMatch(r -> r.contains("/authz/")));
    }
  }
}
