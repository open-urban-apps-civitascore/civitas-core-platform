/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.model.dataset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.civitascore.configadapter.util.PayloadConverter;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Deserialization tests for Dataset, Datasource, and DataPipeline using the example CloudEvent. */
class DatasetSerializationTest {

  private ObjectMapper objectMapper;
  private Dataset dataset;

  @BeforeEach
  void setUp() throws Exception {
    objectMapper = new ObjectMapper();
    try (InputStream is = getClass().getResourceAsStream("/dataset-event.json")) {
      assertNotNull(is, "Test resource dataset-event.json not found on classpath");
      JsonNode root = objectMapper.readTree(is);
      JsonNode dataNode = root.get("data");
      assertNotNull(dataNode, "'data' field must be present in CloudEvent");
      dataset = objectMapper.treeToValue(dataNode, Dataset.class);
    }
  }

  @Test
  void shouldDeserializeDatasetFields() {
    assertEquals("b7c8b5d4-3d9c-4e3b-9a12-6b7c3f1d9e2a", dataset.id());
    assertEquals("Neustadt Traffic Counts 2025", dataset.name());
  }

  private static final String POSTGRESQL_SOURCE_URN =
      "urn:core:platform:civitas:datasource:common:c712b9ae-3e8d-8fc7-9a12-f0d5ba1c83b1:1.0.0";
  private static final String MQTT_SOURCE_URN =
      "urn:core:platform:civitas:datasource:common:1a5b119c-46af-85a3-920f-d68bb70a4b07:1.0.0";
  private static final String MAPPING_URN =
      "urn:core:dataset:neustadt:mapping:traffic:4af71165-ea38-8247-bc44-481a078a9b5e:1.0.0";
  private static final String ELEMENT_URN =
      "urn:core:dataset:neustadt:element:traffic:0396ceb8-b76a-8436-9bd5-85a9a13bd889:1.0.0";

  @Test
  void shouldDeserializeArtifactsKeyedByUrn() {
    assertEquals(5, dataset.artifacts().size());
    Map<String, Object> mapping = dataset.artifacts().get(MAPPING_URN);
    assertNotNull(mapping);
    assertEquals(ELEMENT_URN, mapping.get("source"));
    assertTrue(((Map<?, ?>) mapping.get("fields")).containsKey("$.name"));
  }

  @Test
  void absentArtifactsDeserializeAsEmptyMap() throws Exception {
    Dataset withoutArtifacts =
        objectMapper.readValue("{\"id\":\"d1\",\"name\":\"n\"}", Dataset.class);
    assertTrue(withoutArtifacts.artifacts().isEmpty());
  }

  @Test
  void shouldDeserializePostgresqlDatasource() {
    Datasource pg =
        PayloadConverter.fromValue(
            dataset.artifacts().get(POSTGRESQL_SOURCE_URN), Datasource.class);
    assertEquals("Neustadt Mobility DB", pg.getName());
    assertEquals("pg-mobility.neustadt.de", pg.getHost());
    assertEquals(5432, pg.getPort());

    // type-specific fields captured as additional properties
    assertEquals("sql", pg.getAdditionalProperties().get("connectionType"));
    assertEquals("mobility", pg.getAdditionalProperties().get("database"));
    assertEquals("public", pg.getAdditionalProperties().get("schema"));
    assertEquals("mobility_reader", pg.getAdditionalProperties().get("username"));
    assertEquals(true, pg.getAdditionalProperties().get("ssl"));
    assertEquals("require", pg.getAdditionalProperties().get("ssl_mode"));
    assertEquals(10, pg.getAdditionalProperties().get("connect_timeout_seconds"));
    assertEquals(ELEMENT_URN, pg.getAdditionalProperties().get("element"));

    // nested additional property
    @SuppressWarnings("unchecked")
    Map<String, Object> pool = (Map<String, Object>) pg.getAdditionalProperties().get("pool");
    assertNotNull(pool);
    assertEquals(1, pool.get("min"));
    assertEquals(10, pool.get("max"));
  }

