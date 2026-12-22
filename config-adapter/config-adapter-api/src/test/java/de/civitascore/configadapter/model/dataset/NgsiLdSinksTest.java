/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.model.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NgsiLdSinksTest {

  /** A sink entry; {@code oldAllowlist} is the field that a configuration before R-49 can have. */
  static Map<String, Object> sink(String type, String entityType, List<String> oldAllowlist) {
    Map<String, Object> configuration = new HashMap<>();
    configuration.put("element", "urn:core:model:weather:1.0.0");
    configuration.put("entityType", entityType);
    if (oldAllowlist != null) {
      configuration.put("notificationAllowlist", oldAllowlist);
    }
    return Map.of(
        "type",
        type,
        "configuration",
        configuration,
        "dataStructure",
        Map.of("type", "object", "properties", Map.of("temperature", Map.of("type", "number"))),
        "context",
        context(entityType));
  }

  /** A finished {@code @context} document (C13). */
  static Map<String, Object> context(String entityType) {
    return Map.of("@context", List.of(Map.of(entityType, "https://example.org/" + entityType)));
  }

  /** A complete sink entry with the given {@code context} value; null leaves it out. */
  private static Map<String, Object> sinkWithContext(Object context) {
    Map<String, Object> entry = new HashMap<>(sink("NGSI_LD", "A", null));
    entry.remove("context");
    if (context != null) {
      entry.put("context", context);
    }
    return Map.of("datasinks", List.of(entry));
  }

  @Test
  void parsesNgsiLdSinksAndIgnoresOthers() {
    Map<String, Object> payload =
        Map.of(
            "datasinks",
            List.of(
                sink("NGSI_LD", "WeatherObserved", null),
                sink("NGSI_LD", "Device", null),
                sink("NGSI_LD_HISTORY", "WeatherObserved", null),
                Map.of("type", "POSTGIS", "configuration", Map.of("tableName", "t"))));

    NgsiLdSinks sinks = NgsiLdSinks.from(payload, true);

    assertEquals(2, sinks.sinks().size());
    assertEquals(List.of("WeatherObserved", "Device"), sinks.entityTypes());
  }

  /**
   * R-49: the allowlist is on the named API. A sink configuration stored before R-49 can still have
   * {@code notificationAllowlist}; it is read without error and not used.
   */
  @Test
  void ignoresAnOldNotificationAllowlistInTheSinkConfiguration() {
    Map<String, Object> payload =
        Map.of("datasinks", List.of(sink("NGSI_LD", "A", List.of("https://a.example/"))));

    NgsiLdSinks sinks = NgsiLdSinks.from(payload, true);

    assertEquals(List.of("A"), sinks.entityTypes());
    assertEquals(
        List.of("entityType", "element", "dataStructure", "context"),
        java.util.Arrays.stream(NgsiLdSinks.Sink.class.getRecordComponents())
            .map(java.lang.reflect.RecordComponent::getName)
            .toList(),
        "a sink has no allowlist");
  }

  @Test
  void absentDatasinksIsEmpty() {
    assertTrue(NgsiLdSinks.from(Map.of(), true).isEmpty());
  }

  @Test
  void rejectsInvalidEntityType() {
    Map<String, Object> payload = Map.of("datasinks", List.of(sink("NGSI_LD", "1abc", null)));
    Map<String, Object> colon = Map.of("datasinks", List.of(sink("NGSI_LD", "a:b", null)));

    assertThrows(IllegalArgumentException.class, () -> NgsiLdSinks.from(payload, false));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdSinks.from(colon, false));
  }

  @Test
  void readsTheSameDataStorageOnceWhenItRepeats() {
    Map<String, Object> shared = new HashMap<>(sink("NGSI_LD", "A", null));
    shared.put("id", "urn:core:dataset:acme:datasink:weather:1.0.0");
    Map<String, Object> drifted = new HashMap<>(shared);
    drifted.put("id", "urn:core:dataset:acme:datasink:weather:1.1.0");
    Map<String, Object> payload = Map.of("datasinks", List.of(shared, shared, drifted));

    NgsiLdSinks sinks = NgsiLdSinks.from(payload, true);

    assertEquals(1, sinks.sinks().size());
    assertEquals(List.of("A"), sinks.entityTypes());
  }

  @Test
  void readsEveryEntityTypeOfOneDataStorage() {
    Map<String, Object> weather = new HashMap<>(sink("NGSI_LD", "A", null));
    weather.put("id", "urn:core:dataset:acme:datasink:storage:1.0.0");
    Map<String, Object> parking = new HashMap<>(sink("NGSI_LD", "B", null));
    parking.put("id", "urn:core:dataset:acme:datasink:storage:1.0.0");

    NgsiLdSinks sinks = NgsiLdSinks.from(Map.of("datasinks", List.of(weather, parking)), true);

    assertEquals(List.of("A", "B"), sinks.entityTypes());
  }

  /** D5: two Data storages of one entity type and one version are one entity type of the guard. */
  @Test
  void mergesTwoDataStoragesWithTheSameEntityTypeAndVersion() {
    Map<String, Object> one = new HashMap<>(sink("NGSI_LD", "A", null));
    one.put("id", "urn:core:dataset:acme:datasink:one:1.0.0");
    Map<String, Object> two = new HashMap<>(sink("NGSI_LD", "A", null));
    two.put("id", "urn:core:dataset:acme:datasink:two:1.0.0");

    NgsiLdSinks sinks = NgsiLdSinks.from(Map.of("datasinks", List.of(one, two)), true);

    assertEquals(1, sinks.sinks().size());
    assertEquals(List.of("A"), sinks.entityTypes());
  }

  /** D6: two Data storages of one entity type must use the same Data structure version. */
  @Test
  void rejectsTwoDataStoragesWithTheSameEntityTypeAndAnotherVersionWhenComplete() {
    Map<String, Object> one = new HashMap<>(sink("NGSI_LD", "A", null));
    one.put("id", "urn:core:dataset:acme:datasink:one:1.0.0");
    Map<String, Object> two = new HashMap<>(sink("NGSI_LD", "A", null));
    two.put("id", "urn:core:dataset:acme:datasink:two:1.0.0");
    Map<String, Object> otherVersion = new HashMap<>(configurationOf(two));
    otherVersion.put("element", "urn:core:model:weather:1.1.0");
    two.put("configuration", otherVersion);

    IllegalArgumentException error =
        assertThrows(
            IllegalArgumentException.class,
            () -> NgsiLdSinks.from(Map.of("datasinks", List.of(one, two)), true));
    assertTrue(error.getMessage().contains("same Data structure version"), error.getMessage());
  }

  @Test
  void readsDuplicateEntityTypesOnceWhenNotComplete() {
    Map<String, Object> duplicate =
        Map.of("datasinks", List.of(sink("NGSI_LD", "A", null), sink("NGSI_LD", "A", null)));

    assertEquals(List.of("A"), NgsiLdSinks.from(duplicate, false).entityTypes());
    assertEquals(List.of("A"), NgsiLdSinks.from(duplicate, true).entityTypes());
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> configurationOf(Map<String, Object> sink) {
    return (Map<String, Object>) sink.get("configuration");
  }

  /** W-4: an entity type must not be a term of the NGSI-LD core context. */
  @Test
  void rejectsCoreTermsAsEntityType() {
    for (String type : List.of("Feature", "Property", "Subscription", "Point")) {
      Map<String, Object> payload = Map.of("datasinks", List.of(sink("NGSI_LD", type, null)));
      assertThrows(IllegalArgumentException.class, () -> NgsiLdSinks.from(payload, true), type);
    }
  }

  @Test
  void completeRequiresElementAndDataStructure() {
    Map<String, Object> withoutStructure =
        Map.of(
            "datasinks",
            List.of(
                Map.of(
                    "type",
                    "NGSI_LD",
                    "configuration",
                    Map.of("entityType", "A", "element", "urn:x"))));
    Map<String, Object> withoutElement =
        Map.of(
            "datasinks",
            List.of(
                Map.of(
                    "type",
                    "NGSI_LD",
                    "configuration",
                    Map.of("entityType", "A"),
                    "dataStructure",
                    Map.of("type", "object"))));

    assertThrows(IllegalArgumentException.class, () -> NgsiLdSinks.from(withoutStructure, true));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdSinks.from(withoutElement, true));
    assertEquals(1, NgsiLdSinks.from(withoutStructure, false).sinks().size());
  }

  /** C13: a complete NGSI_LD sink carries its finished {@code @context} document. */
  @Test
  void readsTheContextDocumentOfASink() {
    NgsiLdSinks sinks =
        NgsiLdSinks.from(Map.of("datasinks", List.of(sink("NGSI_LD", "A", null))), true);

    assertEquals(context("A"), sinks.sinks().get(0).context());
  }

  @Test
  void completeRequiresAContextDocumentWithTheContextKey() {
    for (Object context : java.util.Arrays.asList(null, "x", Map.of(), Map.of("other", "x"))) {
      Map<String, Object> payload = sinkWithContext(context);
      IllegalArgumentException error =
          assertThrows(
              IllegalArgumentException.class,
              () -> NgsiLdSinks.from(payload, true),
              String.valueOf(context));
      assertTrue(error.getMessage().contains("@context"), error.getMessage());
    }
  }

  @Test
  void aTeardownNeedsNoContextDocument() {
    assertEquals(List.of("A"), NgsiLdSinks.from(sinkWithContext(null), false).entityTypes());
    assertEquals(List.of("A"), NgsiLdSinks.from(sinkWithContext("x"), false).entityTypes());
  }

  /** A Data storage that waits for its removal is one entry without configuration. */
  @Test
  void aTeardownSkipsAnEntryWithoutConfiguration() {
    Map<String, Object> pending = new HashMap<>();
    pending.put("type", "NGSI_LD");
    pending.put("configuration", null);
    Map<String, Object> payload = Map.of("datasinks", List.of(pending, sink("NGSI_LD", "A", null)));

    assertEquals(List.of("A"), NgsiLdSinks.from(payload, false).entityTypes());
    assertThrows(IllegalArgumentException.class, () -> NgsiLdSinks.from(payload, true));
  }

  @Test
  void rejectsMalformedDatasinks() {
    assertThrows(
        IllegalArgumentException.class, () -> NgsiLdSinks.from(Map.of("datasinks", "x"), true));
    assertThrows(
        IllegalArgumentException.class,
        () -> NgsiLdSinks.from(Map.of("datasinks", List.of("x")), true));
  }
}
