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
}