  @Test
  void shouldDeserializeMqttDatasource() {
    Datasource mqtt =
        PayloadConverter.fromValue(dataset.artifacts().get(MQTT_SOURCE_URN), Datasource.class);
    assertEquals("Neustadt IoT MQTT Broker", mqtt.getName());
    assertEquals("iot-broker.neustadt.de", mqtt.getHost());
    assertEquals(8883, mqtt.getPort());

    // type-specific fields
    assertEquals("mqtt", mqtt.getAdditionalProperties().get("connectionType"));
    assertEquals(
        "mqtts://iot-broker.neustadt.de", mqtt.getAdditionalProperties().get("broker_url"));
    assertEquals("civitas-core-ingestion", mqtt.getAdditionalProperties().get("client_id"));
    assertEquals(1, mqtt.getAdditionalProperties().get("qos"));

    @SuppressWarnings("unchecked")
    List<String> topics = (List<String>) mqtt.getAdditionalProperties().get("topics");
    assertEquals(3, topics.size());
    assertEquals("neustadt/traffic/+/counts", topics.getFirst());

    @SuppressWarnings("unchecked")
    Map<String, Object> tls = (Map<String, Object>) mqtt.getAdditionalProperties().get("tls");
    assertNotNull(tls);
    assertEquals(true, tls.get("enabled"));

    @SuppressWarnings("unchecked")
    Map<String, Object> reconnect =
        (Map<String, Object>) mqtt.getAdditionalProperties().get("reconnect");
    assertNotNull(reconnect);
    assertEquals(20, reconnect.get("max_retries"));
  }

  @Test
  void shouldDeserializeTwoDataPipelines() {
    assertEquals(2, dataset.datapipelines().size());
  }

  @Test
  void shouldDeserializeAddPipeline() {
    DataPipeline addPipeline = dataset.datapipelines().getFirst();
    assertEquals("db-to-frost-01", addPipeline.id());
    assertEquals("1", addPipeline.version());
    assertEquals("ADD", addPipeline.action());
    assertNotNull(addPipeline.data());
    assertTrue(addPipeline.data().containsKey("input"));
    assertTrue(addPipeline.data().containsKey("pipeline"));
    assertTrue(addPipeline.data().containsKey("output"));
  }

  @Test
  void shouldDeserializeDeletePipeline() {
    DataPipeline deletePipeline = dataset.datapipelines().get(1);
    assertEquals("db-to-frost-02", deletePipeline.id());
    assertEquals("2", deletePipeline.version());
    assertEquals("DELETE", deletePipeline.action());
    assertNull(deletePipeline.data());
  }

  @Test
  void absentSourceAndSinkIdsDeserializeAsEmptyLists() {
    // Triggers published before the per-pipeline association existed omit the fields; the record
    // normalizes them so consumers never see null.
    DataPipeline pipeline = dataset.datapipelines().getFirst();
    assertEquals(List.of(), pipeline.dataSourceIds());
    assertEquals(List.of(), pipeline.dataSinkIds());
  }

  @Test
  void shouldDeserializeSourceAndSinkIds() throws Exception {
    DataPipeline pipeline =
        objectMapper.readValue(
            """
            {"id":"p1","version":"1","action":"ADD","data":{},
             "dataSourceIds":["urn:core:dataset:d:datasource:c:9787c3df-5325-8a02-8722-d44c626bed38:1.0.0"],
             "dataSinkIds":["urn:core:dataset:d:datasink:c:344d8798-87fe-8ff7-97ac-74c216a4b4e4:1.0.0",
                            "urn:core:dataset:d:datasink:c:dbcd8f42-2446-8c5b-9686-da1e0e6b2b46:1.0.0"]}
            """,
            DataPipeline.class);
    assertEquals(
        List.of("urn:core:dataset:d:datasource:c:9787c3df-5325-8a02-8722-d44c626bed38:1.0.0"),
        pipeline.dataSourceIds());
    assertEquals(
        List.of(
            "urn:core:dataset:d:datasink:c:344d8798-87fe-8ff7-97ac-74c216a4b4e4:1.0.0",
            "urn:core:dataset:d:datasink:c:dbcd8f42-2446-8c5b-9686-da1e0e6b2b46:1.0.0"),
        pipeline.dataSinkIds());
  }

  @Test
  void shouldDeserializeNamedApis() {
    assertNotNull(dataset.namedApis());
    assertEquals(2, dataset.namedApis().size());

    NamedApi traffic = dataset.namedApis().getFirst();
    assertEquals("traffic", traffic.slug());
    assertEquals(ApiStandards.STA, traffic.standard());
    assertEquals("1.1", traffic.version());

    // Second fixture entry exercises a non-STA standard and an absent (null) version.
    NamedApi boundaries = dataset.namedApis().get(1);
    assertEquals("boundaries", boundaries.slug());
    assertEquals(ApiStandards.OWS, boundaries.standard());
    assertNull(boundaries.version());
  }

