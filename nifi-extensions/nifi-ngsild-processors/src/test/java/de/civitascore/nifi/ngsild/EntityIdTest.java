/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.nifi.ngsild;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The entity ID of a record: a URN stays, any other local ID gets the entity type. */
class EntityIdTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String DATASET_ID = "5f0c2a8e-3b1d-4c6e-9a7f-0d2e4b6c8a10";
  private static final String CONTEXT = "http://contexts/" + DATASET_ID + "/urn:x:1.0.0:Stop";

  private static ObjectNode entity(String entityType, String localId, String target) {
    EntityMapper mapper =
        new EntityMapper(
            MAPPER,
            DATASET_ID,
            entityType,
            "id",
            CONTEXT,
            Map.of("refStopPlace", AttributeType.RELATIONSHIP),
            null,
            Map.of());
    ObjectNode record = MAPPER.createObjectNode().put("id", localId);
    if (target != null) {
      record.put("refStopPlace", target);
    }
    return mapper.toEntity(record);
  }

  @ParameterizedTest
  @CsvSource({
    "urn:ngsi-ld:Device:7, Device, urn:ngsi-ld:Device:7",
    "URN:example:stop:1, StopPlace, URN:example:stop:1",
    "de:08111:6115, StopPlace, urn:ngsi-ld:StopPlace:de:08111:6115",
    "de:08111:6115, Quay, urn:ngsi-ld:Quay:de:08111:6115",
    "sensor:7, Device, urn:ngsi-ld:Device:sensor:7",
    "7, Device, urn:ngsi-ld:Device:7",
  })
  void localIdGivesTheEntityId(String localId, String entityType, String entityId) {
    assertEquals(entityId, entity(entityType, localId, null).get("id").asText());
  }

  @ParameterizedTest
  @CsvSource({
    "de:08111:6115, urn:ngsi-ld:StopPlace:de:08111:6115",
    "urn:ngsi-ld:StopPlace:1, urn:ngsi-ld:StopPlace:1",
  })
  void linkTargetFollowsTheSameRule(String target, String object) {
    assertEquals(object, entity("Quay", "1", target).at("/refStopPlace/object").asText());
  }

  @ParameterizedTest
  @ValueSource(strings = {"https://example.org/stop/1", "a/b", "a?b", "a#b", "a%20b", "a[1]"})
  void anIdThatAPathCannotHoldIsRejected(String localId) {
    assertThrows(IllegalArgumentException.class, () -> entity("StopPlace", localId, null));
  }
}
