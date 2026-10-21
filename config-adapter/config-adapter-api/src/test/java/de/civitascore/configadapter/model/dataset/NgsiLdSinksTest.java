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

  static Map<String, Object> sink(String type, String entityType, List<String> allowlist) {
    Map<String, Object> configuration = new HashMap<>();
    configuration.put("element", "urn:core:model:weather:1.0.0");
    configuration.put("entityType", entityType);
    if (allowlist != null) {
      configuration.put("notificationAllowlist", allowlist);
    }
    return Map.of(
        "type",
        type,
        "configuration",
        configuration,
        "dataStructure",
        Map.of("type", "object", "properties", Map.of("temperature", Map.of("type", "number"))));
  }

  @Test
  void parsesNgsiLdSinksAndIgnoresOthers() {
    Map<String, Object> payload =
        Map.of(
            "datasinks",
            List.of(
                sink("NGSI_LD", "WeatherObserved", List.of("https://*.stadt-x.de/")),
                sink("NGSI_LD", "Device", List.of("https://*.stadt-x.de/", "https://p.org/hook")),
                sink("NGSI_LD_HISTORY", "WeatherObserved", null),
                Map.of("type", "POSTGIS", "configuration", Map.of("tableName", "t"))));

    NgsiLdSinks sinks = NgsiLdSinks.from(payload, true);

    assertEquals(2, sinks.sinks().size());
    assertEquals(List.of("WeatherObserved", "Device"), sinks.entityTypes());
    assertEquals(
        List.of("https://*.stadt-x.de/", "https://p.org/hook"), sinks.notificationAllowlist());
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
    Map<String, Object> shared = new HashMap<>(sink("NGSI_LD", "A", List.of("https://a.example/")));
    shared.put("id", "urn:core:dataset:acme:datasink:weather:1.0.0");
    Map<String, Object> drifted = new HashMap<>(shared);
    drifted.put("id", "urn:core:dataset:acme:datasink:weather:1.1.0");
    Map<String, Object> payload = Map.of("datasinks", List.of(shared, shared, drifted));

    NgsiLdSinks sinks = NgsiLdSinks.from(payload, true);

    assertEquals(1, sinks.sinks().size());
    assertEquals(List.of("A"), sinks.entityTypes());
    assertEquals(List.of("https://a.example/"), sinks.notificationAllowlist());
  }

  @Test
  void rejectsTwoDataStoragesWithTheSameEntityTypeWhenComplete() {
    Map<String, Object> one = new HashMap<>(sink("NGSI_LD", "A", null));
    one.put("id", "urn:core:dataset:acme:datasink:one:1.0.0");
    Map<String, Object> two = new HashMap<>(sink("NGSI_LD", "A", null));
    two.put("id", "urn:core:dataset:acme:datasink:two:1.0.0");

    assertThrows(
        IllegalArgumentException.class,
        () -> NgsiLdSinks.from(Map.of("datasinks", List.of(one, two)), true));
  }

  @Test
  void rejectsDuplicateEntityTypesOnlyWhenComplete() {
    Map<String, Object> duplicate =
        Map.of("datasinks", List.of(sink("NGSI_LD", "A", null), sink("NGSI_LD", "A", null)));

    assertThrows(IllegalArgumentException.class, () -> NgsiLdSinks.from(duplicate, true));
    assertEquals(List.of("A"), NgsiLdSinks.from(duplicate, false).entityTypes());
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

  @Test
  void rejectsMalformedDatasinks() {
    assertThrows(
        IllegalArgumentException.class, () -> NgsiLdSinks.from(Map.of("datasinks", "x"), true));
    assertThrows(
        IllegalArgumentException.class,
        () -> NgsiLdSinks.from(Map.of("datasinks", List.of("x")), true));
  }
}
