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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.ngsild.AuthzClient.DatasetState;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuthzClientTest {

  private static Map<String, Object> body(Object subscriptionsEnabled) {
    Map<String, Object> body = new HashMap<>();
    body.put("poolId", "p");
    body.put("openDataAccess", true);
    body.put("status", "AVAILABLE");
    if (subscriptionsEnabled != null) {
      body.put("subscriptionsEnabled", subscriptionsEnabled);
    }
    return body;
  }

  @Test
  void readsSubscriptionsEnabled() {
    assertEquals(new DatasetState("p", true, true, true), DatasetState.from(body(true)));
    assertEquals(Boolean.FALSE, DatasetState.from(body(false)).subscriptionsEnabled());
  }

  /** An absent or malformed flag is unknown (null), so that RECONCILE deletes nothing on it. */
  @Test
  void aFlagIsUnknownWhenAbsentOrNotABoolean() {
    DatasetState absent = DatasetState.from(body(null));

    assertNull(absent.subscriptionsEnabled());
    assertTrue(absent.released(), "the other fields stay readable");
    assertNull(DatasetState.from(body("true")).subscriptionsEnabled());
    assertNull(DatasetState.from(Map.of("status", "AVAILABLE")).openData());
  }
}
