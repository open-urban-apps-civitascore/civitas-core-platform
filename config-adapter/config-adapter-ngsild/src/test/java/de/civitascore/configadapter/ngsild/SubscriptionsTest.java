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

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SubscriptionsTest {

  private static final Instant NOW = Instant.parse("2026-10-15T12:00:00Z");

  @Test
  void masksTheOwnerOfASubscriptionId() {
    assertEquals(
        "urn:ngsi-ld:Subscription:11111111***:local-1",
        Subscriptions.masked(
            "urn:ngsi-ld:Subscription:11111111-0000-4000-8000-000000000001:local-1"));
    assertEquals(
        "urn:ngsi-ld:Subscription:anonymous:x",
        Subscriptions.masked("urn:ngsi-ld:Subscription:anonymous:x"));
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
