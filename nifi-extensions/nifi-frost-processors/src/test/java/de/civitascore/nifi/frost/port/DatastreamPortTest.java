/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.nifi.frost.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import de.civitascore.nifi.frost.batch.RecordPlan;
import de.civitascore.nifi.frost.batch.SubRequestRole;
import org.junit.jupiter.api.Test;

class DatastreamPortTest {

  private static final String REFERENCES =
      """
      {"properties":{"reference":"temperature","thingReference":"sensor-1"}}
      """;

  private static final String CREATABLE =
      """
      {
        "name":"Temperature","description":"Air temperature",
        "observationType":"http://www.opengis.net/def/observationType/OGC-OM/2.0/OM_Measurement",
        "unitOfMeasurement":{"name":"degree Celsius","symbol":"Cel","definition":"ucum:Cel"},
        "properties":{"reference":"temperature","thingReference":"sensor-1"},
        "Sensor":{"name":"Thermometer","description":"Thermometer","encodingType":"text/plain","metadata":"device-1"},
        "ObservedProperty":{"name":"Temperature","definition":"temperature","description":"Air temperature"}
      }
      """;

  @Test
  void referenceOnlyRequiresAnExistingDatastream() {
    JsonNode requests = BatchDocuments.of(SinkPort.DATASTREAM, REFERENCES).path("requests");
    assertEquals(3, requests.size());
    assertTrue(requests.get(1).path("url").asText().startsWith("Datastreams?"));
    assertFalse(requests.toString().contains("\"method\":\"post\""));
    RecordPlan plan = new RecordPlan(0);
    new DatastreamPort().plan(BatchDocuments.parse(REFERENCES), plan, BatchDocuments.PROJECT_ID);
    assertEquals(SubRequestRole.PARENT_LOOKUP, plan.requests().get(1).role());
    assertTrue(plan.requests().get(1).missReason().contains("Sensor.name"));
  }

  @Test
  void completeRecordCanCreateADatastream() {
    JsonNode requests = BatchDocuments.of(SinkPort.DATASTREAM, CREATABLE).path("requests");
    assertTrue(requests.toString().contains("\"method\":\"post\""));
    assertTrue(requests.toString().contains("\"if\":\"not $r0-ds\""));
  }

  @Test
  void incompleteSensorDoesNotCreateADatastream() {
    String record = CREATABLE.replace("\"metadata\":\"device-1\"", "\"metadata\":\" \"");
    RecordPlan plan = new RecordPlan(0);

    new DatastreamPort().plan(BatchDocuments.parse(record), plan, BatchDocuments.PROJECT_ID);

    assertEquals(SubRequestRole.PARENT_LOOKUP, plan.requests().get(1).role());
    assertTrue(plan.requests().get(1).missReason().contains("Sensor.metadata"));
    assertFalse(
        BatchDocuments.of(SinkPort.DATASTREAM, record).toString().contains("\"method\":\"post\""));
  }

  @Test
  void nestedLookupsPrecedeDatastreamCreate() {
    JsonNode requests = BatchDocuments.of(SinkPort.DATASTREAM, CREATABLE).path("requests");
    int createIndex = requests.size() - 1;

    assertEquals("post", requests.get(createIndex).path("method").asText());
    boolean foundNestedLookup = false;
    for (int index = 0; index < createIndex; index++) {
      if (requests.get(index).path("url").asText().contains("ObservedProperty")) {
        foundNestedLookup = true;
      }
    }
    assertTrue(foundNestedLookup);
  }

  @Test
  void observationFeatureOfInterestIsAssignedToProject() {
    String record =
        CREATABLE.replace(
            "\"ObservedProperty\":{",
            "\"Observations\":[{\"result\":\"18\",\"FeatureOfInterest\":{\"name\":\"site\"}}],\"ObservedProperty\":{");
    JsonNode requests = BatchDocuments.of(SinkPort.DATASTREAM, record).path("requests");
    JsonNode observation = requests.get(requests.size() - 1);

    assertEquals("post", observation.path("method").asText());
    assertFalse(observation.at("/body/FeatureOfInterest/Projects/0/@iot.id").isMissingNode());
  }
}