  /**
   * Pins the forward-compat property documented on {@link NamedApi}: the record uses
   * {@code @JsonIgnoreProperties(ignoreUnknown = true)} so portal-backend can add fields (e.g. the
   * portal-backend-private {@code name} and {@code description}) without breaking config-adapter
   * deserialization.
   */
  @Test
  void shouldDeserializeNamedApiIgnoringUnknownFields() throws Exception {
    String json =
        """
        {
          "slug": "traffic",
          "standard": "STA",
          "version": "1.1",
          "name": "Traffic Sensor Readings",
          "description": "Live traffic counter readings from city sensors."
        }
        """;

    NamedApi api = objectMapper.readValue(json, NamedApi.class);

    assertEquals("traffic", api.slug());
    assertEquals(ApiStandards.STA, api.standard());
    assertEquals("1.1", api.version());
  }

  /** AC-55: a payload without the switch, or with null, keeps subscriptions off. */
  @Test
  void subscriptionsEnabledIsFalseWhenAbsentOrNull() throws Exception {
    NamedApi absent =
        objectMapper.readValue("{\"slug\":\"s\",\"standard\":\"NGSI_LD\"}", NamedApi.class);
    NamedApi explicitNull =
        objectMapper.readValue(
            "{\"slug\":\"s\",\"standard\":\"NGSI_LD\",\"subscriptionsEnabled\":null}",
            NamedApi.class);

    assertFalse(absent.subscriptionsEnabled());
    assertFalse(explicitNull.subscriptionsEnabled());
    assertFalse(dataset.namedApis().getFirst().subscriptionsEnabled(), "old fixture");
  }

  @Test
  void subscriptionsEnabledIsReadWhenTrue() throws Exception {
    NamedApi api =
        objectMapper.readValue(
            "{\"slug\":\"s\",\"standard\":\"NGSI_LD\",\"subscriptionsEnabled\":true}",
            NamedApi.class);

    assertTrue(api.subscriptionsEnabled());
    assertTrue(
        objectMapper
            .readTree(objectMapper.writeValueAsString(api))
            .get(NamedApi.SUBSCRIPTIONS_ENABLED)
            .asBoolean(),
        "the portal writes the same name");
  }

  @Test
  void subscriptionsEnabledOfARawEntryIsTrueOnlyForTheJsonValueTrue() {
    assertTrue(NamedApi.subscriptionsEnabled(Map.of("subscriptionsEnabled", true)));
    assertFalse(NamedApi.subscriptionsEnabled(Map.of("subscriptionsEnabled", "true")));
    assertFalse(NamedApi.subscriptionsEnabled(Map.of("subscriptionsEnabled", false)));
    assertFalse(NamedApi.subscriptionsEnabled(Map.of("slug", "s")));
  }

  /** AC-50: a payload without the switch, or with null, keeps data writes off. */
  @Test
  void writesEnabledIsFalseWhenAbsentOrNull() throws Exception {
    NamedApi absent =
        objectMapper.readValue("{\"slug\":\"s\",\"standard\":\"NGSI_LD\"}", NamedApi.class);
    NamedApi explicitNull =
        objectMapper.readValue(
            "{\"slug\":\"s\",\"standard\":\"NGSI_LD\",\"writesEnabled\":null}", NamedApi.class);

    assertFalse(absent.writesEnabled());
    assertFalse(explicitNull.writesEnabled());
    assertFalse(dataset.namedApis().getFirst().writesEnabled(), "old fixture");
  }

  /** AC-51: the switch is read when it is on, and it does not change "Enable subscriptions". */
  @Test
  void writesEnabledIsReadWhenTrue() throws Exception {
    NamedApi api =
        objectMapper.readValue(
            "{\"slug\":\"s\",\"standard\":\"NGSI_LD\",\"writesEnabled\":true}", NamedApi.class);

    assertTrue(api.writesEnabled());
    assertFalse(api.subscriptionsEnabled());
    assertTrue(
        objectMapper
            .readTree(objectMapper.writeValueAsString(api))
            .get(NamedApi.WRITES_ENABLED)
            .asBoolean(),
        "the portal writes the same name");
  }

