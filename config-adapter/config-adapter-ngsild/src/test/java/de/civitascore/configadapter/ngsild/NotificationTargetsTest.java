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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class NotificationTargetsTest {

  private static final List<String> ALLOW = List.of("https://*.stadt-x.de/");

  /** The vectors the gateway plugin is tested with. */
  static Stream<Arguments> sharedTargetCases() throws IOException {
    JsonNode cases =
        new ObjectMapper()
            .readTree(Path.of("../../apisix-plugins/ngsi-ld-guard/t/target-cases.json").toFile());
    List<Arguments> arguments = new ArrayList<>();
    for (JsonNode target : cases.get("targets")) {
      List<String> entries = new ArrayList<>();
      target.get("entries").forEach(entry -> entries.add(entry.asText()));
      arguments.add(
          Arguments.of(target.get("target").asText(), entries, target.get("allowed").asBoolean()));
    }
    return arguments.stream();
  }

  @ParameterizedTest(name = "{0} with {1}: {2}")
  @MethodSource("sharedTargetCases")
  void matchesLikeTheGatewayPlugin(String target, List<String> entries, boolean allowed) {
    assertEquals(allowed, NotificationTargets.allowed(target, entries));
  }

  @Test
  void anEntryAllowsATarget() {
    assertTrue(NotificationTargets.allowed("https://hooks.stadt-x.de/notify", ALLOW));
    assertTrue(
        NotificationTargets.allowed(
            "http://partner.example.org:8080/n?x=1", List.of("http://partner.example.org:8080/")));
    assertTrue(
        NotificationTargets.allowed("https://[2001:4860:4860::8888]/n", List.of("https://*")));
    assertTrue(
        NotificationTargets.allowed("https://a.de/x", List.of("https://b.de/", "https://a.de/")));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://hooks.stadt-x.de@evil.example/",
        "https://x@hooks.stadt-x.de/",
        "https://hooks.stadt-x.de%2eevil.example/",
        "mqtt://hooks.stadt-x.de/",
        "hooks.stadt-x.de/",
        "https://hooks.stadt-x.de/a b",
        "https://*.stadt-x.de/",
        "https://a.stadt-x.de:99999/",
        "https://a.stadt-x.de/n#fragment",
        "https://a.stadt-x.de/ä",
        "https://evil.example/",
        "https://hooks..stadt-x.de/"
      })
  void aTargetOfAWrongFormOrWithoutAMatchingEntryIsNotAllowed(String target) {
    assertFalse(NotificationTargets.allowed(target, ALLOW));
  }

  @Test
  void aPathTraversalIsNotAllowed() {
    List<String> entries = List.of("https://partner.example.org/");
    assertFalse(NotificationTargets.allowed("https://partner.example.org/api/../admin", entries));
    assertFalse(
        NotificationTargets.allowed("https://partner.example.org/api/%2e%2e/admin", entries));
  }

  @Test
  void noAllowlistOrNoValidEntryAllowsNothing() {
    assertFalse(NotificationTargets.allowed("https://hooks.stadt-x.de/", List.of()));
    assertFalse(
        NotificationTargets.allowed(
            "https://hooks.stadt-x.de/", List.of("not an entry", "https://*x.stadt-x.de/")));
    assertFalse(NotificationTargets.allowed(null, ALLOW));
  }
}
