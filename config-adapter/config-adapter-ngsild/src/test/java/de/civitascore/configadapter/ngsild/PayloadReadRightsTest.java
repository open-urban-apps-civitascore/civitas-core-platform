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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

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

  /** The cases the tests of the OPA policy check. */
  static Stream<Arguments> sharedCases() throws IOException {
    ObjectMapper mapper = new ObjectMapper();
    JsonNode cases =
        mapper.readTree(Path.of("../../authz/rego/cases/payload-read-cases.json").toFile());
    List<Arguments> arguments = new ArrayList<>();
    for (JsonNode c : cases.get("payload_read_cases")) {
      arguments.add(
          Arguments.of(
              c.get("name").asText(),
              mapper.convertValue(c.get("userContext"), Map.class),
              c.get("datasetId").asText(),
              c.get("poolId").isNull() ? null : c.get("poolId").asText(),
              c.get("allowed").asBoolean()));
    }
    return arguments.stream();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("sharedCases")
  void decidesLikeTheOpaPolicy(
      String name,
      Map<String, Object> userContext,
      String datasetId,
      String poolId,
      boolean allowed) {
    assertEquals(allowed, PayloadReadRights.granted(userContext, datasetId, poolId));
  }

  @Test
  void allowsPlatformUnscopedDatasetAndDataPoolScope() {
    String read = PayloadReadRights.PERMISSION;
    assertTrue(PayloadReadRights.granted(context("TENANT", null, read), DS, POOL));
    assertTrue(PayloadReadRights.granted(context(null, null, read), DS, POOL));
    assertTrue(PayloadReadRights.granted(context("DATASET", DS, read), DS, POOL));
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
