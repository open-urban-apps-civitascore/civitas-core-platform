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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class NgsiLdIdsTest {

  @Test
  void parseSubscriptionId() {
    Optional<NgsiLdIds.SubscriptionId> owned =
        NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription:user-1:abc:def");
    assertTrue(owned.isPresent());
    assertEquals("user-1", owned.get().owner());
    assertEquals("abc:def", owned.get().localId());
    assertFalse(owned.get().anonymous());

    assertTrue(
        NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription:anonymous:1")
            .orElseThrow()
            .anonymous());
  }

  @Test
  void parseRejectsOtherForms() {
    assertTrue(NgsiLdIds.parseSubscriptionId(null).isEmpty());
    assertTrue(NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription:abc").isEmpty());
    assertTrue(NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription::x").isEmpty());
    assertTrue(NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription:u:").isEmpty());
    assertTrue(NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Device:1").isEmpty());
  }
}