  @Test
  void writesEnabledOfARawEntryIsTrueOnlyForTheJsonValueTrue() {
    assertTrue(NamedApi.writesEnabled(Map.of("writesEnabled", true)));
    assertFalse(NamedApi.writesEnabled(Map.of("writesEnabled", "true")));
    assertFalse(NamedApi.writesEnabled(Map.of("writesEnabled", false)));
    assertFalse(NamedApi.writesEnabled(Map.of("slug", "s")));
    assertFalse(NamedApi.writesEnabled(Map.of("subscriptionsEnabled", true)));
  }

  /**
   * R-49: a payload without the allowlist, or with null, has an empty allowlist (secure default).
   */
  @Test
  void notificationAllowlistIsEmptyWhenAbsentOrNull() throws Exception {
    NamedApi absent =
        objectMapper.readValue("{\"slug\":\"s\",\"standard\":\"NGSI_LD\"}", NamedApi.class);
    NamedApi explicitNull =
        objectMapper.readValue(
            "{\"slug\":\"s\",\"standard\":\"NGSI_LD\",\"notificationAllowlist\":null}",
            NamedApi.class);

    assertEquals(List.of(), absent.notificationAllowlist());
    assertEquals(List.of(), explicitNull.notificationAllowlist());
    assertEquals(List.of(), dataset.namedApis().getFirst().notificationAllowlist(), "old fixture");
  }

  /** R-49: the allowlist of the named API is read, with the name that the portal writes. */
  @Test
  void notificationAllowlistIsRead() throws Exception {
    NamedApi api =
        objectMapper.readValue(
            "{\"slug\":\"s\",\"standard\":\"NGSI_LD\","
                + "\"notificationAllowlist\":[\"https://*.stadt-x.de/\"]}",
            NamedApi.class);

    assertEquals(List.of("https://*.stadt-x.de/"), api.notificationAllowlist());
    assertEquals(
        "https://*.stadt-x.de/",
        objectMapper
            .readTree(objectMapper.writeValueAsString(api))
            .get(NamedApi.NOTIFICATION_ALLOWLIST)
            .get(0)
            .asText(),
        "the portal writes the same name");
  }

  @Test
  void notificationAllowlistOfARawEntryHasOnlyTheNonBlankStrings() {
    assertEquals(
        List.of("https://a.example.org/"),
        NamedApi.notificationAllowlist(
            Map.of(
                "notificationAllowlist",
                java.util.Arrays.asList("https://a.example.org/", 5, " ", null))));
    assertEquals(
        List.of(),
        NamedApi.notificationAllowlist(Map.of("notificationAllowlist", "https://a.example.org/")));
    assertEquals(List.of(), NamedApi.notificationAllowlist(Map.of("slug", "s")));
  }

  /**
   * #1309: {@code standard} is a String, so a value outside the current controlled vocabulary must
   * deserialize cleanly (an adapter can then ignore or diagnose it) instead of failing the whole
   * event — the forward-compatibility property that a Java enum would break.
   */
  @Test
  void shouldDeserializeUnknownStandardValueForForwardCompatibility() throws Exception {
    String json =
        """
        {
          "slug": "coverage",
          "standard": "COVERAGE",
          "version": null
        }
        """;

    NamedApi api = objectMapper.readValue(json, NamedApi.class);

    assertEquals("coverage", api.slug());
    assertEquals("COVERAGE", api.standard());
    assertNull(api.version());
  }

  @Test
  void shouldRoundTripSerializeDataset() throws Exception {
    String json = objectMapper.writeValueAsString(dataset);
    Dataset roundTripped = objectMapper.readValue(json, Dataset.class);
    assertEquals(dataset.id(), roundTripped.id());
    assertEquals(dataset.name(), roundTripped.name());
    assertEquals(dataset.datapipelines().size(), roundTripped.datapipelines().size());
    assertEquals(dataset.artifacts(), roundTripped.artifacts());
    assertEquals(dataset.namedApis().size(), roundTripped.namedApis().size());
    assertEquals(dataset.namedApis().get(0), roundTripped.namedApis().get(0));
    assertEquals(dataset.namedApis().get(1), roundTripped.namedApis().get(1));
  }
}
