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

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SubscriptionsTest {

  private static final Instant NOW = Instant.parse("2026-10-15T12:00:00Z");

  @Test
  void readsTheMarkerFromReceiverInfo() {
    assertTrue(Subscriptions.pausedByPlatform(FakePlatform.pausedByPlatform()));
    Map<String, Object> single =
        Map.of(
            "notification",
            Map.of(
                "endpoint",
                Map.of("receiverInfo", Map.of("key", Subscriptions.MARKER_KEY, "value", "true"))));
    assertTrue(Subscriptions.pausedByPlatform(single), "a single entry comes as an object");
    assertFalse(
        Subscriptions.pausedByPlatform(
            Map.of(
                "notification",
                FakePlatform.notification(List.of(FakePlatform.otherReceiverInfo())))));
    assertFalse(Subscriptions.pausedByPlatform(Map.of()));
  }

  @Test
  @SuppressWarnings("unchecked")
  void pausePatchAddsTheMarkerOnceAndDropsReadOnlyMembers() {
    Map<String, Object> patch = Subscriptions.pausePatch(FakePlatform.pausedByPlatform());

    assertEquals(false, patch.get("isActive"));
    Map<String, Object> notification = (Map<String, Object>) patch.get("notification");
    assertFalse(notification.keySet().stream().anyMatch(Subscriptions.READ_ONLY::contains));
    assertEquals("keyValues", notification.get("format"));
    List<Object> receiverInfo =
        (List<Object>) ((Map<String, Object>) notification.get("endpoint")).get("receiverInfo");
    assertEquals(
        List.of(
            FakePlatform.otherReceiverInfo(),
            Map.of("key", Subscriptions.MARKER_KEY, "value", "true")),
        receiverInfo);
  }

  @Test
  @SuppressWarnings("unchecked")
  void resumePatchRemovesOnlyTheMarker() {
    Map<String, Object> patch = Subscriptions.resumePatch(FakePlatform.pausedByPlatform());

    assertEquals(true, patch.get("isActive"));
    Map<String, Object> endpoint =
        (Map<String, Object>) ((Map<String, Object>) patch.get("notification")).get("endpoint");
    assertEquals(List.of(FakePlatform.otherReceiverInfo()), endpoint.get("receiverInfo"));
    assertEquals("https://hook.stadt-x.de/n", endpoint.get("uri"));
  }

  @Test
  void patchWithoutNotificationFails() {
    assertThrows(IllegalStateException.class, () -> Subscriptions.pausePatch(Map.of("id", "x")));
  }

  @Test
  void activeUnlessInactiveOrPaused() {
    assertTrue(Subscriptions.isActive(Map.of()));
    assertTrue(Subscriptions.isActive(Map.of("isActive", true, "status", "active")));
    assertFalse(Subscriptions.isActive(Map.of("isActive", false)));
    assertFalse(Subscriptions.isActive(Map.of("status", "paused")));
  }

  @Test
  void masksTheOwnerOfASubscriptionId() {
    String ds = "6f1c2a3e-0000-4000-8000-000000000001";
    assertEquals(
        "urn:ngsi-ld:Subscription:" + ds + ":11111111***:local-1",
        Subscriptions.masked(
            "urn:ngsi-ld:Subscription:" + ds + ":11111111-0000-4000-8000-000000000001:local-1"));
    assertEquals(
        "urn:ngsi-ld:Subscription:" + ds + ":anonymous:x",
        Subscriptions.masked("urn:ngsi-ld:Subscription:" + ds + ":anonymous:x"));
    assertEquals("urn:ngsi***", Subscriptions.masked("urn:ngsi-ld:Subscription:legacy"));
    assertEquals("***", Subscriptions.masked(null));
  }

  @Test
  void expiresAtOrBeforeNow() {
    assertTrue(Subscriptions.expired(Map.of("expiresAt", "2026-10-15T12:00:00Z"), NOW));
    assertTrue(Subscriptions.expired(Map.of("expiresAt", "2026-10-15T13:59:59+02:00"), NOW));
    assertFalse(Subscriptions.expired(Map.of("expiresAt", "2026-10-15T12:00:00.001Z"), NOW));
    assertFalse(Subscriptions.expired(Map.of("expiresAt", "tomorrow"), NOW));
    assertFalse(Subscriptions.expired(Map.of(), NOW));
  }
}
