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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import org.apache.nifi.reporting.InitializationException;
import org.apache.nifi.util.MockFlowFile;
import org.apache.nifi.util.TestRunner;
import org.apache.nifi.util.TestRunners;
import org.apache.nifi.web.client.provider.service.StandardWebClientServiceProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The input forms of the sink: flat records, records in the style of the Smart Data Models with
 * {@code type} and {@code @context} (R-10), and ready NGSI-LD entities in normalized or concise
 * form (AC-58, Q19). All forms get the same checks as a write through the API (R-39): closed world,
 * own entity type, own {@code @context} only, values against the Data structure.
 */
class PutNgsiLdEntityInputFormTest {

  private static final String WEB_CLIENT = "web-client";
  private static final String DATASET_ID = "5f0c2a8e-3b1d-4c6e-9a7f-0d2e4b6c8a10";
  private static final String OTHER_DATASET_ID = "9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a";
  private static final String PREFIX = "urn:ngsi-ld:";
  private static final String CONTEXT_ID =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0:"
          + "ParkingSpot";
  private static final String CONTEXT = "http://portal-backend:8080/v1/contexts/" + CONTEXT_ID;
  private static final String PUBLIC_CONTEXT =
      "https://api.stadt-x.de/v1/datasets/"
          + DATASET_ID
          + "/parking/ngsi-ld/v1/jsonldContexts/"
          + CONTEXT_ID;
  private static final String CORE_CONTEXT =
      "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld";
  private static final String TYPES =
      "{\"status\":\"Property\",\"occupancy\":\"Property\",\"refParkingSite\":\"Relationship\","
          + "\"location\":\"GeoProperty\",\"name\":\"LanguageProperty\","
          + "\"details\":\"Property\"}";
  private static final String SCHEMAS =
      "{\"status\":{\"type\":\"string\",\"enum\":[\"free\",\"occupied\"]},"
          + "\"occupancy\":{\"type\":\"number\",\"minimum\":0,\"maximum\":1},"
          + "\"details\":{\"type\":\"object\"}}";

  // ---------------------------------------------------------------------------------------------
  // AC-58: ready NGSI-LD entities
  // ---------------------------------------------------------------------------------------------

