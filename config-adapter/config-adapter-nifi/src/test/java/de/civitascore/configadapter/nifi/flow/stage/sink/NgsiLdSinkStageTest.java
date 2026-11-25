/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.flow.stage.sink;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.nifi.flow.NgsiLdPlatformConfig;
import de.civitascore.configadapter.nifi.flow.SinkResolutionContext;
import de.civitascore.configadapter.nifi.flow.stage.PlanContext;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class NgsiLdSinkStageTest {

  static final String ELEMENT =
      "urn:core:dataset:acme:element:weather:cf6397e4-7b2e-855b-9b65-162d59762bb2:1.0.0";

  static final String DS = "3f2b8c1e-6a4d-4e2f-9b7a-1c5d8e9f0a12";

  private static final NgsiLdPlatformConfig PLATFORM =
      new NgsiLdPlatformConfig(
          "http://civitas-scorpio:9090", "http://portal-backend:8080/v1/contexts/");

  private final NgsiLdSinkStage stage = new NgsiLdSinkStage(PLATFORM);

  static Map<String, Object> weatherStructure() {
    Map<String, Object> properties = new LinkedHashMap<>();
    properties.put("stationCode", Map.of("type", "string", "x-core-primaryKey", true));
    properties.put("temperature", Map.of("type", "number"));
    properties.put("refDevice", Map.of("type", "string", "format", "uri"));
    properties.put("location", Map.of("$ref", "https://geojson.org/schema/Point.json"));
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("type", "object");
    schema.put("properties", properties);
    return schema;
  }

  private static Map<String, Object> datasink(Map<String, Object> configuration) {
    Map<String, Object> datasink = new LinkedHashMap<>();
    datasink.put("id", "sk-1");
    datasink.put("type", "NGSI_LD");
    datasink.put("configuration", configuration);
    datasink.put("dataStructure", weatherStructure());
    return datasink;
  }

  private NgsiLdSinkSpec parse(String entityType, String datasetId) throws FatalAdapterException {
    return stage.parseSpec(
        datasink(Map.of("element", ELEMENT, "entityType", entityType)),
        new SinkResolutionContext(null, datasetId, 1, Map.of()));
  }

  @Test
  void parseSpecDerivesDatasetIdIdFieldAndAttributeTypes() throws Exception {
    NgsiLdSinkSpec spec = parse("WeatherObserved", DS);

    assertEquals(DS, spec.datasetId());
    assertEquals("WeatherObserved", spec.entityType());
    assertEquals("stationCode", spec.entityIdField());
    assertEquals(
        List.of("stationCode", "temperature", "refDevice", "location"),
        List.copyOf(spec.attributeTypes().keySet()));
    assertEquals("Relationship", spec.attributeTypes().get("refDevice"));
    assertEquals("GeoProperty", spec.attributeTypes().get("location"));
  }

  @Test
  void parseSpecRejectsAnInvalidEntityType() {
    FatalAdapterException ex =
        assertThrows(FatalAdapterException.class, () -> parse("1-Weather", DS));
    assertEquals(AdapterErrorCode.INVALID_PAYLOAD, ex.getErrorCode());
  }

  @Test
  void parseSpecRejectsAMissingDatasetId() {
    FatalAdapterException ex =
        assertThrows(FatalAdapterException.class, () -> parse("WeatherObserved", null));
    assertEquals(AdapterErrorCode.INVALID_PAYLOAD, ex.getErrorCode());
  }

  @Test
  void parseSpecRejectsADatasetIdThatIsNoUuid() {
    for (String id : List.of("ds:1", "ds-1", "..", "1-1-1-1-1")) {
      FatalAdapterException ex =
          assertThrows(FatalAdapterException.class, () -> parse("WeatherObserved", id), id);
      assertEquals(AdapterErrorCode.INVALID_PAYLOAD, ex.getErrorCode());
    }
  }

  @Test
  void contextUrlIsBelowTheDatasetFolder() throws Exception {
    assertEquals(
        "http://ctx:8080/" + DS + "/" + ELEMENT + ":WeatherObserved",
        NgsiLdSinkStage.contextUrl("http://ctx:8080/", DS, ELEMENT, "WeatherObserved"));
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> NgsiLdSinkStage.contextUrl("http://ctx:8080", "..", ELEMENT, "WeatherObserved"));
    assertEquals(AdapterErrorCode.INVALID_PAYLOAD, ex.getErrorCode());
  }

  @Test
  void parseSpecRejectsAnElementThatIsNoCoreUrn() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                stage.parseSpec(
                    datasink(Map.of("element", "../../admin", "entityType", "WeatherObserved")),
                    new SinkResolutionContext(null, DS, 1, Map.of())));
    assertEquals(AdapterErrorCode.INVALID_PAYLOAD, ex.getErrorCode());
  }

  @Test
  void parseSpecRejectsADatasinkWithoutDataStructure() {
    Map<String, Object> datasink =
        datasink(Map.of("element", ELEMENT, "entityType", "WeatherObserved"));
    datasink.remove("dataStructure");
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> stage.parseSpec(datasink, new SinkResolutionContext(null, DS, 1, Map.of())));
    assertEquals(AdapterErrorCode.INVALID_PAYLOAD, ex.getErrorCode());
  }

  @Test
  void bindFillsTheProcessorProperties() throws Exception {
    PlanContext out = new PlanContext();
    stage.bind(parse("WeatherObserved", DS), out);

    Map<String, String> properties = out.sinkProperties();
    assertEquals("http://civitas-scorpio:9090", properties.get("Broker URL"));
    assertEquals(DS, properties.get("Dataset ID"));
    assertFalse(properties.containsKey("NGSI-LD Tenant"), "the Dataset ID is the broker tenant");
    assertEquals("WeatherObserved", properties.get("Entity Type"));
    assertEquals("stationCode", properties.get("Entity Id Field"));
    assertEquals(
        "http://portal-backend:8080/v1/contexts/" + DS + "/" + ELEMENT + ":WeatherObserved",
        properties.get("Context URL"));
    assertEquals(
        "{\"stationCode\":\"Property\",\"temperature\":\"Property\","
            + "\"refDevice\":\"Relationship\",\"location\":\"GeoProperty\"}",
        properties.get("Attribute Types"));
    assertEquals("50", properties.get("Records per Request"));
    assertTrue(out.sensitive().isEmpty());
    assertFalse(properties.containsKey("Linked Contexts"), "no other entity type in the dataset");
  }

  @Test
  void bindNamesTheContextOfEachOtherEntityTypeOfTheDataset() throws Exception {
    String deviceElement =
        "urn:core:dataset:acme:element:device:0b6e2d4c-1a3f-4e5d-8c7b-9a0f1e2d3c4b:2.0.0";
    Map<String, String> elements = new LinkedHashMap<>();
    elements.put("WeatherObserved", ELEMENT);
    elements.put("Device", deviceElement);
    PlanContext out = new PlanContext();

    stage.bind(
        stage.parseSpec(
            datasink(Map.of("element", ELEMENT, "entityType", "WeatherObserved")),
            new SinkResolutionContext(null, DS, 1, elements)),
        out);

    assertEquals(
        "{\"Device\":\"http://portal-backend:8080/v1/contexts/"
            + DS
            + "/"
            + deviceElement
            + ":Device\"}",
        out.sinkProperties().get("Linked Contexts"));
  }

  @Test
  void bindNamesTheLinkedContextsSortedByType() throws Exception {
    String deviceElement =
        "urn:core:dataset:acme:element:device:0b6e2d4c-1a3f-4e5d-8c7b-9a0f1e2d3c4b:2.0.0";
    String zoneElement =
        "urn:core:dataset:acme:element:zone:5d1c7a2e-3b4f-4a6d-9e8f-0a1b2c3d4e5f:1.0.0";
    Map<String, String> linked = new LinkedHashMap<>();
    linked.put("Zone", zoneElement);
    linked.put("Device", deviceElement);
    PlanContext out = new PlanContext();

    stage.bind(
        new NgsiLdSinkSpec(
            DS,
            "WeatherObserved",
            ELEMENT,
            "stationCode",
            Map.of("stationCode", "Property"),
            Map.of(),
            List.of(),
            linked,
            null),
        out);

    String base = "http://portal-backend:8080/v1/contexts/" + DS + "/";
    assertEquals(
        "{\"Device\":\""
            + base
            + deviceElement
            + ":Device\",\"Zone\":\""
            + base
            + zoneElement
            + ":Zone\"}",
        out.sinkProperties().get("Linked Contexts"),
        "sorted by type, so the value is stable between runs");
  }

  @Test
  void bindFillsTheValueSchemasAndRequiredAttributesOfTheGuardPlugin() throws Exception {
    Map<String, Object> datasink =
        datasink(Map.of("element", ELEMENT, "entityType", "WeatherObserved"));
    @SuppressWarnings("unchecked")
    Map<String, Object> structure = (Map<String, Object>) datasink.get("dataStructure");
    structure.put("required", List.of("temperature", "stationCode"));
    NgsiLdSinkSpec spec =
        stage.parseSpec(datasink, new SinkResolutionContext(null, DS, 1, Map.of()));
    PlanContext out = new PlanContext();

    stage.bind(spec, out);

    Map<String, String> properties = out.sinkProperties();
    assertEquals(
        "{\"location\":{\"required\":[\"type\"],\"type\":\"object\"},"
            + "\"refDevice\":{\"type\":\"string\"},\"stationCode\":{\"type\":\"string\"},"
            + "\"temperature\":{\"type\":\"number\"}}",
        properties.get("Value Schemas"),
        "keys sorted, so the value is stable between runs");
    assertEquals("[\"stationCode\",\"temperature\"]", properties.get("Required Attributes"));
    assertFalse(properties.containsKey("Max Retries"), "the processor default applies");
  }

  @Test
  void bindTakesTheTimeOfObservationFromADateObservedDateTime() throws Exception {
    PlanContext out = new PlanContext();

    stage.bind(parseWith("dateObserved", Map.of("type", "string", "format", "date-time")), out);

    assertEquals("dateObserved", out.sinkProperties().get("Observed At Field"));
  }

  static Stream<Arguments> dateObservedDateTimes() {
    return Stream.of(
        Arguments.of(Map.of("$ref", "#/$defs/DateTime")),
        Arguments.of(Map.of("type", List.of("string", "null"), "format", "date-time")));
  }

  @ParameterizedTest
  @MethodSource("dateObservedDateTimes")
  void bindTakesTheTimeOfObservationFromEveryShapeTheValueCheckReadsAsDateTime(
      Map<String, Object> schema) throws Exception {
    PlanContext out = new PlanContext();

    stage.bind(parseWith("dateObserved", schema), out);

    assertEquals("dateObserved", out.sinkProperties().get("Observed At Field"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void bindTakesTheTimeOfObservationFromTheShapeOfThePortalEditor() throws Exception {
    Map<String, Object> datasink =
        datasink(Map.of("element", ELEMENT, "entityType", "WeatherObserved"));
    Map<String, Object> station = (Map<String, Object>) datasink.get("dataStructure");
    ((Map<String, Object>) station.get("properties"))
        .put("dateObserved", Map.of("type", "string", "format", "date-time"));
    Map<String, Object> structure = new LinkedHashMap<>();
    structure.put("$ref", "#/$defs/Station");
    structure.put("$defs", Map.of("Station", station));
    datasink.put("dataStructure", structure);
    PlanContext out = new PlanContext();

    stage.bind(stage.parseSpec(datasink, new SinkResolutionContext(null, DS, 1, Map.of())), out);

    assertEquals("dateObserved", out.sinkProperties().get("Observed At Field"));
  }

  static Stream<Arguments> noTimeOfObservation() {
    return Stream.of(
        Arguments.of("dateObserved", Map.of("type", "string")),
        Arguments.of("dateObserved", Map.of("type", "string", "format", "date")),
        Arguments.of("dateObserved", Map.of("type", "integer", "format", "date-time")),
        Arguments.of("observationTime", Map.of("type", "string", "format", "date-time")));
  }

  @ParameterizedTest
  @MethodSource("noTimeOfObservation")
  void bindLeavesOutTheObservedAtFieldWithoutADateObservedDateTime(
      String attribute, Map<String, Object> schema) throws Exception {
    PlanContext out = new PlanContext();

    stage.bind(parseWith(attribute, schema), out);

    assertFalse(out.sinkProperties().containsKey("Observed At Field"));
  }

  @Test
  void bindLeavesOutTheObservedAtFieldWhenTheStructureHasNoDateObserved() throws Exception {
    PlanContext out = new PlanContext();

    stage.bind(parse("WeatherObserved", DS), out);

    assertFalse(out.sinkProperties().containsKey("Observed At Field"));
  }

  /** Parses the weather structure with one more attribute. */
  @SuppressWarnings("unchecked")
  private NgsiLdSinkSpec parseWith(String attribute, Map<String, Object> schema)
      throws FatalAdapterException {
    Map<String, Object> datasink =
        datasink(Map.of("element", ELEMENT, "entityType", "WeatherObserved"));
    Map<String, Object> structure = (Map<String, Object>) datasink.get("dataStructure");
    ((Map<String, Object>) structure.get("properties")).put(attribute, schema);
    structure.put("$defs", Map.of("DateTime", Map.of("type", "string", "format", "date-time")));
    return stage.parseSpec(datasink, new SinkResolutionContext(null, DS, 1, Map.of()));
  }

  @Test
  void bindLeavesOutRequiredAttributesWhenSeveralPipelinesShareTheSink() throws Exception {
    Map<String, Object> datasink =
        datasink(Map.of("element", ELEMENT, "entityType", "WeatherObserved"));
    @SuppressWarnings("unchecked")
    Map<String, Object> structure = (Map<String, Object>) datasink.get("dataStructure");
    structure.put("required", List.of("temperature", "stationCode"));
    PlanContext shared = new PlanContext();
    PlanContext single = new PlanContext();

    stage.bind(stage.parseSpec(datasink, new SinkResolutionContext(null, DS, 2, Map.of())), shared);
    stage.bind(stage.parseSpec(datasink, new SinkResolutionContext(null, DS, 1, Map.of())), single);

    assertFalse(
        shared.sinkProperties().containsKey("Required Attributes"),
        "each pipeline writes only part of the attributes (E10)");
    assertTrue(shared.sinkProperties().containsKey("Value Schemas"));
    assertEquals(
        "[\"stationCode\",\"temperature\"]", single.sinkProperties().get("Required Attributes"));
  }

  @Test
  void bindLeavesOutRequiredAttributesWhenNoneAreRequired() throws Exception {
    PlanContext out = new PlanContext();
    stage.bind(parse("WeatherObserved", DS), out);

    assertFalse(out.sinkProperties().containsKey("Required Attributes"));
    assertTrue(out.sinkProperties().containsKey("Value Schemas"));
  }

  @Test
  void bindFailsWhenTheBrokerUrlIsNotConfigured() throws Exception {
    // Feature off: the NGSI-LD pipeline fails its deploy with a message naming the property.
    NgsiLdSinkStage off = new NgsiLdSinkStage(new NgsiLdPlatformConfig("", null));
    NgsiLdSinkSpec spec = parse("WeatherObserved", DS);

    FatalAdapterException ex =
        assertThrows(FatalAdapterException.class, () -> off.bind(spec, new PlanContext()));
    assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
    assertTrue(ex.getMessage().contains("nifi.ngsild.broker.url"), ex.getMessage());
  }

  @Test
  void bindFailsWhenTheContextBaseIsNotConfigured() throws Exception {
    NgsiLdSinkStage noContext =
        new NgsiLdSinkStage(new NgsiLdPlatformConfig("http://civitas-scorpio:9090", " "));
    NgsiLdSinkSpec spec = parse("WeatherObserved", DS);

    FatalAdapterException ex =
        assertThrows(FatalAdapterException.class, () -> noContext.bind(spec, new PlanContext()));
    assertTrue(ex.getMessage().contains("nifi.ngsild.context.internal.base"), ex.getMessage());
  }
}
