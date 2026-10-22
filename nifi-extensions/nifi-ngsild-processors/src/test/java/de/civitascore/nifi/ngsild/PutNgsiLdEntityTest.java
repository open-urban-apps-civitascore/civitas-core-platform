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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.nifi.reporting.InitializationException;
import org.apache.nifi.util.MockFlowFile;
import org.apache.nifi.util.TestRunner;
import org.apache.nifi.util.TestRunners;
import org.apache.nifi.web.client.provider.service.StandardWebClientServiceProvider;
import org.junit.jupiter.api.Test;

class PutNgsiLdEntityTest {

  private static final String WEB_CLIENT = "web-client";
  private static final String DATASET_ID = "5f0c2a8e-3b1d-4c6e-9a7f-0d2e4b6c8a10";
  private static final String OTHER_DATASET_ID = "9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a";
  private static final String PREFIX = "urn:ngsi-ld:" + DATASET_ID + ":";
  private static final String CONTEXT = "http://portal/contexts/ds-1/v1.jsonld";
  private static final String TYPES =
      "{\"temperature\":\"Property\",\"refStation\":\"Relationship\","
          + "\"location\":\"GeoProperty\",\"name\":\"LanguageProperty\"}";

  private static final String SENSOR_A =
      "{\"sensorId\":\"urn:ngsi-ld:Sensor:A\",\"temperature\":21.5,"
          + "\"refStation\":\"urn:ngsi-ld:Station:1\","
          + "\"location\":\"{\\\"type\\\":\\\"Point\\\",\\\"coordinates\\\":[7.1,51.2]}\","
          + "\"name\":{\"de\":\"Fühler\"},\"time\":\"2026-10-13T10:00:00Z\",\"note\":null}";
  private static final String SENSOR_B =
      "{\"sensorId\":\"urn:ngsi-ld:Sensor:B\",\"temperature\":19}";

  private static final String SCHEMA_TYPES =
      "{\"temperature\":\"Property\",\"status\":\"Property\",\"code\":\"Property\","
          + "\"since\":\"Property\",\"levels\":\"Property\",\"meta\":\"Property\","
          + "\"refStation\":\"Relationship\",\"location\":\"GeoProperty\"}";
  private static final String SCHEMAS =
      "{\"temperature\":{\"type\":\"number\",\"minimum\":-50,\"maximum\":60},"
          + "\"status\":{\"type\":\"string\",\"enum\":[\"free\",\"occupied\"]},"
          + "\"code\":{\"type\":\"string\",\"minLength\":2,\"maxLength\":4,"
          + "\"pattern\":\"^[A-Z]+$\"},"
          + "\"since\":{\"type\":\"string\",\"format\":\"date-time\"},"
          + "\"levels\":{\"type\":\"array\",\"items\":{\"type\":\"integer\"}},"
          + "\"meta\":{\"type\":\"object\",\"required\":[\"source\"],"
          + "\"properties\":{\"source\":{\"type\":\"string\"}},"
          + "\"additionalProperties\":false},"
          + "\"refStation\":{\"type\":\"string\"},"
          + "\"location\":{\"type\":\"object\",\"required\":[\"type\"]}}";
  private static final String VALID_RECORD =
      "{\"sensorId\":\"A\",\"temperature\":21.5,\"status\":\"free\",\"code\":\"AB\","
          + "\"since\":\"2026-10-13T10:00:00Z\",\"levels\":[1,2.0],"
          + "\"meta\":{\"source\":\"x\"},\"refStation\":\"1\","
          + "\"location\":{\"type\":\"Point\",\"coordinates\":[7.1,51.2]}}";

