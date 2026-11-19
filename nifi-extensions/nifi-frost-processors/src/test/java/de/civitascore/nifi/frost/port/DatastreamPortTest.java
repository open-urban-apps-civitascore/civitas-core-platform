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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DatastreamPortTest {

  /** The main case of the port: an existing Datastream and its new measurements. */
  private static final String REFERENCES =
      """
      {
        "properties": {"reference": "temperature", "thingReference": "sensor-1"},
        "Observations": [{"phenomenonTime": "2026-09-18T07:00:00Z", "result": "18"}]
      }
      """;

  /** Changes some fields of an existing Datastream and its Sensor, but cannot create one. */
  private static final String UPDATE =
      """
      {
        "description": "Air temperature at 2 m",
        "properties": {"reference": "temperature", "thingReference": "sensor-1"},
        "Sensor": {"name": "Thermometer v2"}
      }
      """;

  private static final String CREATABLE =
      """
      {
        "name": "Temperature",
        "description": "Air temperature",
        "observationType": "http://www.opengis.net/def/observationType/OGC-OM/2.0/OM_Measurement",
        "unitOfMeasurement": {"name": "degree Celsius", "symbol": "Cel", "definition": "ucum:Cel"},
        "properties": {"reference": "temperature", "thingReference": "sensor-1"},
        "Sensor": {
          "name": "Thermometer", "description": "Thermometer",
          "encodingType": "text/plain", "metadata": "device-1"
        },
        "ObservedProperty": {
          "name": "Temperature", "definition": "temperature", "description": "Air temperature"
        },
        "Observations": [{"phenomenonTime": "2026-09-18T07:00:00Z", "result": "18"}]
      }
      """;

  @Test
  void plan_withOnlyTheReferences_looksUpTheDatastreamAndAppendsTheMeasurements() {
    BatchDocuments.assertMatches(
        "datastream-references-port.json", BatchDocuments.of(SinkPort.DATASTREAM, REFERENCES));
  }

  @Test
  void plan_withAnIncompleteCreateSet_updatesButDoesNotCreate() {
    BatchDocuments.assertMatches(
        "datastream-update-port.json", BatchDocuments.of(SinkPort.DATASTREAM, UPDATE));
  }

  @Test
  void plan_withACompleteCreateSet_createsTheDatastreamWhenItIsMissing() {
    BatchDocuments.assertMatches(
        "datastream-create-port.json", BatchDocuments.of(SinkPort.DATASTREAM, CREATABLE));
  }

  @Test
  void plan_withOnlyTheReferences_sendsNoUpdateAndNoThingLookup() {
    // The Datastream lookup filters by the Thing reference and the project, and the record changes
    // nothing on the Datastream. Every further request would cost FROST a round trip per record.
    JsonNode requests = BatchDocuments.of(SinkPort.DATASTREAM, REFERENCES).get("requests");

    for (JsonNode request : requests) {
      assertFalse("patch".equals(request.path("method").asText()), request.toString());
      assertFalse(request.path("id").asText().equals("r0-thing"), request.toString());
    }
  }

  @Test
  void plan_withACompleteCreateSet_looksUpTheThingOnlyWhenTheDatastreamIsMissing() {
    JsonNode requests = BatchDocuments.of(SinkPort.DATASTREAM, CREATABLE).get("requests");

    assertEquals("r0-ds", requests.get(0).get("id").asText());
    assertEquals("r0-thing", requests.get(1).get("id").asText());
    assertEquals("not $r0-ds", requests.get(1).get("if").asText());
  }

  @Test
  void plan_withOnlyTheReferences_needsAnExistingDatastream() {
    RecordPlan plan = new RecordPlan(0);
    new DatastreamPort().plan(BatchDocuments.parse(REFERENCES), plan, BatchDocuments.PROJECT_ID);

    assertEquals(SubRequestRole.PARENT_LOOKUP, plan.requests().get(0).role());
    assertTrue(plan.requests().get(0).missReason().contains("Sensor.name"));
    assertFalse(plan.entitiesRequiringWrite().contains(StaEntities.DATASTREAM));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\"name\": \"Temperature\"",
        "\"symbol\": \"Cel\"",
        "\"metadata\": \"device-1\"",
        "\"description\": \"Thermometer\"",
        "\"definition\": \"temperature\""
      })
  void plan_withOneBlankCreateField_doesNotCreateADatastream(String field) {
    String record =
        CREATABLE.replaceFirst(field, field.substring(0, field.indexOf(':')) + ": \" \"");
    RecordPlan plan = new RecordPlan(0);

    new DatastreamPort().plan(BatchDocuments.parse(record), plan, BatchDocuments.PROJECT_ID);

    assertEquals(SubRequestRole.PARENT_LOOKUP, plan.requests().get(0).role(), record);
    for (JsonNode request : BatchDocuments.of(SinkPort.DATASTREAM, record).get("requests")) {
      assertFalse("Datastreams".equals(request.path("url").asText()), request.toString());
    }
  }

  @Test
  void plan_withAMissingSensorMetadata_namesTheFieldInTheReason() {
    String record = CREATABLE.replace(", \"metadata\": \"device-1\"", "");
    RecordPlan plan = new RecordPlan(0);

    new DatastreamPort().plan(BatchDocuments.parse(record), plan, BatchDocuments.PROJECT_ID);

    assertEquals(
        "Datastream does not exist; creation requires: Sensor.metadata",
        plan.requests().get(0).missReason());
  }

  @Test
  void plan_withAFeatureOfInterestInTheMeasurement_assignsItToTheProject() {
    String record =
        REFERENCES.replace(
            "\"result\": \"18\"",
            "\"result\": \"18\", \"FeatureOfInterest\": {\"name\": \"site\"}");
    JsonNode requests = BatchDocuments.of(SinkPort.DATASTREAM, record).get("requests");
    JsonNode observation = requests.get(requests.size() - 1);

    assertEquals("post", observation.path("method").asText());
    assertEquals(5, observation.at("/body/FeatureOfInterest/Projects/0/@iot.id").asLong());
    // A measurement with its own feature needs no Location of the Thing.
    assertEquals("$r0-ds", observation.get("if").asText());
  }

  @Test
  void plan_withANullFeatureOfInterest_removesItAndWaitsForThePositionOfTheThing() {
    // FROST refuses a null member, but derives a feature when the member is absent.
    String record =
        REFERENCES.replace("\"result\": \"18\"", "\"result\": \"18\", \"FeatureOfInterest\": null");
    JsonNode requests = BatchDocuments.of(SinkPort.DATASTREAM, record).get("requests");
    JsonNode observation = requests.get(requests.size() - 1);

    assertFalse(observation.get("body").has("FeatureOfInterest"), observation.toString());
    assertEquals("$r0-obs0-loc", observation.get("if").asText());
  }
}
