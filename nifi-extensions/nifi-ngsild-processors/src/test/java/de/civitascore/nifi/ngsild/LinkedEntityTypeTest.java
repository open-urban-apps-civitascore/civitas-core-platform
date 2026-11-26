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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A link to an entity type with a Data storage in the Dataset carries its objectType. */
class LinkedEntityTypeTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String DATASET_ID = "5f0c2a8e-3b1d-4c6e-9a7f-0d2e4b6c8a10";
  private static final String BASE = "http://contexts/" + DATASET_ID + "/";
  private static final String OWN = BASE + "urn:x:1.0.0:Quay";
  private static final String STOP_PLACE = BASE + "urn:y:1.0.0:StopPlace";
  private static final String BENCH = BASE + "urn:z:1.0.0:Bench";

  private static JsonNode entity(Map<String, String> linked, String json) throws Exception {
    Map<String, AttributeType> types = new LinkedHashMap<>();
    types.put("refStopPlace", AttributeType.RELATIONSHIP);
    types.put("refQuay", AttributeType.RELATIONSHIP);
    types.put("refDevice", AttributeType.RELATIONSHIP);
    types.put("name", AttributeType.PROPERTY);
    EntityMapper mapper =
        new EntityMapper(MAPPER, DATASET_ID, "Quay", "id", OWN, types, null, linked);
    return mapper.toEntity(MAPPER.readTree(json));
  }

  @Test
  void aLinkToATypeOfTheDatasetGetsItsObjectTypeAndItsContextBeforeTheOwnContext()
      throws Exception {
    JsonNode entity =
        entity(
            Map.of("StopPlace", STOP_PLACE), "{\"id\":\"1\",\"refStopPlace\":\"de:08111:6115\"}");

    assertEquals("StopPlace", entity.at("/refStopPlace/objectType").asText());
    assertEquals("urn:ngsi-ld:StopPlace:de:08111:6115", entity.at("/refStopPlace/object").asText());
    assertEquals(MAPPER.createArrayNode().add(STOP_PLACE).add(OWN), entity.get("@context"));
  }

  @Test
  void aLinkToATypeWithoutDataStorageGetsNoObjectType() throws Exception {
    JsonNode entity = entity(Map.of(), "{\"id\":\"1\",\"refDevice\":\"7\"}");

    assertFalse(entity.get("refDevice").has("objectType"));
    assertEquals(OWN, entity.get("@context").asText());
  }

  @Test
  void aLinkToTheOwnTypeGetsTheObjectTypeAndNeedsOnlyTheOwnContext() throws Exception {
    JsonNode entity = entity(Map.of(), "{\"id\":\"1\",\"refQuay\":\"2\"}");

    assertEquals("Quay", entity.at("/refQuay/objectType").asText());
    assertEquals(OWN, entity.get("@context").asText());
  }

  @Test
  void anEntityNamesOnlyTheContextsOfTheTypesItLinks() throws Exception {
    Map<String, String> linked = new LinkedHashMap<>();
    linked.put("Bench", BENCH);
    linked.put("StopPlace", STOP_PLACE);

    JsonNode entity = entity(linked, "{\"id\":\"1\",\"name\":\"Gleis 1\"}");

    assertEquals(MAPPER.createArrayNode().add(STOP_PLACE).add(OWN), entity.get("@context"));
  }

  @Test
  void aReadyLinkMayNameTheObjectTypeThatThePipelineSets() throws Exception {
    JsonNode entity =
        entity(
            Map.of("StopPlace", STOP_PLACE),
            "{\"id\":\"1\",\"refStopPlace\":[{\"object\":\"urn:ngsi-ld:StopPlace:1\","
                + "\"objectType\":\"StopPlace\",\"datasetId\":\"urn:a\"},"
                + "{\"object\":\"urn:ngsi-ld:StopPlace:2\",\"datasetId\":\"urn:b\"}]}");

    for (JsonNode instance : entity.get("refStopPlace")) {
      assertEquals("StopPlace", instance.get("objectType").asText());
    }
  }

  @Test
  void aReadyLinkWithAnotherObjectTypeIsRejected() {
    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                entity(
                    Map.of("StopPlace", STOP_PLACE),
                    "{\"id\":\"1\",\"refStopPlace\":{\"object\":\"urn:ngsi-ld:Quay:1\","
                        + "\"objectType\":\"Quay\"}}"));
    assertTrue(e.getMessage().contains("must be 'StopPlace'"), e.getMessage());
  }

  @Test
  void aReadyLinkToATypeWithoutDataStorageCannotNameAnObjectType() {
    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                entity(
                    Map.of(),
                    "{\"id\":\"1\",\"refDevice\":{\"object\":\"urn:ngsi-ld:Device:1\","
                        + "\"objectType\":\"Device\"}}"));
    assertTrue(e.getMessage().contains("cannot have an objectType"), e.getMessage());
  }

  @Test
  void theLinkedContextsMustMapEntityTypesToUrls() {
    assertEquals(Map.of(), EntityMapper.linkedContexts(MAPPER, null));
    assertEquals(
        Map.of("StopPlace", STOP_PLACE),
        EntityMapper.linkedContexts(MAPPER, "{\"StopPlace\":\"" + STOP_PLACE + "\"}"));
    for (String json :
        new String[] {
          "[]",
          "{\"Stop Place\":\"http://c/1\"}",
          "{\"StopPlace\":1}",
          "{\"StopPlace\":\"c/1\"}",
          "{\"StopPlace\":\"http://\"}",
          "{\"StopPlace\":\"https://ctx host/x\"}",
          "{\"StopPlace\":\"ftp://c/1\"}"
        }) {
      assertThrows(
          IllegalArgumentException.class, () -> EntityMapper.linkedContexts(MAPPER, json), json);
    }
  }
}