  @Test
  void validate_withUnknownAttributeType_isInvalid() throws InitializationException {
    TestRunner runner = runner("http://localhost:9090");
    runner.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, "{\"temperature\":\"Number\"}");
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, "[\"temperature\"]");
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, TYPES);
    runner.assertValid();
  }

  @Test
  void validate_withDatasetIdThatIsNoLowerCaseUuid_isInvalid() throws InitializationException {
    TestRunner runner = runner("http://localhost:9090");
    runner.assertValid();

    runner.setProperty(PutNgsiLdEntity.DATASET_ID, "ds-1");
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.DATASET_ID, DATASET_ID.toUpperCase(Locale.ROOT));
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.DATASET_ID, DATASET_ID + ":x");
    runner.assertNotValid();
  }

  @Test
  void onTrigger_mapsTheRecordIntoANormalizedEntity() throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.OBSERVED_AT_FIELD, "time");
      runner.setProperty(
          PutNgsiLdEntity.ATTRIBUTE_TYPES, TYPES.replace("}", ",\"note\":\"Property\"}"));
      runner.enqueue(SENSOR_A.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.SUCCESS, 1);
      BrokerEndpoint.Request request = broker.requests().get(0);
      assertEquals("options=update", request.query());
      assertEquals("application/ld+json", request.contentType());
      assertNull(request.tenant());

      JsonNode entity = request.body().get(0);
      assertEquals(PREFIX + "Sensor:A", entity.get("id").asText());
      assertEquals("Sensor", entity.get("type").asText());
      assertEquals(CONTEXT, entity.get("@context").asText());
      assertEquals("Property", entity.at("/temperature/type").asText());
      assertEquals(21.5, entity.at("/temperature/value").asDouble());
      assertEquals("2026-10-13T10:00:00Z", entity.at("/temperature/observedAt").asText());
      assertEquals(PREFIX + "Station:1", entity.at("/refStation/object").asText());
      assertEquals("Point", entity.at("/location/value/type").asText());
      assertEquals("Fühler", entity.at("/name/languageMap/de").asText());
      // The id and the time field are not attributes; a null field is skipped.
      assertFalse(entity.has("sensorId"));
      assertFalse(entity.has("time"));
      assertFalse(entity.has("note"));
    }
  }

  @Test
  void onTrigger_withAPlainKey_buildsAnNgsiLdUrnInTheDataset() throws InitializationException {
    JsonNode entity = upsertedEntity("{\"sensorId\":7,\"refStation\":\"1\"}");

    assertEquals(PREFIX + "Sensor:7", entity.get("id").asText());
    assertEquals(PREFIX + "Station:1", entity.at("/refStation/object").asText());
  }

  @Test
  void onTrigger_withAKeyThatIsNoUrn_prefixesTheWholeKey() throws InitializationException {
    JsonNode entity = upsertedEntity("{\"sensorId\":\"urn:x:7\",\"refStation\":\"a:b\"}");

    assertEquals(PREFIX + "Sensor:urn:x:7", entity.get("id").asText());
    assertEquals(PREFIX + "Station:a:b", entity.at("/refStation/object").asText());
  }

  @Test
  void onTrigger_withAnIdOfTheDataset_keepsIt() throws InitializationException {
    JsonNode entity =
        upsertedEntity(
            "{\"sensorId\":\"" + PREFIX + "Sensor:A\",\"refStation\":\"" + PREFIX + "Station:1\"}");

    assertEquals(PREFIX + "Sensor:A", entity.get("id").asText());
    assertEquals(PREFIX + "Station:1", entity.at("/refStation/object").asText());
  }

  @Test
  void onTrigger_withAnIdOfAnotherDataset_putsItIntoThisDataset() throws InitializationException {
    String other = "urn:ngsi-ld:" + OTHER_DATASET_ID + ":";
    JsonNode entity =
        upsertedEntity(
            "{\"sensorId\":\"" + other + "Sensor:A\",\"refStation\":\"" + other + "Station:1\"}");

    // Inside this Dataset, with the type as type part of the ID (G-3).
    assertEquals(PREFIX + "Sensor:" + other + "Sensor:A", entity.get("id").asText());
    assertEquals(
        PREFIX + "Station:" + other + "Station:1", entity.at("/refStation/object").asText());
  }

  @Test
  void onTrigger_withAUrnOfAnotherType_keepsTheEntityTypeAsTypePart()
      throws InitializationException {
    JsonNode entity = upsertedEntity("{\"sensorId\":\"urn:ngsi-ld:Device:A\"}");

    assertEquals(PREFIX + "Sensor:urn:ngsi-ld:Device:A", entity.get("id").asText());
  }

  @Test
  void onTrigger_withAnIdOfTheDatasetWithAnotherTypePart_keepsTheEntityTypeAsTypePart()
      throws InitializationException {
    JsonNode entity =
        upsertedEntity(
            "{\"sensorId\":\"" + PREFIX + "Other:1\",\"refStation\":\"" + PREFIX + "Sensor:2\"}");

    // H-3: the own prefix is stripped and rule 3 applies to the rest.
    assertEquals(PREFIX + "Sensor:Other:1", entity.get("id").asText());
    assertEquals(PREFIX + "Station:Sensor:2", entity.at("/refStation/object").asText());
  }

  @Test
  void onTrigger_withAnIdOfTheDatasetWithoutLocalPart_keepsTheEntityTypeAsTypePart()
      throws InitializationException {
    JsonNode entity =
        upsertedEntity(
            "{\"sensorId\":\"" + PREFIX + "Sensor\",\"refStation\":\"" + PREFIX + "Station:\"}");

    assertEquals(PREFIX + "Sensor:Sensor", entity.get("id").asText());
    assertEquals(PREFIX + "Station:Station:", entity.at("/refStation/object").asText());
  }

  @Test
  void onTrigger_withAUrnOfTheTypeWithoutLocalPart_prefixesTheWholeValue()
      throws InitializationException {
    JsonNode entity = upsertedEntity("{\"sensorId\":\"urn:ngsi-ld:Sensor:\"}");

    assertEquals(PREFIX + "Sensor:urn:ngsi-ld:Sensor:", entity.get("id").asText());
  }

  @Test
  void onTrigger_withOnlyTheDatasetPrefix_routesOnlyThatRecordToFailure()
      throws InitializationException {
    assertIdRejected(
        "{\"sensorId\":\"" + PREFIX + "\"}",
        "the field 'sensorId' is not a valid entity id: nothing follows the Dataset prefix");
    assertIdRejected(
        "{\"sensorId\":\"A\",\"refStation\":\"" + PREFIX + "\"}",
        "the field 'refStation' is not a valid entity id: nothing follows the Dataset prefix");
  }

  @Test
  void onTrigger_withWhitespaceOrNoUriCharacterInAnId_routesOnlyThatRecordToFailure()
      throws InitializationException {
    String noUri =
        "' is not a valid entity id: it has whitespace or a character not allowed in a URI";
    assertIdRejected("{\"sensorId\":\"A 1\"}", "the field 'sensorId" + noUri);
    assertIdRejected("{\"sensorId\":\"A\\t\"}", "the field 'sensorId" + noUri);
    assertIdRejected("{\"sensorId\":\"A<1>\"}", "the field 'sensorId" + noUri);
    assertIdRejected("{\"sensorId\":\"Fühler\"}", "the field 'sensorId" + noUri);
    assertIdRejected(
        "{\"sensorId\":\"A\",\"refStation\":\"1 2\"}", "the field 'refStation" + noUri);
    assertIdRejected(
        "{\"sensorId\":\"A\",\"refStation\":\"\"}", "the field 'refStation' holds no entity id");
  }

  @Test
  void onTrigger_withARelationshipNameWithoutRef_usesTheNameAsTargetType()
      throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, "{\"Station\":\"Relationship\"}");
      runner.enqueue("{\"sensorId\":\"A\",\"Station\":\"1\"}".getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.SUCCESS, 1);
      assertEquals(
          PREFIX + "Station:1",
          broker.requests().get(0).body().get(0).at("/Station/object").asText());
    }
  }

  @Test
  void onTrigger_withARelationshipThatIsNoId_routesToFailure() throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.enqueue(
          "{\"sensorId\":\"A\",\"refStation\":[\"1\",\"2\"]}".getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.FAILURE, 1);
      runner
          .getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE)
          .get(0)
          .assertAttributeEquals(
              PutNgsiLdEntity.ERROR_MESSAGE, "the field 'refStation' holds no entity id");
      assertTrue(broker.requests().isEmpty());
    }
  }

  @Test
  void onTrigger_withAnUnknownField_routesOnlyThatRecordToFailure() throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(204, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "2");
      runner.enqueue("{\"sensorId\":\"urn:x\",\"humidity\":3}".getBytes(StandardCharsets.UTF_8));
      runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertTransferCount(PutNgsiLdEntity.SUCCESS, 1);
      runner.assertTransferCount(PutNgsiLdEntity.FAILURE, 1);
      runner
          .getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE)
          .get(0)
          .assertAttributeEquals(
              PutNgsiLdEntity.ERROR_MESSAGE, "the field 'humidity' is not an attribute");
      assertEquals(1, broker.requests().size());
      assertEquals(1, broker.requests().get(0).body().size());
    }
  }

  @Test
  void onTrigger_withMultiStatus_routesEachRecordByItsEntityId() throws InitializationException {
    String answer =
        "{\"success\":[\""
            + PREFIX
            + "Sensor:B\"],\"errors\":[{\"entityId\":\""
            + PREFIX
            + "Sensor:A\","
            + "\"error\":{\"type\":\"https://uri.etsi.org/ngsi-ld/errors/BadRequestData\","
            + "\"title\":\"Bad request\",\"detail\":\"temperature is invalid\"}}]}";
    try (BrokerEndpoint broker = BrokerEndpoint.answering(207, answer)) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "2");
      runner.setProperty(PutNgsiLdEntity.OBSERVED_AT_FIELD, "time");
      runner.enqueue(SENSOR_A.getBytes(StandardCharsets.UTF_8));
      runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));
      runner.setProperty(
          PutNgsiLdEntity.ATTRIBUTE_TYPES, TYPES.replace("}", ",\"note\":\"Property\"}"));

      runner.run();

      runner.assertTransferCount(PutNgsiLdEntity.SUCCESS, 1);
      runner.assertTransferCount(PutNgsiLdEntity.FAILURE, 1);
      runner
          .getFlowFilesForRelationship(PutNgsiLdEntity.SUCCESS)
          .get(0)
          .assertContentEquals(SENSOR_B);
      MockFlowFile failed = runner.getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE).get(0);
      failed.assertContentEquals(SENSOR_A);
      failed.assertAttributeEquals(PutNgsiLdEntity.ERROR_MESSAGE, "temperature is invalid");
    }
  }

  /** R-9: a 207 without a body that names the result is no success. */
  @Test
  void onTrigger_withMultiStatusWithoutAReadableBody_routesToRetry()
      throws InitializationException {
    for (String answer : new String[] {"", "<html>proxy error</html>", "{\"other\":1}"}) {
      try (BrokerEndpoint broker = BrokerEndpoint.answering(207, answer)) {
        TestRunner runner = runner(broker.baseUrl());
        runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

        runner.run();

        runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.RETRY, 1);
        runner
            .getFlowFilesForRelationship(PutNgsiLdEntity.RETRY)
            .get(0)
            .assertAttributeEquals(
                PutNgsiLdEntity.ERROR_MESSAGE,
                "the broker answered with status 207 but did not name the result of this entity");
      }
    }
  }

  /** R-9: an entity that a 207 names neither as success nor as error is no success. */
  @Test
  void onTrigger_withMultiStatusThatDoesNotNameAnEntity_routesThatRecordToRetry()
      throws InitializationException {
    String answer = "{\"success\":[\"" + PREFIX + "Sensor:B\"],\"errors\":[]}";
    try (BrokerEndpoint broker = BrokerEndpoint.answering(207, answer)) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "2");
      runner.setProperty(
          PutNgsiLdEntity.ATTRIBUTE_TYPES, TYPES.replace("}", ",\"note\":\"Property\"}"));
      runner.setProperty(PutNgsiLdEntity.OBSERVED_AT_FIELD, "time");
      runner.enqueue(SENSOR_A.getBytes(StandardCharsets.UTF_8));
      runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertTransferCount(PutNgsiLdEntity.SUCCESS, 1);
      runner.assertTransferCount(PutNgsiLdEntity.RETRY, 1);
      runner
          .getFlowFilesForRelationship(PutNgsiLdEntity.RETRY)
          .get(0)
          .assertContentEquals(SENSOR_A);
    }
  }

  /** R-25: a transient error of one entity in a 207 is retried, not dropped. */
  @Test
  void onTrigger_withMultiStatusWithATransientError_routesThatRecordToRetry()
      throws InitializationException {
    String answer =
        "{\"success\":[],\"errors\":["
            + "{\"entityId\":\""
            + PREFIX
            + "Sensor:A\",\"error\":{\"type\":\"https://uri.etsi.org/ngsi-ld/errors/InternalError\","
            + "\"title\":\"Internal error\"}},"
            + "{\"entityId\":\""
            + PREFIX
            + "Sensor:B\",\"error\":{\"type\":\"https://uri.etsi.org/ngsi-ld/errors/BadRequestData\","
            + "\"status\":400,\"detail\":\"bad\"}},"
            + "{\"entityId\":\""
            + PREFIX
            + "Sensor:C\",\"error\":{\"status\":503,\"title\":\"busy\"}}]}";
    try (BrokerEndpoint broker = BrokerEndpoint.answering(207, answer)) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "3");
      runner.enqueue("{\"sensorId\":\"A\"}".getBytes(StandardCharsets.UTF_8));
      runner.enqueue("{\"sensorId\":\"B\"}".getBytes(StandardCharsets.UTF_8));
      runner.enqueue("{\"sensorId\":\"C\"}".getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertTransferCount(PutNgsiLdEntity.RETRY, 2);
      runner.assertTransferCount(PutNgsiLdEntity.FAILURE, 1);
      runner
          .getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE)
          .get(0)
          .assertAttributeEquals(PutNgsiLdEntity.ERROR_MESSAGE, "bad");
      for (MockFlowFile retried : runner.getFlowFilesForRelationship(PutNgsiLdEntity.RETRY)) {
        retried.assertAttributeEquals(PutNgsiLdEntity.RETRY_COUNT, "1");
      }
    }
  }

  /**
   * R-24: a 4xx that names no problem of the data (wrong broker URL, a gateway that refuses the
   * client) is retried and does not drop the batch at once.
   */
  @Test
  void onTrigger_whenTheBrokerOrAGatewayRefusesTheClient_routesToRetry()
      throws InitializationException {
    for (int status : new int[] {401, 403, 404, 405, 415}) {
      try (BrokerEndpoint broker = BrokerEndpoint.answering(status, "")) {
        TestRunner runner = runner(broker.baseUrl());
        runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

        runner.run();

        runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.RETRY, 1);
      }
    }
  }

  @Test
  void onTrigger_whenTheBrokerRejectsTheData_routesToFailure() throws InitializationException {
    for (int status : new int[] {400, 413, 422}) {
      try (BrokerEndpoint broker = BrokerEndpoint.answering(status, "")) {
        TestRunner runner = runner(broker.baseUrl());
        runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

        runner.run();

        runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.FAILURE, 1);
      }
    }
  }

  /**
   * R-11: two records with the same entity ID do not go into one request. They go in two requests
   * in their order, so the later record wins, as with two single writes.
   */
  @Test
  void onTrigger_withTheSameEntityIdTwice_sendsTwoRequestsInOrder() throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "3");
      runner.enqueue("{\"sensorId\":\"A\",\"temperature\":1}".getBytes(StandardCharsets.UTF_8));
      runner.enqueue("{\"sensorId\":\"B\",\"temperature\":2}".getBytes(StandardCharsets.UTF_8));
      runner.enqueue("{\"sensorId\":\"A\",\"temperature\":3}".getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.SUCCESS, 3);
      List<BrokerEndpoint.Request> requests = broker.requests();
      assertEquals(2, requests.size());
      assertEquals(2, requests.get(0).body().size());
      assertEquals(1, requests.get(0).body().get(0).at("/temperature/value").asInt());
      assertEquals(PREFIX + "Sensor:B", requests.get(0).body().get(1).get("id").asText());
      assertEquals(1, requests.get(1).body().size());
      assertEquals(3, requests.get(1).body().get(0).at("/temperature/value").asInt());
    }
  }

  /** R-27: the processor reads at most a limited answer; a larger answer is not read. */
  @Test
  void onTrigger_withAnAnswerAboveTheLimit_doesNotReadIt() throws InitializationException {
    String answer =
        "{\"success\":[\""
            + PREFIX
            + "Sensor:B\"],\"pad\":\""
            + "x".repeat(NgsiLdClient.MAX_ANSWER_BYTES)
            + "\"}";
    try (BrokerEndpoint broker = BrokerEndpoint.answering(207, answer)) {
      TestRunner runner = runner(broker.baseUrl());
      runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.RETRY, 1);
    }
  }

  @Test
  void onTrigger_whenTheBrokerRejectsTheRequest_routesToFailure() throws InitializationException {
    try (BrokerEndpoint broker =
        BrokerEndpoint.answering(400, "{\"title\":\"Bad request\",\"detail\":\"no @context\"}")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.FAILURE, 1);
      runner
          .getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE)
          .get(0)
          .assertAttributeEquals(PutNgsiLdEntity.ERROR_MESSAGE, "no @context");
    }
  }

  @Test
  void onTrigger_whenTheBrokerFails_routesToRetry() throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(503, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.RETRY, 1);
      MockFlowFile retried = runner.getFlowFilesForRelationship(PutNgsiLdEntity.RETRY).get(0);
      assertTrue(retried.isPenalized());
      retried.assertAttributeEquals(
          PutNgsiLdEntity.ERROR_MESSAGE, "the broker answered with status 503");
    }
  }

  @Test
  void onTrigger_whenTheRequestDoesNotComplete_routesToRetry() throws InitializationException {
    String baseUrl;
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      baseUrl = broker.baseUrl();
    }
    TestRunner runner = runner(baseUrl);
    runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

    runner.run();

    runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.RETRY, 1);
    assertTrue(
        runner
            .getFlowFilesForRelationship(PutNgsiLdEntity.RETRY)
            .get(0)
            .getAttribute(PutNgsiLdEntity.ERROR_MESSAGE)
            .startsWith("the upsert request did not complete"));
  }

  @Test
  void validate_withInvalidValueSchemasOrRequiredAttributes_isInvalid()
      throws InitializationException {
    TestRunner runner = schemaRunner("http://localhost:9090");
    runner.assertValid();

    runner.setProperty(PutNgsiLdEntity.VALUE_SCHEMAS, "{\"temperature\":");
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.VALUE_SCHEMAS, "[{\"type\":\"number\"}]");
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.VALUE_SCHEMAS, "{\"temperature\":\"number\"}");
    runner.assertNotValid();

    runner.setProperty(
        PutNgsiLdEntity.VALUE_SCHEMAS,
        "{\"meta\":{\"properties\":{\"code\":{\"pattern\":\"[a-\"}}}}");
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.VALUE_SCHEMAS, SCHEMAS);
    runner.setProperty(PutNgsiLdEntity.REQUIRED_ATTRIBUTES, "\"status\"");
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.REQUIRED_ATTRIBUTES, "[1]");
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.MAX_RETRIES, "-1");
    runner.setProperty(PutNgsiLdEntity.REQUIRED_ATTRIBUTES, "[\"status\"]");
    runner.assertNotValid();
  }

  @Test
  void onTrigger_withValuesThatMatchTheirSchemas_storesTheEntity() throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = schemaRunner(broker.baseUrl());
      runner.enqueue(VALID_RECORD.getBytes(StandardCharsets.UTF_8));
      runner.enqueue(
          "{\"sensorId\":\"B\",\"status\":\"occupied\",\"temperature\":60,\"code\":\"ABCD\"}"
              .getBytes(StandardCharsets.UTF_8));
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "2");

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.SUCCESS, 2);
      assertEquals(2, broker.requests().get(0).body().size());
    }
  }

  @Test
  void onTrigger_withAValueThatViolatesItsSchema_routesOnlyThatRecordToFailure()
      throws InitializationException {
    Map<String, String> rejected =
        Map.ofEntries(
            Map.entry(
                "\"temperature\":\"warm\"",
                "the value of the attribute 'temperature' is not valid:"
                    + " the value is not of type number"),
            Map.entry(
                "\"temperature\":-50.5",
                "the value of the attribute 'temperature' is not valid:"
                    + " the value is less than the minimum -50"),
            Map.entry(
                "\"temperature\":61",
                "the value of the attribute 'temperature' is not valid:"
                    + " the value is greater than the maximum 60"),
            Map.entry(
                "\"code\":\"A\"",
                "the value of the attribute 'code' is not valid:"
                    + " the value is shorter than 2 characters"),
            Map.entry(
                "\"code\":\"ABCDE\"",
                "the value of the attribute 'code' is not valid:"
                    + " the value is longer than 4 characters"),
            Map.entry(
                "\"code\":\"ab\"",
                "the value of the attribute 'code' is not valid:"
                    + " the value does not match the pattern ^[A-Z]+$"),
            Map.entry(
                "\"since\":\"yesterday\"",
                "the value of the attribute 'since' is not valid: the value is not a date-time"),
            Map.entry(
                "\"levels\":[1,2.5]",
                "the value of the attribute 'levels' is not valid:"
                    + " at /1: the value is not of type integer"),
            Map.entry(
                "\"meta\":{}",
                "the value of the attribute 'meta' is not valid: the member 'source' is missing"),
            Map.entry(
                "\"meta\":{\"source\":\"x\",\"other\":1}",
                "the value of the attribute 'meta' is not valid:"
                    + " at /other: no value is allowed"),
            Map.entry(
                "\"meta\":[]",
                "the value of the attribute 'meta' is not valid: the value is not of type object"),
            Map.entry(
                "\"levels\":{}",
                "the value of the attribute 'levels' is not valid:"
                    + " the value is not of type array"));
    for (Map.Entry<String, String> example : rejected.entrySet()) {
      assertRejected(
          "{\"sensorId\":\"A\",\"status\":\"free\"," + example.getKey() + "}", example.getValue());
    }
  }

  @Test
  void onTrigger_withAGeoPropertyThatIsNoGeoJsonGeometry_routesOnlyThatRecordToFailure()
      throws InitializationException {
    String message =
        "the field 'location' is not GeoJSON: it must be an object whose type is one of Point,"
            + " MultiPoint, LineString, MultiLineString, Polygon, MultiPolygon,"
            + " GeometryCollection";
    for (String location :
        new String[] {
          "{\"coordinates\":[7.1,51.2]}",
          "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\"}}",
          "{\"type\":\"point\",\"coordinates\":[7.1,51.2]}",
          "{\"type\":1}",
          "[]",
          "{}",
          "7.1",
          "\"{\\\"type\\\":\\\"Circle\\\"}\""
        }) {
      assertRejected(
          "{\"sensorId\":\"A\",\"status\":\"free\",\"location\":" + location + "}", message);
    }
  }

  @Test
  void onTrigger_withAGeoJsonGeometryOfEachType_storesTheEntity() throws InitializationException {
    for (String type :
        new String[] {
          "Point",
          "MultiPoint",
          "LineString",
          "MultiLineString",
          "Polygon",
          "MultiPolygon",
          "GeometryCollection"
        }) {
      JsonNode entity =
          upsertedEntity("{\"sensorId\":\"A\",\"location\":{\"type\":\"" + type + "\"}}");
      assertEquals(type, entity.at("/location/value/type").asText());
    }
  }

  @Test
  void onTrigger_withAPatternThatTakesTooLong_routesOnlyThatRecordToFailureInTime()
      throws InitializationException {
    // java.util.regex memoizes (a+)+$, so a pattern that still backtracks for hours is used here.
    String pattern = "(.*a){20}$";
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = schemaRunner(broker.baseUrl());
      runner.setProperty(
          PutNgsiLdEntity.VALUE_SCHEMAS,
          SCHEMAS.replace(
              "\"minLength\":2,\"maxLength\":4,\"pattern\":\"^[A-Z]+$\"",
              "\"pattern\":\"" + pattern + "\""));
      runner.setProperty(PutNgsiLdEntity.PATTERN_TIMEOUT, "50 ms");
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "2");
      String record = "{\"sensorId\":\"B\",\"status\":\"free\",\"meta\":{\"source\":\"x\"}}";
      String slow = "{\"sensorId\":\"A\",\"status\":\"free\",\"code\":\"" + "a".repeat(60) + "!\"}";
      runner.enqueue(slow.getBytes(StandardCharsets.UTF_8));
      runner.enqueue(record.getBytes(StandardCharsets.UTF_8));

      long start = System.nanoTime();
      runner.run();
      long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

      assertTrue(elapsedMillis < 5_000, "the run took " + elapsedMillis + " ms");
      runner.assertTransferCount(PutNgsiLdEntity.FAILURE, 1);
      runner.assertTransferCount(PutNgsiLdEntity.SUCCESS, 1);
      MockFlowFile failed = runner.getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE).get(0);
      failed.assertContentEquals(slow);
      failed.assertAttributeEquals(
          PutNgsiLdEntity.ERROR_MESSAGE,
          "the value of the attribute 'code' is not valid: the check against the pattern "
              + pattern
              + " took longer than the pattern timeout of 50 ms");
    }
  }

  @Test
  void onTrigger_withAPatternThatMatchesInTime_storesTheEntity() throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = schemaRunner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.PATTERN_TIMEOUT, "1 ms");
      runner.enqueue(
          "{\"sensorId\":\"A\",\"status\":\"free\",\"code\":\"ABCD\"}"
              .getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.SUCCESS, 1);
    }
  }

  @Test
  void validate_withPatternTimeoutOutOfRange_isInvalid() throws InitializationException {
    TestRunner runner = schemaRunner("http://localhost:9090");
    runner.setProperty(PutNgsiLdEntity.PATTERN_TIMEOUT, "0 ms");
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.PATTERN_TIMEOUT, "2 min");
    runner.assertNotValid();

    runner.setProperty(PutNgsiLdEntity.PATTERN_TIMEOUT, "100 ms");
    runner.assertValid();
  }

  @Test
  void onTrigger_withAValueOutsideTheEnum_routesOnlyThatRecordToFailure()
      throws InitializationException {
    assertRejected(
        "{\"sensorId\":\"A\",\"status\":\"broken\"}",
        "the value of the attribute 'status' is not valid:"
            + " the value is not one of [\"free\",\"occupied\"]");
  }

  @Test
  void onTrigger_withoutARequiredAttribute_routesOnlyThatRecordToFailure()
      throws InitializationException {
    assertRejected(
        "{\"sensorId\":\"A\",\"temperature\":20}", "the required attribute 'status' is missing");
    assertRejected(
        "{\"sensorId\":\"A\",\"status\":null}", "the required attribute 'status' is missing");
  }

  @Test
  void onTrigger_whenTheBrokerFails_countsTheRetries() throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(503, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "2");
      runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));
      runner.enqueue(
          SENSOR_B.getBytes(StandardCharsets.UTF_8), Map.of(PutNgsiLdEntity.RETRY_COUNT, "4"));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.RETRY, 2);
      runner
          .getFlowFilesForRelationship(PutNgsiLdEntity.RETRY)
          .get(0)
          .assertAttributeEquals(PutNgsiLdEntity.RETRY_COUNT, "1");
      runner
          .getFlowFilesForRelationship(PutNgsiLdEntity.RETRY)
          .get(1)
          .assertAttributeEquals(PutNgsiLdEntity.RETRY_COUNT, "5");
    }
  }

  @Test
  void onTrigger_whenTheBrokerFailsAfterMaxRetries_routesToFailure()
      throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(503, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.MAX_RETRIES, "2");
      runner.enqueue(
          SENSOR_B.getBytes(StandardCharsets.UTF_8), Map.of(PutNgsiLdEntity.RETRY_COUNT, "2"));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.FAILURE, 1);
      MockFlowFile failed = runner.getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE).get(0);
      assertFalse(failed.isPenalized());
      failed.assertAttributeEquals(
          PutNgsiLdEntity.ERROR_MESSAGE,
          "the broker answered with status 503 (gave up after 2 retries)");
    }
  }

  @Test
  void onTrigger_whenTheRequestDoesNotCompleteAndMaxRetriesIsZero_routesToFailure()
      throws InitializationException {
    String baseUrl;
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      baseUrl = broker.baseUrl();
    }
    TestRunner runner = runner(baseUrl);
    runner.setProperty(PutNgsiLdEntity.MAX_RETRIES, "0");
    runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

    runner.run();

    runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.FAILURE, 1);
    String message =
        runner
            .getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE)
            .get(0)
            .getAttribute(PutNgsiLdEntity.ERROR_MESSAGE);
    assertTrue(message.startsWith("the upsert request did not complete"));
    assertTrue(message.endsWith("(gave up after 0 retries)"));
  }

  /**
   * Sends the record together with a valid record and checks that only the first one goes to
   * failure with the message, and that the valid record is still stored.
   */
  private static void assertRejected(String record, String message) throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = schemaRunner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "2");
      runner.enqueue(record.getBytes(StandardCharsets.UTF_8));
      runner.enqueue(VALID_RECORD.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertTransferCount(PutNgsiLdEntity.FAILURE, 1);
      runner.assertTransferCount(PutNgsiLdEntity.SUCCESS, 1);
      MockFlowFile failed = runner.getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE).get(0);
      failed.assertContentEquals(record);
      failed.assertAttributeEquals(PutNgsiLdEntity.ERROR_MESSAGE, message);
      assertEquals(1, broker.requests().get(0).body().size());
      assertEquals(PREFIX + "Sensor:A", broker.requests().get(0).body().get(0).get("id").asText());
    }
  }

  /**
   * Sends the record together with a valid record and checks that only the first one goes to
   * failure with the message, and that the valid record is still stored.
   */
  private static void assertIdRejected(String record, String message)
      throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "2");
      runner.enqueue(record.getBytes(StandardCharsets.UTF_8));
      runner.enqueue(SENSOR_B.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertTransferCount(PutNgsiLdEntity.FAILURE, 1);
      runner.assertTransferCount(PutNgsiLdEntity.SUCCESS, 1);
      runner
          .getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE)
          .get(0)
          .assertAttributeEquals(PutNgsiLdEntity.ERROR_MESSAGE, message);
      assertEquals(1, broker.requests().get(0).body().size());
      assertEquals(PREFIX + "Sensor:B", broker.requests().get(0).body().get(0).get("id").asText());
    }
  }

  private static TestRunner schemaRunner(String brokerUrl) throws InitializationException {
    TestRunner runner = runner(brokerUrl);
    runner.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, SCHEMA_TYPES);
    runner.setProperty(PutNgsiLdEntity.VALUE_SCHEMAS, SCHEMAS);
    runner.setProperty(PutNgsiLdEntity.REQUIRED_ATTRIBUTES, "[\"status\"]");
    return runner;
  }

  /** Upserts one record against a broker that accepts it and returns the entity it received. */
  /**
   * AC-46: two Pipelines write parts of the same entity. Each upsert carries only the attributes of
   * its record and asks the broker to merge ({@code options=update}), so a record of one Pipeline
   * does not remove an attribute that only the other Pipeline writes.
   */
  @Test
  void onTrigger_twoPipelinesUpsertOnlyTheirAttributesWithMerge() throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner masterData = runner(broker.baseUrl());
      masterData.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, SCHEMA_TYPES);
      masterData.setProperty(PutNgsiLdEntity.VALUE_SCHEMAS, SCHEMAS);
      masterData.enqueue(
          "{\"sensorId\":\"A\",\"location\":{\"type\":\"Point\",\"coordinates\":[7.1,51.2]}}"
              .getBytes(StandardCharsets.UTF_8));
      TestRunner measurements = runner(broker.baseUrl());
      measurements.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, SCHEMA_TYPES);
      measurements.setProperty(PutNgsiLdEntity.VALUE_SCHEMAS, SCHEMAS);
      measurements.enqueue(
          "{\"sensorId\":\"A\",\"temperature\":21.5}".getBytes(StandardCharsets.UTF_8));

      masterData.run();
      measurements.run();

      masterData.assertAllFlowFilesTransferred(PutNgsiLdEntity.SUCCESS, 1);
      measurements.assertAllFlowFilesTransferred(PutNgsiLdEntity.SUCCESS, 1);
      List<BrokerEndpoint.Request> requests = broker.requests();
      assertEquals(2, requests.size());
      for (BrokerEndpoint.Request request : requests) {
        assertEquals("options=update", request.query(), "merge, not replace");
        assertEquals(PREFIX + "Sensor:A", request.body().get(0).get("id").asText());
      }
      JsonNode first = requests.get(0).body().get(0);
      assertTrue(first.has("location"));
      assertFalse(first.has("temperature"), "no attribute the record does not carry");
      JsonNode second = requests.get(1).body().get(0);
      assertTrue(second.has("temperature"));
      assertFalse(second.has("location"), "no attribute the record does not carry");
    }
  }

  private static JsonNode upsertedEntity(String record) throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.enqueue(record.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.SUCCESS, 1);
      assertNull(broker.requests().get(0).tenant());
      return broker.requests().get(0).body().get(0);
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
    runner.setProperty(PutNgsiLdEntity.ENTITY_TYPE, "Sensor");
    runner.setProperty(PutNgsiLdEntity.ENTITY_ID_FIELD, "sensorId");
    runner.setProperty(PutNgsiLdEntity.CONTEXT_URL, CONTEXT);
    runner.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, TYPES);
    return runner;
  }
}