  @Test
  void aReadyEntityInNormalizedFormGetsTheDatasetInItsIdAndTheOwnContext()
      throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"urn:ngsi-ld:ParkingSpot:42\",\"type\":\"ParkingSpot\","
                + "\"status\":{\"type\":\"Property\",\"value\":\"free\","
                + "\"observedAt\":\"2026-10-15T23:50:47.120Z\"},"
                + "\"occupancy\":{\"type\":\"Property\",\"value\":0.5,\"unitCode\":\"P1\"},"
                + "\"refParkingSite\":{\"type\":\"Relationship\","
                + "\"object\":\"urn:ngsi-ld:ParkingSite:1\"},"
                + "\"location\":{\"type\":\"GeoProperty\","
                + "\"value\":{\"type\":\"Point\",\"coordinates\":[7.1,51.2]}},"
                + "\"name\":{\"type\":\"LanguageProperty\",\"languageMap\":{\"de\":\"Platz\"}},"
                + "\"@context\":\""
                + PUBLIC_CONTEXT
                + "\"}");

    assertEquals(PREFIX + "ParkingSpot:42", entity.get("id").asText());
    assertEquals("ParkingSpot", entity.get("type").asText());
    assertEquals(CONTEXT, entity.get("@context").asText());
    assertEquals("free", entity.at("/status/value").asText());
    // D4: the own observedAt stays as it is; nothing is converted.
    assertEquals("2026-10-15T23:50:47.120Z", entity.at("/status/observedAt").asText());
    assertEquals("P1", entity.at("/occupancy/unitCode").asText());
    assertEquals(PREFIX + "ParkingSite:1", entity.at("/refParkingSite/object").asText());
    assertEquals("Point", entity.at("/location/value/type").asText());
    assertEquals("Platz", entity.at("/name/languageMap/de").asText());
  }

  @Test
  void aReadyEntityInConciseFormIsWrittenInNormalizedForm() throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"urn:ngsi-ld:ParkingSpot:42\",\"type\":\"ParkingSpot\","
                + "\"status\":{\"value\":\"free\"},"
                + "\"refParkingSite\":{\"object\":\"urn:ngsi-ld:ParkingSite:1\"},"
                + "\"location\":{\"type\":\"Point\",\"coordinates\":[7.1,51.2]},"
                + "\"name\":{\"languageMap\":{\"de\":\"Platz\"}}}");

    assertEquals("Property", entity.at("/status/type").asText());
    assertEquals("free", entity.at("/status/value").asText());
    assertEquals("Relationship", entity.at("/refParkingSite/type").asText());
    assertEquals(PREFIX + "ParkingSite:1", entity.at("/refParkingSite/object").asText());
    assertEquals("GeoProperty", entity.at("/location/type").asText());
    assertEquals("Point", entity.at("/location/value/type").asText());
    assertEquals("LanguageProperty", entity.at("/name/type").asText());
    assertEquals(CONTEXT, entity.get("@context").asText());
  }

  @Test
  void aReadyEntityWithoutContextGetsTheOwnContext() throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"urn:ngsi-ld:ParkingSpot:42\",\"type\":\"ParkingSpot\","
                + "\"status\":{\"type\":\"Property\",\"value\":\"free\"}}");

    assertEquals(CONTEXT, entity.get("@context").asText());
  }

  @Test
  void aReadyEntityWithTheInternalOrTheCoreContextIsAccepted() throws InitializationException {
    for (String context :
        new String[] {
          "\"" + CONTEXT + "\"",
          "[\"" + PUBLIC_CONTEXT + "\",\"" + CORE_CONTEXT + "\"]",
          "[\"" + CONTEXT + "\"]"
        }) {
      JsonNode entity =
          stored(
              "{\"id\":\"42\",\"type\":\"ParkingSpot\",\"status\":\"free\",\"@context\":"
                  + context
                  + "}");
      assertEquals(CONTEXT, entity.get("@context").asText(), context);
    }
  }

  @Test
  void aReadyEntityWithAnInstanceListIsWrittenWithEachInstance() throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"42\",\"type\":\"ParkingSpot\",\"status\":["
                + "{\"type\":\"Property\",\"value\":\"free\"},"
                + "{\"type\":\"Property\",\"value\":\"occupied\","
                + "\"datasetId\":\"urn:ngsi-ld:Dataset:camera\"}]}");

    assertTrue(entity.get("status").isArray());
    assertEquals("occupied", entity.at("/status/1/value").asText());
    assertEquals("urn:ngsi-ld:Dataset:camera", entity.at("/status/1/datasetId").asText());
  }

  @Test
  void anInvalidValueInAnInstanceListGoesToFailure() throws InitializationException {
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"status\":["
            + "{\"type\":\"Property\",\"value\":\"free\"},"
            + "{\"type\":\"Property\",\"value\":\"closed\",\"datasetId\":\"urn:x\"}]}",
        "the value of the attribute 'status' is not valid: the value is not one of"
            + " [\"free\",\"occupied\"]");
  }

  @Test
  void aReadyEntityOfAnotherTypeGoesToFailure() throws InitializationException {
    assertRejected(
        "{\"id\":\"urn:ngsi-ld:EVChargingStation:1\",\"type\":\"EVChargingStation\"}",
        "the entity type 'EVChargingStation' is not the entity type 'ParkingSpot' of this Data"
            + " storage");
    assertRejected(
        "{\"id\":\"1\",\"type\":[\"ParkingSpot\",\"EVChargingStation\"]}",
        "the entity type 'EVChargingStation' is not the entity type 'ParkingSpot' of this Data"
            + " storage");
    assertRejected(
        "{\"id\":\"1\",\"type\":{\"value\":\"ParkingSpot\"}}",
        "the entity type must be a string or a list of strings");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\"https://example.org/context.jsonld\"",
        "\"https://api.stadt-x.de/v1/datasets/"
            + OTHER_DATASET_ID
            + "/parking/ngsi-ld/v1/jsonldContexts/"
            + CONTEXT_ID
            + "\"",
        "\"https://api.stadt-x.de/v1/datasets/"
            + DATASET_ID
            + "/Parking_API/ngsi-ld/v1/jsonldContexts/"
            + CONTEXT_ID
            + "\"",
        "\"" + CONTEXT + "x\"",
        "[\"" + CONTEXT + "\",\"https://example.org/context.jsonld\"]"
      })
  void aReadyEntityWithAnotherContextGoesToFailure(String context) throws InitializationException {
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"@context\":" + context + "}",
        "the @context is not a context of this Data storage");
  }

  @Test
  void anInlineContextGoesToFailure() throws InitializationException {
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"@context\":{\"status\":\"https://x/status\"}}",
        "the @context must be a URL or a list of URLs");
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"@context\":[]}",
        "the @context must be a URL or a list of URLs");
  }

  @Test
  void aReadyEntityWithInvalidValuesGoesToFailure() throws InitializationException {
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"status\":{\"type\":\"Property\","
            + "\"value\":\"closed\"}}",
        "the value of the attribute 'status' is not valid: the value is not one of"
            + " [\"free\",\"occupied\"]");
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"status\":{\"type\":\"Relationship\","
            + "\"object\":\"urn:x\"}}",
        "the attribute 'status' must be a Property");
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"status\":{\"type\":\"Property\"}}",
        "the attribute 'status' has no value");
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"humidity\":{\"type\":\"Property\","
            + "\"value\":3}}",
        "the field 'humidity' is not an attribute");
  }

  /** Closed world: an attribute of the Data structure has no members that it does not define. */
  @Test
  void aSubAttributeOrASystemMemberGoesToFailure() throws InitializationException {
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"status\":{\"type\":\"Property\","
            + "\"value\":\"free\",\"reliability\":{\"type\":\"Property\",\"value\":0.9}}}",
        "the attribute 'status' has the member 'reliability', which the Data structure does not"
            + " define");
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"status\":{\"type\":\"Property\","
            + "\"value\":\"free\",\"createdAt\":\"2026-10-15T23:50:47Z\"}}",
        "the attribute 'status' has the member 'createdAt', which the Data structure does not"
            + " define");
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"createdAt\":\"2026-10-15T23:50:47Z\"}",
        "the field 'createdAt' is not an attribute");
  }

  /** D4: the own observedAt of a ready entity must be a date-time. */
  @Test
  void anObservedAtThatIsNoDateTimeGoesToFailure() throws InitializationException {
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"status\":{\"type\":\"Property\","
            + "\"value\":\"free\",\"observedAt\":\"yesterday\"}}",
        "the observedAt of the attribute 'status' is not a UTC date-time"
            + " (YYYY-MM-DDThh:mm:ss[.ssssss]Z)");
  }

  /** The same key rule as the API: only compact terms, no JSON-LD keywords in values. */
  @Test
  void aKeyThatIsNoCompactTermGoesToFailure() throws InitializationException {
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"details\":{\"https://x/y\":1}}",
        "the key 'https://x/y' is not allowed (only compact terms)");
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"details\":{\"@id\":\"urn:x\"}}",
        "the key '@id' is not allowed (only compact terms)");
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"details\":{\"ngsi-ld:x\":1}}",
        "the key 'ngsi-ld:x' is not allowed (only compact terms)");
  }

  @Test
  void aNoneLanguageInALanguageMapIsAllowed() throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"name\":{\"type\":\"LanguageProperty\","
                + "\"languageMap\":{\"@none\":\"Platz\"}}}");

    assertEquals("Platz", entity.at("/name/languageMap/@none").asText());
  }

  // ---------------------------------------------------------------------------------------------
  // R-10: flat records in the style of the Smart Data Models
  // ---------------------------------------------------------------------------------------------

  @Test
  void aFlatRecordWithTheOwnTypeAndContextIsStored() throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"42\",\"type\":\"ParkingSpot\",\"@context\":[\""
                + PUBLIC_CONTEXT
                + "\"],\"status\":\"free\",\"occupancy\":0.5}");

    assertEquals(PREFIX + "ParkingSpot:42", entity.get("id").asText());
    assertEquals("free", entity.at("/status/value").asText());
    assertEquals(CONTEXT, entity.get("@context").asText());
  }

  @Test
  void aFlatRecordWithAnotherTypeGoesToFailure() throws InitializationException {
    assertRejected(
        "{\"id\":\"42\",\"type\":\"OffStreetParking\",\"status\":\"free\"}",
        "the entity type 'OffStreetParking' is not the entity type 'ParkingSpot' of this Data"
            + " storage");
  }

  @Test
  void aScopeIsPassedOn() throws InitializationException {
    JsonNode entity = stored("{\"id\":\"42\",\"type\":\"ParkingSpot\",\"scope\":\"/Stadt/Nord\"}");

    assertEquals("/Stadt/Nord", entity.get("scope").asText());
    assertRejected(
        "{\"id\":\"1\",\"type\":\"ParkingSpot\",\"scope\":3}",
        "scope must be a string or a list of strings");
  }

  // ---------------------------------------------------------------------------------------------
  // R-26: characters that clients do not encode in a path
  // ---------------------------------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"a/b", "a?b", "a#b", "a%20b", "a[1]"})
  void anIdWithACharacterThatAPathNeedsEncodedGoesToFailure(String local)
      throws InitializationException {
    assertRejected(
        "{\"id\":\"" + local + "\",\"type\":\"ParkingSpot\"}",
        "the field 'id' is not a valid entity id: it has one of the characters / ? # % [ ],"
            + " which are not allowed");
    assertRejected(
        "{\"id\":\"1\",\"refParkingSite\":\"" + local + "\"}",
        "the field 'refParkingSite' is not a valid entity id: it has one of the characters / ?"
            + " # % [ ], which are not allowed");
  }

  // ---------------------------------------------------------------------------------------------
  // Helpers
  // ---------------------------------------------------------------------------------------------

  /** Upserts one record against a broker that accepts it and returns the entity it received. */
  private static JsonNode stored(String record) throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.enqueue(record.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.SUCCESS, 1);
      return broker.requests().get(0).body().get(0);
    }
  }

  /**
   * Sends the record together with a valid record and checks that only the first one goes to
   * failure with the message, and that the valid record is still stored (AC-6).
   */
  private static void assertRejected(String record, String message) throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "2");
      runner.enqueue(record.getBytes(StandardCharsets.UTF_8));
      runner.enqueue("{\"id\":\"valid\",\"status\":\"free\"}".getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertTransferCount(PutNgsiLdEntity.FAILURE, 1);
      runner.assertTransferCount(PutNgsiLdEntity.SUCCESS, 1);
      MockFlowFile failed = runner.getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE).get(0);
      failed.assertContentEquals(record);
      failed.assertAttributeEquals(PutNgsiLdEntity.ERROR_MESSAGE, message);
      assertEquals(1, broker.requests().get(0).body().size());
      JsonNode stored = broker.requests().get(0).body().get(0);
      assertEquals(PREFIX + "ParkingSpot:valid", stored.get("id").asText());
      assertFalse(stored.has("humidity"));
    }
  }

  private static TestRunner runner(String brokerUrl) throws InitializationException {
    TestRunner runner = TestRunners.newTestRunner(PutNgsiLdEntity.class);
    StandardWebClientServiceProvider webClient = new StandardWebClientServiceProvider();
    runner.addControllerService(WEB_CLIENT, webClient);
    runner.enableControllerService(webClient);

    runner.setProperty(PutNgsiLdEntity.WEB_CLIENT_SERVICE, WEB_CLIENT);
    runner.setProperty(PutNgsiLdEntity.BROKER_URL, brokerUrl);
    runner.setProperty(PutNgsiLdEntity.DATASET_ID, DATASET_ID);
    runner.setProperty(PutNgsiLdEntity.ENTITY_TYPE, "ParkingSpot");
    runner.setProperty(PutNgsiLdEntity.ENTITY_ID_FIELD, "id");
    runner.setProperty(PutNgsiLdEntity.CONTEXT_URL, CONTEXT);
    runner.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, TYPES);
    runner.setProperty(PutNgsiLdEntity.VALUE_SCHEMAS, SCHEMAS);
    return runner;
  }
}
