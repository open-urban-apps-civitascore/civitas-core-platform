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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The adapters read the static name that CORE sends; they never derive it. */
class DatasetSchemaNamesTest {

  @Test
  void payloadGivesTheStaticNameEvenAfterARename() {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("datasetId", "5b3f7428-9004-4b76-becc-1538eb3b8388");
    payload.put("datasetName", "Renamed Readings");
    payload.put(DatasetSchemaNames.PAYLOAD_KEY, "temperature_readings_eb3b8388");

    assertEquals("temperature_readings_eb3b8388", DatasetSchemaNames.fromPayload(payload));
  }

  @Test
  void payloadWithoutStaticNameHasNoSchemaName() {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("datasetId", "5b3f7428-9004-4b76-becc-1538eb3b8388");
    payload.put("datasetName", "Temperature Readings");

    assertNull(DatasetSchemaNames.fromPayload(payload));
    assertNull(DatasetSchemaNames.fromPayload(Map.of(DatasetSchemaNames.PAYLOAD_KEY, " ")));
  }

  @Test
  void fromPayload_withNameThatCoreCannotGenerate_throws() {
    for (String name :
        new String[] {
          "readings",
          "Readings_eb3b8388",
          "readings_eb3b838",
          "readings_EB3B8388",
          "1readings_eb3b8388",
          "x.observations_scoped; DROP TABLE t_eb3b8388",
          "readings\"_eb3b8388",
          "a" + "b".repeat(54) + "_eb3b8388"
        }) {
      Map<String, Object> payload = Map.of(DatasetSchemaNames.PAYLOAD_KEY, name);
      assertThrows(
          IllegalArgumentException.class, () -> DatasetSchemaNames.fromPayload(payload), name);
    }
  }

  @Test
  void fromPayload_withLongestValidName_returnsName() {
    String name = "a" + "b".repeat(53) + "_eb3b8388";

    assertEquals(
        name, DatasetSchemaNames.fromPayload(Map.of(DatasetSchemaNames.PAYLOAD_KEY, name)));
  }
}
