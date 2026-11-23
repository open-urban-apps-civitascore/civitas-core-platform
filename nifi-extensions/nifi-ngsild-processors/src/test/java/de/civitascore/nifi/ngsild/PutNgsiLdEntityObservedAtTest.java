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

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.nifi.reporting.InitializationException;
import org.apache.nifi.util.MockFlowFile;
import org.apache.nifi.util.TestRunner;
import org.apache.nifi.util.TestRunners;
import org.apache.nifi.web.client.provider.service.StandardWebClientServiceProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The time of observation of flat records: the Observed At Field gives observedAt in UTC. */
class PutNgsiLdEntityObservedAtTest {

  private static final String WEB_CLIENT = "web-client";
  private static final String DATASET_ID = "5f0c2a8e-3b1d-4c6e-9a7f-0d2e4b6c8a10";
  private static final String CONTEXT = "http://portal/contexts/ds-1/v1.jsonld";
  private static final String TYPES =
      "{\"dateObserved\":\"Property\",\"temperature\":\"Property\","
          + "\"refStation\":\"Relationship\",\"location\":\"GeoProperty\"}";
  private static final String SCHEMAS =
      "{\"dateObserved\":{\"type\":\"string\",\"format\":\"date-time\"},"
          + "\"temperature\":{\"type\":\"number\"}}";
  private static final String OTHER_RECORD = "{\"id\":\"B\",\"temperature\":19}";

