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
import java.util.List;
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
    assertEquals(
        new DatasetState("p", true, true, true, null, null, null), DatasetState.from(body(true)));
    assertEquals(Boolean.FALSE, DatasetState.from(body(false)).subscriptionsEnabled());
  }

  @Test
  void readsTheSettingsOfTheNgsiLdApiAndTheSagaFlag() {
    Map<String, Object> body = body(true);
    body.put("ngsiLdSlug", "ngsi-ld");
    body.put("notificationAllowlist", List.of("https://*.stadt-x.de/"));
    body.put("sagaInFlight", true);

    DatasetState state = DatasetState.from(body);

    assertEquals("ngsi-ld", state.slug());
    assertEquals(List.of("https://*.stadt-x.de/"), state.notificationAllowlist());
    assertEquals(Boolean.TRUE, state.sagaInFlight());
  }

  /** An allowlist that is absent, null or holds something else than strings is unknown. */
  @Test
  void anAllowlistIsUnknownWhenAbsentOrMalformed() {
    Map<String, Object> malformed = body(true);
    malformed.put("notificationAllowlist", List.of("https://a.de/", 7));
    Map<String, Object> empty = body(true);
    empty.put("notificationAllowlist", List.of());

    assertNull(DatasetState.from(body(true)).notificationAllowlist());
    assertNull(DatasetState.from(malformed).notificationAllowlist());
    assertEquals(List.of(), DatasetState.from(empty).notificationAllowlist());
    assertNull(DatasetState.from(body(true)).sagaInFlight());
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
