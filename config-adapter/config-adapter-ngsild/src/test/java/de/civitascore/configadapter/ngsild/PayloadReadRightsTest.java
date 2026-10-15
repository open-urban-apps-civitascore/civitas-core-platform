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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PayloadReadRightsTest {

  private static final String DS = "6f1c2a3e-0000-4000-8000-000000000001";
  private static final String POOL = "aa000000-0000-4000-8000-000000000001";

  private static Map<String, Object> context(String scopeType, String scopeId, String permission) {
    Map<String, Object> assignment = new HashMap<>();
    assignment.put("scopeType", scopeType);
    assignment.put("scopeId", scopeId);
    assignment.put("permissions", List.of("DATASET_READ", permission));
    return Map.of("groups", List.of(Map.of("assignments", List.of(assignment))));
  }

  @Test
  void allowsPlatformUnscopedDatasetAndDataPoolScope() {
    String read = PayloadReadRights.PERMISSION;
    assertTrue(PayloadReadRights.granted(context("TENANT", null, read), DS, POOL));
    assertTrue(PayloadReadRights.granted(context(null, null, read), DS, POOL));
    assertTrue(PayloadReadRights.granted(context("DATASET", DS.toUpperCase(), read), DS, POOL));
    assertTrue(PayloadReadRights.granted(context("DATAPOOL", POOL, read), DS, POOL));
  }

  @Test
  void blocksOtherScopesOtherPermissionsAndMalformedContexts() {
    String read = PayloadReadRights.PERMISSION;
    String other = "6f1c2a3e-0000-4000-8000-000000000002";
    assertFalse(PayloadReadRights.granted(context("DATASET", other, read), DS, POOL));
    assertFalse(PayloadReadRights.granted(context("DATAPOOL", other, read), DS, POOL));
    assertFalse(PayloadReadRights.granted(context("DATAPOOL", POOL, read), DS, null));
    assertFalse(PayloadReadRights.granted(context("DATASOURCE", DS, read), DS, POOL));
    assertFalse(
        PayloadReadRights.granted(context("DATASET", DS, "DATASET_PAYLOAD_CREATE"), DS, POOL));
    assertFalse(PayloadReadRights.granted(context("DATASET", null, read), DS, POOL));
    assertFalse(PayloadReadRights.granted(Map.of("groups", "x"), DS, POOL));
    assertFalse(PayloadReadRights.granted(Map.of(), DS, POOL));
  }
}