  @Test
  void everyAttributeOfTheRecordGetsTheTimeOfObservation() throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"A\",\"dateObserved\":\"2026-10-15T23:50:47Z\",\"temperature\":12,"
                + "\"refStation\":\"urn:ngsi-ld:Station:1\","
                + "\"location\":{\"type\":\"Point\",\"coordinates\":[7.1,51.2]}}");

    for (String attribute : List.of("dateObserved", "temperature", "refStation", "location")) {
      assertEquals(
          "2026-10-15T23:50:47Z", entity.at("/" + attribute + "/observedAt").asText(), attribute);
    }
    assertEquals("2026-10-15T23:50:47Z", entity.at("/dateObserved/value").asText());
  }

  @Test
  void theTimeOfObservationIsInUtcAndTheFieldKeepsItsValue() throws InitializationException {
    JsonNode entity =
        stored("{\"id\":\"A\",\"dateObserved\":\"2026-10-15T23:50:47+02:00\",\"temperature\":12}");

    assertEquals("2026-10-15T21:50:47Z", entity.at("/temperature/observedAt").asText());
    assertEquals("2026-10-15T21:50:47Z", entity.at("/dateObserved/observedAt").asText());
    assertEquals("2026-10-15T23:50:47+02:00", entity.at("/dateObserved/value").asText());
  }

  @ParameterizedTest
  @CsvSource({
    "2026-10-15t23:50:47z, 2026-10-15T23:50:47Z",
    "2026-10-15T23:50Z, 2026-10-15T23:50:00Z",
    "2026-10-15T23:50:47.120+01:00, 2026-10-15T22:50:47.120Z",
    "2026-10-15T23:50:47-05:30:15, 2026-10-16T05:21:02Z",
    "2026-10-15T23:50:47.1234567+02:00, 2026-10-15T21:50:47.123456Z",
    "2026-10-15T23:50:47.123456789Z, 2026-10-15T23:50:47.123456Z",
    "0001-01-01T01:00:00+01:00, 0001-01-01T00:00:00Z",
    "9999-12-31T22:59:59-01:00, 9999-12-31T23:59:59Z"
  })
  void everyAcceptedFormOfDateTimeIsConvertedToUtc(String dateObserved, String observedAt)
      throws InitializationException {
    JsonNode entity =
        stored("{\"id\":\"A\",\"dateObserved\":\"" + dateObserved + "\",\"temperature\":12}");

    assertEquals(observedAt, entity.at("/temperature/observedAt").asText());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"\"yesterday\"", "\"2026-10-15T23:50:47\"", "\"2026-02-30T10:00Z\"", "12"})
  void aValueThatIsNoDateTimeSendsOnlyThatRecordToFailure(String dateObserved)
      throws InitializationException {
    assertOnlyThisRecordFails(dateObserved, "the field 'dateObserved' is not a date-time");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\"0000-06-01T12:00:00Z\"",
        "\"0001-01-01T00:30:00+01:00\"",
        "\"9999-12-31T23:00:00-01:00\"",
        "\"9999-12-31T23:59:59-01:00\""
      })
  void aDateTimeOutsideTheFourDigitYearsInUtcSendsOnlyThatRecordToFailure(String dateObserved)
      throws InitializationException {
    assertOnlyThisRecordFails(
        dateObserved, "the field 'dateObserved' is outside the years 0001 to 9999 in UTC");
  }

  private static void assertOnlyThisRecordFails(String dateObserved, String reason)
      throws InitializationException {
    String record = "{\"id\":\"A\",\"dateObserved\":" + dateObserved + ",\"temperature\":12}";
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.setProperty(PutNgsiLdEntity.RECORDS_PER_REQUEST, "2");
      runner.enqueue(record.getBytes(StandardCharsets.UTF_8));
      runner.enqueue(OTHER_RECORD.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertTransferCount(PutNgsiLdEntity.FAILURE, 1);
      runner.assertTransferCount(PutNgsiLdEntity.SUCCESS, 1);
      MockFlowFile failed = runner.getFlowFilesForRelationship(PutNgsiLdEntity.FAILURE).get(0);
      failed.assertContentEquals(record);
      failed.assertAttributeEquals(PutNgsiLdEntity.ERROR_MESSAGE, reason);
      assertEquals(1, broker.requests().get(0).body().size());
      assertEquals(
          "urn:ngsi-ld:Sensor:B", broker.requests().get(0).body().get(0).get("id").asText());
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"id\":\"A\",\"temperature\":12}",
        "{\"id\":\"A\",\"dateObserved\":null,\"temperature\":12}"
      })
  void aRecordWithoutTheFieldIsStoredWithoutTimeOfObservation(String record)
      throws InitializationException {
    JsonNode entity = stored(record);

    assertEquals(12, entity.at("/temperature/value").asInt());
    assertFalse(entity.get("temperature").has("observedAt"));
  }

  @Test
  void theValueOfAReadyFieldGivesTheTimeOfObservationOfTheFlatAttributes()
      throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"A\",\"dateObserved\":{\"type\":\"Property\","
                + "\"value\":\"2026-10-15T23:50:47+02:00\"},"
                + "\"temperature\":{\"type\":\"Property\",\"value\":12,"
                + "\"observedAt\":\"2026-10-15T21:00:00Z\"},"
                + "\"refStation\":\"urn:ngsi-ld:Station:1\"}");

    assertEquals("2026-10-15T21:50:47Z", entity.at("/refStation/observedAt").asText());
    assertFalse(entity.get("dateObserved").has("observedAt"));
    assertEquals("2026-10-15T21:00:00Z", entity.at("/temperature/observedAt").asText());
  }

  @Test
  void theValueOfAConciseFieldGivesTheTimeOfObservationOfTheFlatAttributes()
      throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"A\",\"dateObserved\":{\"value\":\"2026-10-15T23:50:47Z\"},"
                + "\"temperature\":12}");

    assertEquals("2026-10-15T23:50:47Z", entity.at("/temperature/observedAt").asText());
  }

  @Test
  void aReadyFieldWhoseValueIsNoDateTimeSendsOnlyThatRecordToFailure()
      throws InitializationException {
    assertOnlyThisRecordFails(
        "{\"type\":\"Property\",\"value\":\"yesterday\"}",
        "the field 'dateObserved' is not a date-time");
  }

  @Test
  void aFieldWithReadyInstancesGivesNoTimeOfObservation() throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"A\",\"dateObserved\":[{\"type\":\"Property\","
                + "\"value\":\"2026-10-15T23:50:47Z\",\"datasetId\":\"urn:ngsi-ld:Dataset:a\"}],"
                + "\"temperature\":12}");

    assertFalse(entity.get("temperature").has("observedAt"));
  }

  @Test
  void aReadyAttributeKeepsItsOwnTimeOfObservationBesideAFlatField()
      throws InitializationException {
    JsonNode entity =
        stored(
            "{\"id\":\"A\",\"dateObserved\":\"2026-10-15T23:50:47Z\","
                + "\"temperature\":{\"type\":\"Property\",\"value\":12,"
                + "\"observedAt\":\"2026-10-15T21:00:00Z\"},"
                + "\"refStation\":\"urn:ngsi-ld:Station:1\"}");

    assertEquals("2026-10-15T21:00:00Z", entity.at("/temperature/observedAt").asText());
    assertEquals("2026-10-15T23:50:47Z", entity.at("/refStation/observedAt").asText());
  }

  private static JsonNode stored(String record) throws InitializationException {
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl());
      runner.enqueue(record.getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(PutNgsiLdEntity.SUCCESS, 1);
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
    runner.setProperty(PutNgsiLdEntity.ENTITY_ID_FIELD, "id");
    runner.setProperty(PutNgsiLdEntity.CONTEXT_URL, CONTEXT);
    runner.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, TYPES);
    runner.setProperty(PutNgsiLdEntity.VALUE_SCHEMAS, SCHEMAS);
    runner.setProperty(PutNgsiLdEntity.OBSERVED_AT_FIELD, "dateObserved");
    return runner;
  }
}
