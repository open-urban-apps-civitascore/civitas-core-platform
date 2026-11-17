/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.mapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.nifi.mapping.FrostMappingCompiler.FreeAttribute;
import de.civitascore.configadapter.nifi.mapping.FrostMappingCompiler.FrostCompilation;
import de.civitascore.configadapter.nifi.mapping.FrostMappingCompiler.KeyAttribute;
import de.civitascore.configadapter.nifi.mapping.FrostMappingCompiler.StaProperties;
import de.civitascore.configadapter.nifi.mapping.RecordPathCompiler.UpdateRecordProperty;
import de.civitascore.configadapter.nifi.mapping.StaTargetCatalog.StaEntity;
import de.civitascore.configadapter.nifi.mapping.StaTargetCatalog.StaJsonType;
import de.civitascore.configadapter.nifi.mapping.StaTargetCatalog.StaTarget;
import de.civitascore.configadapter.nifi.mapping.StaTargetCatalog.TargetKind;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConstNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConvertNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.CopyNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.GeoPointNode;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.nifi.attribute.expression.language.Query;
import org.apache.nifi.attribute.expression.language.StandardEvaluationContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The port body is pinned in two ways. Three golden documents hold the shapes a real Pipeline
 * produces, because the body is part of the byte-deterministic snapshot contract. The tests beside
 * them state one rule each — nesting, order, escaping, the reference block — so that a defect names
 * itself instead of showing a diff of a whole document.
 */
class FrostMappingCompilerTest {

  private static final StaProperties KEYS =
      StaProperties.ofKeys(List.of("reference"), List.of("reference"));

  private final FrostMappingCompiler compiler = new FrostMappingCompiler(new RecordPathCompiler());

  private static MappingConfig mapping(Object... pathsAndValues) {
    Map<String, ValueNode> fields = new LinkedHashMap<>();
    for (int i = 0; i < pathsAndValues.length; i += 2) {
      fields.put((String) pathsAndValues[i], (ValueNode) pathsAndValues[i + 1]);
    }
    return new MappingConfig(null, null, fields);
  }

  private static MappingConfig thingOnlyMapping() {
    return mapping(
        "$.name", new CopyNode("$.station"),
        "$.description", new CopyNode("$.desc"),
        "$.properties.reference", new CopyNode("$.ref"));
  }

  /**
   * The bag of the Observations port's published structure: the measurement's own reference is the
   * match key, the two that name its Datastream are free attributes beside it.
   */
  private static final StaProperties MEASUREMENT =
      StaProperties.ofObservation(
          List.of(
              new KeyAttribute("reference"),
              new FreeAttribute("thingReference", StaJsonType.ANY),
              new FreeAttribute("datastreamReference", StaJsonType.ANY)));

  private static final StaProperties STANDALONE_DATASTREAM =
      new StaProperties(
          List.of(),
          List.of(),
          List.of(
              new KeyAttribute("reference"), new FreeAttribute("thingReference", StaJsonType.ANY)),
          List.of(),
          List.of());

  @Test
  void compile_intoTheDatastreamPort_rendersAStandaloneRecord() throws Exception {
    MappingConfig datastream =
        mapping(
            "$.properties.reference", new CopyNode("$.channel"),
            "$.properties.thingReference", new CopyNode("$.station"));

    String body =
        compiler.compile(datastream, STANDALONE_DATASTREAM, SinkPort.DATASTREAM).plan().body();

    assertTrue(body.contains("\"properties\""), body);
    assertTrue(body.contains("\"thingReference\""), body);
    assertFalse(body.contains("\"Datastreams\""), body);
  }

  @Test
  void compile_intoTheDatastreamPort_withoutThingReference_usesAuthorPathInError() {
    MappingConfig datastream = mapping("$.properties.reference", new CopyNode("$.channel"));

    FatalAdapterException error =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(datastream, STANDALONE_DATASTREAM, SinkPort.DATASTREAM));

    assertTrue(error.getMessage().contains("$.properties.thingReference"), error.getMessage());
    assertFalse(error.getMessage().contains("$.Datastreams[]"), error.getMessage());
  }

  /** The two references every Mapping into the Datastream port carries, extended by more paths. */
  private static MappingConfig datastreamWith(Object... extraPathsAndValues) {
    Map<String, ValueNode> fields = new LinkedHashMap<>();
    fields.put("$.properties.reference", new CopyNode("$.channel"));
    fields.put("$.properties.thingReference", new CopyNode("$.station"));
    for (int i = 0; i < extraPathsAndValues.length; i += 2) {
      fields.put((String) extraPathsAndValues[i], (ValueNode) extraPathsAndValues[i + 1]);
    }
    return new MappingConfig(null, null, fields);
  }

  private FatalAdapterException rejectedByTheDatastreamPort(
      MappingConfig mapping, StaProperties properties) {
    FatalAdapterException error =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(mapping, properties, SinkPort.DATASTREAM));
    // Every message speaks the paths the author wrote against the Datastream as the record root.
    assertFalse(error.getMessage().contains("$.Datastreams[]"), error.getMessage());
    return error;
  }

  @Test
  void compile_intoTheDatastreamPort_withoutTheReference_namesTheAuthorsKeyPath() {
    MappingConfig mapping = mapping("$.properties.thingReference", new CopyNode("$.station"));

    FatalAdapterException error = rejectedByTheDatastreamPort(mapping, STANDALONE_DATASTREAM);

    assertTrue(error.getMessage().contains("$.properties.reference"), error.getMessage());
  }

  @Test
  void compile_intoTheDatastreamPort_withAPartialCreateSet_isRejected() {
    // Without this check the flow deploys and the processor treats each record as reference-only.
    FatalAdapterException error =
        rejectedByTheDatastreamPort(
            datastreamWith("$.name", new ConstNode("Level", null)), STANDALONE_DATASTREAM);

    assertTrue(error.getMessage().contains("partially mapped"), error.getMessage());
    assertTrue(error.getMessage().contains("$.description"), error.getMessage());
    assertTrue(error.getMessage().contains("$.Sensor.name"), error.getMessage());
  }

  @Test
  void compile_intoTheDatastreamPort_withAnObservationWithoutResult_isRejected() {
    FatalAdapterException error =
        rejectedByTheDatastreamPort(
            datastreamWith("$.Observations[].phenomenonTime", new CopyNode("$.ts")),
            STANDALONE_DATASTREAM);

    assertTrue(error.getMessage().contains("$.Observations[].result"), error.getMessage());
  }

  @Test
  void compile_intoTheDatastreamPort_withAFeatureOfInterestWithoutObservation_isRejected() {
    StaProperties withFeature =
        new StaProperties(
            List.of(),
            List.of(),
            STANDALONE_DATASTREAM.datastream(),
            List.of(),
            List.of(
                modelled(
                    FEATURE + ".feature", StaEntity.FEATURE_OF_INTEREST, StaJsonType.RAW_JSON)));
    MappingConfig mapping =
        datastreamWith(
            "$.Observations[].FeatureOfInterest.name", new ConstNode("foi", null),
            "$.Observations[].FeatureOfInterest.description", new ConstNode("d", null),
            "$.Observations[].FeatureOfInterest.encodingType",
                new ConstNode("application/geo+json", null),
            "$.Observations[].FeatureOfInterest.feature",
                new GeoPointNode(new CopyNode("$.lon"), new CopyNode("$.lat")));

    FatalAdapterException error = rejectedByTheDatastreamPort(mapping, withFeature);

    assertTrue(error.getMessage().contains("requires a mapped Observation"), error.getMessage());
  }

  @Test
  void compile_intoTheDatastreamPort_withAnUnsupportedPath_namesThePortsOwnVocabulary() {
    FatalAdapterException error =
        rejectedByTheDatastreamPort(
            datastreamWith("$.serialNumber", new CopyNode("$.sn")), STANDALONE_DATASTREAM);

    assertTrue(error.getMessage().contains("'$.serialNumber'"), error.getMessage());
    // The Datastream itself, its nested entities and the measurement are offered; the Thing is not.
    assertTrue(error.getMessage().contains("$.observationType"), error.getMessage());
    assertTrue(error.getMessage().contains("$.Sensor.metadata"), error.getMessage());
    assertTrue(error.getMessage().contains("$.Observations[].result"), error.getMessage());
    assertFalse(error.getMessage().contains("$.Locations[]"), error.getMessage());
  }

  /** A mapping into the Observations port, written against the measurement as the record root. */
  private static MappingConfig measurementMapping() {
    return mapping(
        "$.parameters.thingReference", new CopyNode("$.station"),
        "$.parameters.datastreamReference", new CopyNode("$.channel"),
        "$.result", new ConvertNode(ConversionOp.TO_FLOAT, new CopyNode("$.value"), null),
        "$.phenomenonTime", new CopyNode("$.ts"));
  }

  private static MappingConfig lookupOnlyWithObservationMapping() {
    return mapping(
        "$.properties.reference", new CopyNode("$.ref"),
        "$.datastreams[].properties.reference", new CopyNode("$.ref"),
        "$.datastreams[].observations[].result",
            new ConvertNode(ConversionOp.TO_FLOAT, new CopyNode("$.temp"), null),
        "$.datastreams[].observations[].phenomenonTime", new CopyNode("$.ts"));
  }

  /** The three shapes a Pipeline produces today, as whole documents. */
  private static final String GOLDEN_DIRECTORY = "/frost-port/";

  /**
   * Compares the rendered port body with the document beside this test.
   *
   * <p>The document was written from the renderer's own output, so it proves that the body did not
   * change, not that it was right on the day it was written. What it is right against is the rule
   * tests below and the review that accepted it.
   */
  private void assertBodyMatches(String resource, FrostCompilation compilation) throws Exception {
    try (var stream = getClass().getResourceAsStream(GOLDEN_DIRECTORY + resource)) {
      assertNotNull(stream, "no golden document at " + GOLDEN_DIRECTORY + resource);
      String expected = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
      assertEquals(expected.strip(), compilation.plan().body());
    }
  }

  // ─── The shapes a Pipeline produces ──────────────────────────────────────────

  @Test
  void compile_aMetadataPipeline_rendersTheThingAlone() throws Exception {
    assertBodyMatches(
        "thing-only.json", compiler.compile(thingOnlyMapping(), KEYS, SinkPort.THING_TREE));
  }

  @Test
  void compile_aMeasurementPipeline_rendersTheMeasurementUnderItsDatastream() throws Exception {
    assertBodyMatches(
        "thing-datastream-observation.json",
        compiler.compile(lookupOnlyWithObservationMapping(), KEYS, SinkPort.THING_TREE));
  }

  @Test
  void compile_aFullChain_rendersSixEntitiesInOneDocument() throws Exception {
    assertBodyMatches(
        "full-chain.json", compiler.compile(fullChainMapping(), KEYS, SinkPort.THING_TREE));
  }

  /** A Thing with its Location, Datastream, Sensor, ObservedProperty and one measurement. */
  private static MappingConfig fullChainMapping() {
    return mapping(
        "$.name", new CopyNode("$.station"),
        "$.description", new CopyNode("$.desc"),
        "$.properties.reference", new CopyNode("$.ref"),
        "$.Locations[].name", new CopyNode("$.siteName"),
        "$.Locations[].description", new CopyNode("$.siteDesc"),
        "$.Locations[].encodingType", new ConstNode("application/geo+json", null),
        "$.Locations[].location", new GeoPointNode(new CopyNode("$.lon"), new CopyNode("$.lat")),
        "$.Datastreams[].name", new CopyNode("$.dsName"),
        "$.Datastreams[].description", new CopyNode("$.dsDesc"),
        "$.Datastreams[].observationType", new ConstNode("OM_Measurement", null),
        "$.Datastreams[].unitOfMeasurement.name", new ConstNode("degree Celsius", null),
        "$.Datastreams[].unitOfMeasurement.symbol", new ConstNode("degC", null),
        "$.Datastreams[].unitOfMeasurement.definition", new ConstNode("ucum:Cel", null),
        "$.Datastreams[].properties.reference", new CopyNode("$.dsRef"),
        "$.Datastreams[].Sensor.name", new CopyNode("$.sensorName"),
        "$.Datastreams[].Sensor.description", new ConstNode("air temperature", null),
        "$.Datastreams[].Sensor.encodingType", new ConstNode("application/pdf", null),
        "$.Datastreams[].Sensor.metadata", new ConstNode("http://example.org/s.pdf", null),
        "$.Datastreams[].ObservedProperty.name", new ConstNode("Temperature", null),
        "$.Datastreams[].ObservedProperty.description", new ConstNode("air temperature", null),
        "$.Datastreams[].ObservedProperty.definition", new ConstNode("http://example.org/t", null),
        "$.Datastreams[].Observations[].result",
            new ConvertNode(ConversionOp.TO_FLOAT, new CopyNode("$.temp"), null),
        "$.Datastreams[].Observations[].phenomenonTime", new CopyNode("$.ts"));
  }

  // ─── The rules the shapes follow ─────────────────────────────────────────────

  @Test
  void compile_aFullChain_nestsEveryEntityUnderTheOneItBelongsTo() throws Exception {
    // The processor writes the record in one request, so the document carries the chain. A flat
    // body could not say which reference belongs to which entity.
    String body = compiler.compile(fullChainMapping(), KEYS, SinkPort.THING_TREE).plan().body();

    int locations = body.indexOf("\"Locations\":[{");
    int datastreams = body.indexOf("\"Datastreams\":[{");
    int sensor = body.indexOf("\"Sensor\":{");
    int observations = body.indexOf("\"Observations\":[{");
    assertTrue(locations > 0 && datastreams > locations, body);
    assertTrue(sensor > datastreams, "the Sensor nests inside its Datastream");
    assertTrue(observations > datastreams, "the measurement nests inside its Datastream");
  }

  @Test
  void compile_withTheMappingInAnyOrder_rendersInCatalogOrder() throws Exception {
    // The snapshot must be byte-stable, so the catalog decides the order, not the mapping.
    String declared =
        compiler
            .compile(
                mapping(
                    "$.name", new CopyNode("$.station"),
                    "$.description", new CopyNode("$.desc"),
                    "$.properties.reference", new CopyNode("$.ref")),
                KEYS,
                SinkPort.THING_TREE)
            .plan()
            .body();
    String reversed =
        compiler
            .compile(
                mapping(
                    "$.properties.reference", new CopyNode("$.ref"),
                    "$.description", new CopyNode("$.desc"),
                    "$.name", new CopyNode("$.station")),
                KEYS,
                SinkPort.THING_TREE)
            .plan()
            .body();

    assertEquals(jsonKeyOrder(declared), jsonKeyOrder(reversed));
  }

  /** The JSON keys of a body, in the order the renderer wrote them. */
  private static List<String> jsonKeyOrder(String body) {
    List<String> keys = new java.util.ArrayList<>();
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"([A-Za-z@.]+)\":").matcher(body);
    while (m.find()) {
      keys.add(m.group(1));
    }
    return keys;
  }

  @Test
  void compile_withAFreeBagAttribute_rendersItBesideTheMatchKey() throws Exception {
    StaProperties properties =
        new StaProperties(
            List.of(new KeyAttribute("reference"), new FreeAttribute("operator", StaJsonType.ANY)),
            List.of(),
            List.of(new KeyAttribute("reference")),
            List.of());

    String body =
        compiler
            .compile(
                mapping(
                    "$.properties.reference", new CopyNode("$.ref"),
                    "$.properties.operator", new CopyNode("$.op")),
                properties,
                SinkPort.THING_TREE)
            .plan()
            .body();

    assertTrue(body.contains("\"reference\":"), body);
    assertTrue(body.contains("\"operator\":"), body);
  }

  @Test
  void compile_withALowerCaseRelationshipName_rendersTheFrostCasing() throws Exception {
    // A model commonly spells the edge 'datastreams'; the payload vocabulary is PascalCase.
    String body =
        compiler
            .compile(lookupOnlyWithObservationMapping(), KEYS, SinkPort.THING_TREE)
            .plan()
            .body();

    assertTrue(body.contains("\"Datastreams\":[{"), body);
    assertFalse(body.contains("\"datastreams\""), body);
  }

  @Test
  void compile_withAGeometry_embedsTheGeoJsonUnquoted() throws Exception {
    // The record chain renders GeoJSON as an object. Quoting it would make FROST read a string.
    String body = compiler.compile(fullChainMapping(), KEYS, SinkPort.THING_TREE).plan().body();

    int location = body.indexOf("\"location\":");
    assertTrue(location > 0, body);
    assertFalse(body.startsWith("\"location\":\"", location), "the geometry must not be quoted");
  }

  @Test
  void compile_withoutAField_rendersNoKeyForIt() throws Exception {
    // An unmapped catalog field must not appear as an empty value: FROST would reject the entity.
    String body = compiler.compile(thingOnlyMapping(), KEYS, SinkPort.THING_TREE).plan().body();

    assertFalse(body.contains("\"Datastreams\""), body);
    assertFalse(body.contains("\"Locations\""), body);
  }

  @Test
  void compile_withAnEmptyMapping_isRejected() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(mapping(), KEYS, SinkPort.THING_TREE));

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
  }

  @Test
  void compile_aMeasurementPipeline_rendersTheObservationAlone() throws Exception {
    assertBodyMatches(
        "observations-port.json",
        compiler.compile(measurementMapping(), MEASUREMENT, SinkPort.OBSERVATIONS));
  }

  @Test
  void compile_intoTheObservationsPort_rendersTheMeasurementAlone() throws Exception {
    String body =
        compiler.compile(measurementMapping(), MEASUREMENT, SinkPort.OBSERVATIONS).plan().body();

    // The record of this port is the measurement, so nothing of the tree above it is written: the
    // port resolves the Datastream from the references the body carries.
    assertFalse(body.contains("Datastreams"), body);
    assertTrue(body.startsWith("{\"result\":"), body);
    // SensorThings gives the Observation 'parameters' and rejects 'properties' on it.
    assertTrue(body.contains("\"parameters\":{"), body);
    assertFalse(body.contains("\"properties\""), body);
    assertTrue(body.contains("thingReference"), body);
    assertTrue(body.contains("datastreamReference"), body);
  }

  @Test
  void compile_intoTheObservationsPort_withoutTheReferences_isRejected() {
    MappingConfig mapping =
        mapping("$.result", new ConvertNode(ConversionOp.TO_FLOAT, new CopyNode("$.value"), null));

    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(mapping, MEASUREMENT, SinkPort.OBSERVATIONS));

    // Without them the port has nothing to look the Datastream up by, and every measurement would
    // land on whatever the empty filter matches.
    assertTrue(ex.getMessage().contains("$.parameters.thingReference"), ex.getMessage());
    assertTrue(ex.getMessage().contains("$.parameters.datastreamReference"), ex.getMessage());
  }

  @Test
  void compile_intoTheObservationsPort_withAThingPath_namesThePortsOwnVocabulary() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(thingOnlyMapping(), MEASUREMENT, SinkPort.OBSERVATIONS));

    // The message speaks the paths the author wrote, not the Thing-rooted ones the catalog keeps
    // internally — a Thing path here is the wrong port, not a typo.
    assertTrue(ex.getMessage().contains("'$.name'"), ex.getMessage());
    assertTrue(ex.getMessage().contains("$.result"), ex.getMessage());
    assertFalse(ex.getMessage().contains("$.Datastreams[].Observations[]"), ex.getMessage());
  }

  @Test
  void compile_intoTheObservationsPort_withoutAMatchKey_isAccepted() throws Exception {
    // A measurement without a reference of its own is appended rather than upserted, which is what
    // a time series wants. The Thing ports demand a key; this one must not.
    StaProperties keyless =
        StaProperties.ofObservation(
            List.of(
                new FreeAttribute("thingReference", StaJsonType.ANY),
                new FreeAttribute("datastreamReference", StaJsonType.ANY)));

    String body =
        compiler.compile(measurementMapping(), keyless, SinkPort.OBSERVATIONS).plan().body();

    assertTrue(body.contains("thingReference"), body);
  }

  @Test
  void compile_intoTheThingsPort_rendersAThingOnlyMapping() throws Exception {
    String body = compiler.compile(thingOnlyMapping(), KEYS, SinkPort.THINGS).plan().body();

    assertFalse(body.contains("Datastreams"), body);
  }

  @Test
  void compile_intoTheThingsPort_rejectsAMeasurement() {
    // The port writes the Thing only. Rendering the Thing alone would drop the measurement without
    // an error, and the Pipeline would deploy and write nothing of it.
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(lookupOnlyWithObservationMapping(), KEYS, SinkPort.THINGS));

    assertTrue(ex.getMessage().contains("Things port writes the Thing only"), ex.getMessage());
  }

  @Test
  void compile_withAnotherThingKey_stillRequiresTheReferenceThePortResolves() {
    // The processor finds the Thing by properties.reference, whatever key the structure declares.
    StaProperties keys = StaProperties.ofKeys(List.of("stationId"), List.of("reference"));
    MappingConfig mapping =
        mapping(
            "$.name", new CopyNode("$.station"),
            "$.description", new CopyNode("$.desc"),
            "$.properties.stationId", new CopyNode("$.ref"));

    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(mapping, keys, SinkPort.THING_TREE));

    assertTrue(ex.getMessage().contains("$.properties.reference"), ex.getMessage());
  }

  @Test
  void compile_withAnotherDatastreamKey_stillRequiresTheDatastreamReference() {
    StaProperties keys = StaProperties.ofKeys(List.of("reference"), List.of("code"));
    MappingConfig mapping =
        mapping(
            "$.properties.reference", new CopyNode("$.ref"),
            "$.datastreams[].properties.code", new CopyNode("$.ref"),
            "$.datastreams[].observations[].result", new CopyNode("$.temp"));

    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(mapping, keys, SinkPort.THING_TREE));

    assertTrue(ex.getMessage().contains("$.Datastreams[].properties.reference"), ex.getMessage());
  }

  // ─── The Location's properties bag ───────────────────────────────────────────

  /** The bag the published ThingTree structure models: a Location reference beside the Thing's. */
  private static final StaProperties WITH_LOCATION_BAG =
      new StaProperties(
          List.of(new KeyAttribute("reference")),
          List.of(new KeyAttribute("reference"), new FreeAttribute("floor", StaJsonType.ANY)),
          List.of(new KeyAttribute("reference")),
          List.of());

  /** A Thing with a creatable Location, extended by the given Location paths. */
  private static MappingConfig locationMapping(Object... extraPathsAndValues) {
    Map<String, ValueNode> fields = new LinkedHashMap<>(thingOnlyMapping().fields());
    fields.put("$.Locations[].name", new CopyNode("$.siteName"));
    fields.put("$.Locations[].description", new CopyNode("$.siteDesc"));
    fields.put("$.Locations[].encodingType", new ConstNode("application/geo+json", null));
    fields.put(
        "$.Locations[].location", new GeoPointNode(new CopyNode("$.lon"), new CopyNode("$.lat")));
    for (int i = 0; i < extraPathsAndValues.length; i += 2) {
      fields.put((String) extraPathsAndValues[i], (ValueNode) extraPathsAndValues[i + 1]);
    }
    return new MappingConfig(null, null, fields);
  }

  /** The rendered body from the Location on — the Thing's own bag comes before it. */
  private static String locationOf(String body) {
    int start = body.indexOf("\"Locations\":[{");
    assertTrue(start > 0, body);
    return body.substring(start);
  }

  @Test
  void compile_withALocationReference_rendersItIntoTheLocationsBag() throws Exception {
    String body =
        compiler
            .compile(
                locationMapping("$.Locations[].properties.reference", new CopyNode("$.siteRef")),
                WITH_LOCATION_BAG,
                SinkPort.THING_TREE)
            .plan()
            .body();

    // The port looks the Location up by this value under its Thing, so it must reach the bag of the
    // Location and not the Thing's.
    String location = locationOf(body);
    assertTrue(location.contains("\"properties\":{\"reference\":\"${sta_7_reference"), location);
  }

  @Test
  void compile_withALocationReferenceAlone_rendersTheLocation() throws Exception {
    // The bag attribute alone is not a create intent, like the whole properties object today: the
    // Location stays lookup-only, but the reference must still reach the body.
    String body =
        compiler
            .compile(
                mapping(
                    "$.name", new CopyNode("$.station"),
                    "$.description", new CopyNode("$.desc"),
                    "$.properties.reference", new CopyNode("$.ref"),
                    "$.Locations[].properties.reference", new CopyNode("$.siteRef")),
                WITH_LOCATION_BAG,
                SinkPort.THING_TREE)
            .plan()
            .body();

    assertTrue(body.contains("\"Locations\":[{\"properties\":{\"reference\":"), body);
  }

  @Test
  void compile_withAFreeLocationAttribute_rendersItBesideTheReference() throws Exception {
    String body =
        compiler
            .compile(
                locationMapping(
                    "$.Locations[].properties.reference", new CopyNode("$.siteRef"),
                    "$.Locations[].properties.floor",
                        new ConvertNode(ConversionOp.TO_INT, new CopyNode("$.floor"), null)),
                WITH_LOCATION_BAG,
                SinkPort.THING_TREE)
            .plan()
            .body();

    String location = locationOf(body);
    assertTrue(location.contains("\"reference\":"), location);
    assertTrue(location.contains("\"floor\":${sta_8_floor:isEmpty()"), location);
  }

  @Test
  void compile_withALowerCaseLocationsEdge_rendersTheLocationReference() throws Exception {
    // A model exported from UML commonly spells the edge 'locations'; the bag below it is kept.
    String body =
        compiler
            .compile(
                mapping(
                    "$.properties.reference", new CopyNode("$.ref"),
                    "$.locations[].properties.reference", new CopyNode("$.siteRef")),
                WITH_LOCATION_BAG,
                SinkPort.THING_TREE)
            .plan()
            .body();

    assertTrue(body.contains("\"Locations\":[{\"properties\":{\"reference\":"), body);
  }

  @Test
  void compile_withALocationReferenceTheStructureDoesNotModel_isRejected() {
    // Without a properties class under the Location the attribute is not part of the vocabulary.
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    locationMapping(
                        "$.Locations[].properties.reference", new CopyNode("$.siteRef")),
                    KEYS,
                    SinkPort.THING_TREE));

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    assertTrue(
        ex.getMessage()
            .contains(
                "unsupported FROST mapping target path: " + "'$.Locations[].properties.reference'"),
        ex.getMessage());
  }

  @Test
  void compile_withALocationAttributeTheStructureDoesNotModel_isRejected() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    locationMapping("$.Locations[].properties.room", new CopyNode("$.room")),
                    WITH_LOCATION_BAG,
                    SinkPort.THING_TREE));

    assertTrue(ex.getMessage().contains("'$.Locations[].properties.room'"), ex.getMessage());
  }

  @Test
  void compile_withTheWholeLocationProperties_isRejected() {
    // A free object is no target: a structure models the bag as a class, attribute by attribute.
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    locationMapping("$.Locations[].properties", new CopyNode("$.siteProps")),
                    WITH_LOCATION_BAG,
                    SinkPort.THING_TREE));

    assertTrue(
        ex.getMessage()
            .contains("unsupported FROST mapping target path: '$.Locations[].properties'"),
        ex.getMessage());
  }

  @Test
  void compile_withALocationReferenceAndAPartialCreateSet_isRejected() {
    // The reference does not lift the all-or-nothing rule of the Location's create set.
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    mapping(
                        "$.name", new CopyNode("$.station"),
                        "$.description", new CopyNode("$.desc"),
                        "$.properties.reference", new CopyNode("$.ref"),
                        "$.Locations[].name", new CopyNode("$.siteName"),
                        "$.Locations[].properties.reference", new CopyNode("$.siteRef")),
                    WITH_LOCATION_BAG,
                    SinkPort.THING_TREE));

    assertTrue(ex.getMessage().contains("$.Locations[].location"), ex.getMessage());
  }

  @Test
  void compile_intoTheThingsPort_rejectsALocationReference() {
    // The Things port writes the Thing alone; a Location reference would be dropped silently.
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    mapping(
                        "$.name", new CopyNode("$.station"),
                        "$.description", new CopyNode("$.desc"),
                        "$.properties.reference", new CopyNode("$.ref"),
                        "$.Locations[].properties.reference", new CopyNode("$.siteRef")),
                    WITH_LOCATION_BAG,
                    SinkPort.THINGS));

    assertTrue(ex.getMessage().contains("Things port writes the Thing only"), ex.getMessage());
  }

  @Test
  void rejectsALocationBagWithMoreThanOneMatchKey() {
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                new StaProperties(
                    List.of(new KeyAttribute("reference")),
                    List.of(new KeyAttribute("reference"), new KeyAttribute("siteId")),
                    List.of(),
                    List.of()));
    assertTrue(ex.getMessage().contains("location"), ex.getMessage());
  }

  // ─── Classes modelled under free fields ──────────────────────────────────────

  private static final String OBSERVATION = "$.Datastreams[].Observations[]";
  private static final String FEATURE = OBSERVATION + ".FeatureOfInterest";

  private static StaTarget modelled(String path, StaEntity entity, StaJsonType type) {
    return new StaTarget(path, entity, type, TargetKind.OPTIONAL);
  }

  private static StaProperties withModelled(StaTarget... targets) {
    return new StaProperties(
        List.of(new KeyAttribute("reference")),
        List.of(),
        List.of(new KeyAttribute("reference")),
        List.of(),
        List.of(targets));
  }

  /** A structure that models the feature of its FeatureOfInterest as a GeoJSON point. */
  private static final StaProperties WITH_FEATURE_POINT =
      withModelled(
          modelled(FEATURE + ".feature", StaEntity.FEATURE_OF_INTEREST, StaJsonType.RAW_JSON));

  /** A measurement with its Thing and Datastream looked up, extended by the given paths. */
  private static MappingConfig measurementWith(Object... extraPathsAndValues) {
    Map<String, ValueNode> fields = new LinkedHashMap<>();
    fields.put("$.properties.reference", new CopyNode("$.ref"));
    fields.put("$.Datastreams[].properties.reference", new CopyNode("$.dsRef"));
    fields.put(OBSERVATION + ".result", new CopyNode("$.temp"));
    for (int i = 0; i < extraPathsAndValues.length; i += 2) {
      fields.put((String) extraPathsAndValues[i], (ValueNode) extraPathsAndValues[i + 1]);
    }
    return new MappingConfig(null, null, fields);
  }

  private static Object[] creatableFeature() {
    return new Object[] {
      FEATURE + ".name", new ConstNode("Pegel", null),
      FEATURE + ".description", new ConstNode("d", null),
      FEATURE + ".encodingType", new ConstNode("application/geo+json", null)
    };
  }

  private static Object[] concat(Object[] first, Object... second) {
    Object[] joined = Arrays.copyOf(first, first.length + second.length);
    System.arraycopy(second, 0, joined, first.length, second.length);
    return joined;
  }

  @Test
  void compile_withAModelledSensorPropertiesClass_writesItsAttributesIntoTheSensor()
      throws Exception {
    StaProperties properties =
        withModelled(
            modelled(
                "$.Datastreams[].Sensor.properties.vendor", StaEntity.DATASTREAM, StaJsonType.ANY));

    String body =
        compiler
            .compile(
                measurementWith(
                    "$.Datastreams[].Sensor.properties.vendor", new ConstNode("acme", null)),
                properties,
                SinkPort.THING_TREE)
            .plan()
            .body();

    assertTrue(body.contains("\"Sensor\":{\"properties\":{\"vendor\":"), body);
  }

  @Test
  void compile_withTheWholeSensorProperties_isRejected() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    measurementWith("$.Datastreams[].Sensor.properties", new CopyNode("$.props")),
                    KEYS,
                    SinkPort.THING_TREE));

    assertTrue(ex.getMessage().contains("'$.Datastreams[].Sensor.properties'"), ex.getMessage());
  }

  @Test
  void compile_withAClassInsideTheBag_nestsItBesideTheReference() throws Exception {
    StaProperties properties =
        withModelled(modelled("$.properties.site.floor", StaEntity.THING, StaJsonType.ANY));

    String body =
        compiler
            .compile(
                mapping(
                    "$.properties.reference", new CopyNode("$.ref"),
                    "$.properties.site.floor", new CopyNode("$.floor")),
                properties,
                SinkPort.THING_TREE)
            .plan()
            .body();

    // One bag, holding the class and the reference: neither may overwrite the other.
    assertTrue(body.contains("\"properties\":{\"site\":{\"floor\":"), body);
    assertTrue(body.contains("\"reference\":"), body);
    assertEquals(body.indexOf("\"properties\""), body.lastIndexOf("\"properties\""), body);
  }

  @Test
  void compile_withAModelledResultQuality_writesItIntoTheMeasurement() throws Exception {
    StaProperties properties =
        withModelled(
            modelled(
                OBSERVATION + ".resultQuality.accuracy", StaEntity.OBSERVATION, StaJsonType.ANY));

    String body =
        compiler
            .compile(
                measurementWith(
                    OBSERVATION + ".resultQuality.accuracy",
                    new ConvertNode(ConversionOp.TO_FLOAT, new CopyNode("$.acc"), null)),
                properties,
                SinkPort.THING_TREE)
            .plan()
            .body();

    assertTrue(body.contains("\"resultQuality\":{\"accuracy\":${"), body);
  }

  @Test
  void compile_withTheWholeResultQuality_isRejected() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    measurementWith(OBSERVATION + ".resultQuality", new CopyNode("$.q")),
                    KEYS,
                    SinkPort.THING_TREE));

    assertTrue(ex.getMessage().contains("resultQuality'"), ex.getMessage());
  }

  @Test
  void compile_withAFeatureOfInterestAndItsModelledPoint_rendersTheFeature() throws Exception {
    String body =
        compiler
            .compile(
                measurementWith(
                    concat(
                        creatableFeature(),
                        FEATURE + ".feature",
                        new GeoPointNode(new CopyNode("$.lon"), new CopyNode("$.lat")))),
                WITH_FEATURE_POINT,
                SinkPort.THING_TREE)
            .plan()
            .body();

    assertTrue(body.contains("\"FeatureOfInterest\":{"), body);
    assertTrue(body.contains("\"feature\":${"), body);
  }

  @Test
  void compile_withAFeatureOfInterestAndAModelledFeatureClass_nestsTheClass() throws Exception {
    StaProperties properties =
        withModelled(
            modelled(FEATURE + ".feature.station", StaEntity.FEATURE_OF_INTEREST, StaJsonType.ANY),
            modelled(FEATURE + ".feature.river", StaEntity.FEATURE_OF_INTEREST, StaJsonType.ANY));

    String body =
        compiler
            .compile(
                measurementWith(
                    concat(
                        creatableFeature(),
                        FEATURE + ".feature.station",
                        new CopyNode("$.station"),
                        FEATURE + ".feature.river",
                        new CopyNode("$.river"))),
                properties,
                SinkPort.THING_TREE)
            .plan()
            .body();

    assertTrue(body.contains("\"feature\":{\"station\":"), body);
    assertTrue(body.contains("\"river\":"), body);
  }

  @Test
  void compile_withAFeatureOfInterestWithoutItsFeature_isRejected() {
    // FROST refuses a FeatureOfInterest without its feature; refusing it here names the reason.
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    measurementWith(creatableFeature()), WITH_FEATURE_POINT, SinkPort.THING_TREE));

    assertTrue(ex.getMessage().contains("must map its feature"), ex.getMessage());
  }

  @Test
  void compile_withAFeatureOfInterestCreatableWithoutFeature_needsNoFeatureInItsCreateSet() {
    // The create set is name, description and encodingType; the feature rule reports itself.
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(measurementWith(creatableFeature()), KEYS, SinkPort.THING_TREE));

    assertFalse(ex.getMessage().contains("partially mapped"), ex.getMessage());
  }

  @Test
  void compile_intoTheObservationsPort_withAModelledFeature_rendersItUnderTheMeasurement()
      throws Exception {
    StaProperties properties =
        new StaProperties(
            List.of(),
            List.of(),
            List.of(),
            List.of(
                new FreeAttribute("thingReference", StaJsonType.ANY),
                new FreeAttribute("datastreamReference", StaJsonType.ANY)),
            List.of(
                modelled(FEATURE + ".feature", StaEntity.FEATURE_OF_INTEREST, StaJsonType.RAW_JSON),
                modelled(
                    OBSERVATION + ".resultQuality.accuracy",
                    StaEntity.OBSERVATION,
                    StaJsonType.ANY)));
    Map<String, ValueNode> fields = new LinkedHashMap<>(measurementMapping().fields());
    fields.put("$.resultQuality.accuracy", new CopyNode("$.acc"));
    fields.put("$.FeatureOfInterest.name", new ConstNode("Pegel", null));
    fields.put("$.FeatureOfInterest.description", new ConstNode("d", null));
    fields.put("$.FeatureOfInterest.encodingType", new ConstNode("application/geo+json", null));
    fields.put(
        "$.FeatureOfInterest.feature",
        new GeoPointNode(new CopyNode("$.lon"), new CopyNode("$.lat")));

    String body =
        compiler
            .compile(new MappingConfig(null, null, fields), properties, SinkPort.OBSERVATIONS)
            .plan()
            .body();

    assertTrue(body.contains("\"resultQuality\":{\"accuracy\":"), body);
    assertTrue(body.contains("\"FeatureOfInterest\":{"), body);
    assertTrue(body.contains("\"feature\":${"), body);
  }

  @Test
  void compile_withADatastreamReferenceAlone_rendersTheDatastream() throws Exception {
    // A bag attribute counts as writing the entity, like any other of its paths.
    String body =
        compiler
            .compile(
                mapping(
                    "$.properties.reference", new CopyNode("$.ref"),
                    "$.Datastreams[].properties.reference", new CopyNode("$.dsRef")),
                KEYS,
                SinkPort.THING_TREE)
            .plan()
            .body();

    assertTrue(body.contains("\"Datastreams\":[{\"properties\":{\"reference\":"), body);
  }

  // ─── Body templates ─────────────────────────────────────────────────────────

  @Test
  void anArraySourceFansOutEvenThoughEveryTargetPathCarriesEntityTierSelectors() throws Exception {
    // Every FROST target is compiled into a flat sta_* field, so the [] in Datastreams[]/
    // Observations[] are tier markers rather than arrays to preserve. Reading them as "the target
    // keeps its array level" would suppress the fan-out and the compile would fail on the array
    // source instead — the observations of one message must still explode into one record each.
    MappingConfig mapping =
        mapping(
            "$.properties.reference", new CopyNode("$.ref"),
            "$.datastreams[].properties.reference", new CopyNode("$.ref"),
            "$.datastreams[].observations[].result",
                new ConvertNode(
                    ConversionOp.TO_FLOAT,
                    new CopyNode("$.measurements[].measuredValues[].value"),
                    null),
            "$.datastreams[].observations[].phenomenonTime",
                new CopyNode("$.measurements[].measuredValues[].ts"));

    FrostCompilation compilation = compiler.compile(mapping, KEYS, SinkPort.THING_TREE);

    assertEquals("/measurements[*]/measuredValues", compilation.fork().recordPath());
    // The array-sourced fields read the forked element directly; the root-level one stays absolute.
    // Keyed on the rendered value rather than the flat key, whose index is an internal detail.
    List<String> values =
        compilation.flatProperties().stream().map(UpdateRecordProperty::value).toList();
    assertTrue(values.contains("/ts"), "the timestamp must read the forked element: " + values);
    assertTrue(
        values.contains("/__core_parent_0"),
        "the root-level reference must read its copy from ahead of the fork: " + values);
    assertEquals("/ref", compilation.fork().parentCopies().getFirst().value());
  }

  @Test
  void independentSiblingArraysAreRejectedOnTheFrostRouteToo() throws Exception {
    // FROST disables the target-side veto, so MORE rules reach the array-context collection than on
    // the record-shaped route — which makes sibling arrays strictly more likely here, not less. The
    // rejection must not live only on the PostGIS path.
    MappingConfig mapping =
        mapping(
            "$.properties.reference", new CopyNode("$.ref"),
            "$.datastreams[].observations[].phenomenonTime", new CopyNode("$.measurements[].ts"),
            "$.datastreams[].observations[].result", new CopyNode("$.alarms[].code"));

    FatalAdapterException error =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(mapping, KEYS, SinkPort.THING_TREE));

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, error.getErrorCode());
  }

  @Test
  void anArrayOfScalarsIsRejectedOnTheFrostRouteToo() throws Exception {
    // The natural user error on this route: pointing an Observation result at a bare scalar array.
    // ForkRecord's extract mode emits only RECORD elements and skips values silently, so accepting
    // this would deploy a flow that runs clean and writes nothing.
    MappingConfig mapping =
        mapping(
            "$.properties.reference", new CopyNode("$.ref"),
            "$.datastreams[].observations[].result", new CopyNode("$.temps[]"));

    FatalAdapterException error =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(mapping, KEYS, SinkPort.THING_TREE));

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, error.getErrorCode());
  }

  @Test
  void rejectsAFeatureOfInterestWithoutAnObservation() {
    MappingConfig mapping =
        mapping(
            "$.properties.reference", new CopyNode("$.ref"),
            "$.Datastreams[].properties.reference", new CopyNode("$.ref"),
            "$.Datastreams[].Observations[].FeatureOfInterest.name", new ConstNode("foi", null),
            "$.Datastreams[].Observations[].FeatureOfInterest.description",
                new ConstNode("d", null),
            "$.Datastreams[].Observations[].FeatureOfInterest.encodingType",
                new ConstNode("application/geo+json", null),
            "$.Datastreams[].Observations[].FeatureOfInterest.feature",
                new GeoPointNode(new CopyNode("$.lon"), new CopyNode("$.lat")));

    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> compiler.compile(mapping, WITH_FEATURE_POINT, SinkPort.THING_TREE));
    assertTrue(ex.getMessage().contains("requires a mapped Observation"), ex.getMessage());
  }

  @Test
  void rejectsAPartiallyMappedFeatureOfInterestCreateSet() {
    MappingConfig mapping =
        mapping(
            "$.properties.reference", new CopyNode("$.ref"),
            "$.Datastreams[].properties.reference", new CopyNode("$.ref"),
            "$.Datastreams[].Observations[].result", new CopyNode("$.temp"),
            "$.Datastreams[].Observations[].FeatureOfInterest.name", new ConstNode("foi", null));

    assertThrows(
        FatalAdapterException.class, () -> compiler.compile(mapping, KEYS, SinkPort.THING_TREE));
  }

  // ─── Flat properties ────────────────────────────────────────────────────────

  @Test
  void flatKeysFollowMappingInsertionOrder() throws Exception {
    FrostCompilation compilation =
        compiler.compile(lookupOnlyWithObservationMapping(), KEYS, SinkPort.THING_TREE);

    assertEquals(
        List.of("sta_0_reference", "sta_1_reference", "sta_2_result", "sta_3_phenomenontime"),
        compilation.plan().flatKeys());
    Map<String, ValueNode> flatFields = compilation.flatMapping().fields();
    assertEquals(
        compilation.plan().flatKeys().stream().map(key -> "$." + key).toList(),
        List.copyOf(flatFields.keySet()));
    assertEquals(
        new ConvertNode(ConversionOp.TO_FLOAT, new CopyNode("$.temp"), null),
        flatFields.get("$.sta_2_result"));
    assertEquals(new CopyNode("$.ts"), flatFields.get("$.sta_3_phenomenontime"));
  }

  // ─── Validation ─────────────────────────────────────────────────────────────

  @Test
  void preservesFreePropertiesAttributesNamedLikeNavigationEdges() throws Exception {
    StaProperties properties =
        new StaProperties(
            List.of(new KeyAttribute("reference"), new FreeAttribute("sensor", StaJsonType.ANY)),
            List.of(),
            List.of(new KeyAttribute("reference")),
            List.of());

    FrostCompilation compilation =
        compiler.compile(
            mapping(
                "$.properties.reference", new CopyNode("$.ref"),
                "$.properties.sensor", new CopyNode("$.sensor")),
            properties,
            SinkPort.THING_TREE);

    assertEquals(List.of("sta_0_reference", "sta_1_sensor"), compilation.plan().flatKeys());
    assertEquals(
        new CopyNode("$.sensor"), compilation.flatMapping().fields().get("$.sta_1_sensor"));
  }

  @Test
  void rejectsAPathOutsideTheCatalog() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    mapping(
                        "$.properties.reference", new CopyNode("$.ref"),
                        "$.serialNumber", new CopyNode("$.sn")),
                    KEYS,
                    SinkPort.THING_TREE));
    assertTrue(ex.getMessage().contains("$.serialNumber"));
  }

  @Test
  void rejectsAMappingWithoutTheThingMatchKey() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    mapping("$.name", new CopyNode("$.station")), KEYS, SinkPort.THING_TREE));
    assertTrue(ex.getMessage().contains("match key"));
  }

  @Test
  void rejectsAPartialThingCreateSet() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    mapping(
                        "$.properties.reference", new CopyNode("$.ref"),
                        "$.name", new CopyNode("$.station")),
                    KEYS,
                    SinkPort.THING_TREE));
    assertTrue(ex.getMessage().contains("$.description"));
  }

  @Test
  void rejectsAnObservationWithoutResult() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    mapping(
                        "$.properties.reference", new CopyNode("$.ref"),
                        "$.Datastreams[].properties.reference", new CopyNode("$.ref"),
                        "$.Datastreams[].Observations[].phenomenonTime", new CopyNode("$.ts")),
                    KEYS,
                    SinkPort.THING_TREE));
    assertTrue(ex.getMessage().contains("result"));
  }

  @Test
  void rejectsADatastreamTouchWithoutADatastreamKeyInTheStructure() {
    StaProperties noDsKey = StaProperties.ofKeys(List.of("reference"), List.of());
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(lookupOnlyWithObservationMapping(), noDsKey, SinkPort.THING_TREE));
    assertTrue(ex.getMessage().contains("Datastream"));
  }

  @Test
  void rejectsAPropertiesBagWithMoreThanOneMatchKey() {
    // A FROST entity has a single find-or-create identity — a bag with two keys is not a
    // representable state.
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () -> StaProperties.ofKeys(List.of("tenant", "station"), List.of()));
    assertTrue(ex.getMessage().contains("more than one key"));
  }

  @Test
  void rejectsABagAttributeNamedLikeThePropertiesBag() {
    // A key named 'properties' would render as properties.properties and shadow the bag itself —
    // rejected at the type boundary, never reaching the compiler.
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () -> StaProperties.ofKeys(List.of("properties"), List.of()));
    assertTrue(ex.getMessage().contains("must not be named 'properties'"));
  }

  @Test
  void aFreeBagAttributeDoesNotSatisfyAPartialCreateSet() {
    // A free bag attribute is OPTIONAL — it must not make a partially-mapped Thing create set look
    // complete; the missing create field is still rejected.
    StaProperties props =
        new StaProperties(
            List.of(new KeyAttribute("reference"), new FreeAttribute("owner", StaJsonType.ANY)),
            List.of(),
            List.of(),
            List.of());
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    mapping(
                        "$.properties.reference", new CopyNode("$.ref"),
                        "$.properties.owner", new CopyNode("$.owner"),
                        "$.name", new CopyNode("$.station")),
                    props,
                    SinkPort.THING_TREE));
    assertTrue(ex.getMessage().contains("$.description"));
  }

  @Test
  void rejectsAnUnsafeAttributeNameAtTheStaPropertiesBoundary() {
    // An unsafe attribute name can never inhabit a constructed StaProperties — it is rejected at
    // the
    // type boundary before it could reach the compiler, let alone a $filter URL.
    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () -> StaProperties.ofKeys(List.of("ref' or true"), List.of()));
    assertTrue(ex.getMessage().contains("unsafe properties attribute name"));
  }

  @Test
  void rejectsANullConstant() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compiler.compile(
                    mapping(
                        "$.properties.reference", new CopyNode("$.ref"),
                        "$.Datastreams[].Observations[].result", new ConstNode(null, null),
                        "$.Datastreams[].properties.reference", new CopyNode("$.ref")),
                    KEYS,
                    SinkPort.THING_TREE));
    assertTrue(ex.getMessage().contains("null constant"));
  }

  // ─── ANY-typed result placeholder branches ───────────────────────────────────

  private String observationResult(ValueNode resultNode) throws Exception {
    FrostCompilation compilation =
        compiler.compile(
            mapping(
                "$.properties.reference", new CopyNode("$.ref"),
                "$.Datastreams[].properties.reference", new CopyNode("$.ref"),
                "$.Datastreams[].Observations[].result", resultNode),
            KEYS,
            SinkPort.THING_TREE);
    // The measurement is nested in the one port body now, so the placeholder ends at the next key
    // or at the end of the Observation object.
    String body = compilation.plan().body();
    int start = body.indexOf("\"result\":") + "\"result\":".length();
    int end = start;
    int depth = 0;
    while (end < body.length()) {
      char c = body.charAt(end);
      if (c == '{' || c == '[') {
        depth++;
      } else if (c == '}' || c == ']') {
        if (depth == 0) {
          break;
        }
        depth--;
      } else if (c == ',' && depth == 0) {
        break;
      }
      end++;
    }
    return body.substring(start, end);
  }

  @Test
  void anyResultFromANumericConvertRendersUnquoted() throws Exception {
    String placeholder =
        observationResult(new ConvertNode(ConversionOp.TO_FLOAT, new CopyNode("$.temp"), null));
    assertEquals("${sta_2_result:isEmpty():ifElse('null', ${sta_2_result})}", placeholder);
  }

  @Test
  void anyResultFromANumberConstRendersUnquoted() throws Exception {
    assertEquals(
        "${sta_2_result:isEmpty():ifElse('null', ${sta_2_result})}",
        observationResult(new ConstNode(42, null)));
  }

  @Test
  void anyResultFromABooleanConstRendersUnquoted() throws Exception {
    assertEquals(
        "${sta_2_result:isEmpty():ifElse('null', ${sta_2_result})}",
        observationResult(new ConstNode(true, null)));
  }

  @Test
  void anyResultFromATemporalConvertRendersQuoted() throws Exception {
    // Both temporal ops yield text; unquoted they would emit bare ISO characters into the entity
    // body, which is invalid JSON and only surfaces when FROST rejects the ingest.
    String quoted = "\"${sta_2_result:escapeJson()}\"";
    assertEquals(
        quoted,
        observationResult(
            new ConvertNode(ConversionOp.TO_DATE_TIME, new CopyNode("$.ts"), "yyyy-MM-dd")));
    assertEquals(
        quoted,
        observationResult(
            new ConvertNode(ConversionOp.TO_DATE, new CopyNode("$.ts"), "yyyy-MM-dd")));
  }

  @Test
  void anyResultFromAUuidConvertRendersQuoted() throws Exception {
    // toUuid sits beside the numeric ops in the compiler but yields text, so grouping it with them
    // would emit a bare UUID and break the entity body.
    assertEquals(
        "\"${sta_2_result:escapeJson()}\"",
        observationResult(new ConvertNode(ConversionOp.TO_UUID, new CopyNode("$.raw"), null)));
  }

  @Test
  void anyResultFromATypedCopyRendersALiteralOfItsTypeUnquoted() throws Exception {
    // The attribute holds text, so the type is checked again at runtime: a value that breaks its
    // declared type is quoted, which keeps the body valid JSON.
    String quoted = "${sta_2_result:escapeJson():prepend('\"'):append('\"')}";
    assertEquals(
        "${sta_2_result:isEmpty():ifElse('null', ${sta_2_result:matches("
            + "'-?(0|[1-9][0-9]*)([.][0-9]+)?([eE][-+]?[0-9]+)?'):ifElse(${sta_2_result}, "
            + quoted
            + ")})}",
        observationResult(new CopyNode("$.temp", CopyValueType.NUMBER)));
    assertEquals(
        "${sta_2_result:isEmpty():ifElse('null', ${sta_2_result:matches("
            + "'-?(0|[1-9][0-9]*)'):ifElse(${sta_2_result}, "
            + quoted
            + ")})}",
        observationResult(new CopyNode("$.count", CopyValueType.INTEGER)));
    assertEquals(
        "${sta_2_result:isEmpty():ifElse('null', ${sta_2_result:matches("
            + "'true|false'):ifElse(${sta_2_result}, "
            + quoted
            + ")})}",
        observationResult(new CopyNode("$.alarm", CopyValueType.BOOLEAN)));
    assertEquals(
        "${sta_2_result:isEmpty():ifElse('null', ${sta_2_result:matches("
            + "'-?(0|[1-9][0-9]*)([.][0-9]+)?([eE][-+]?[0-9]+)?|true|false'):ifElse(${sta_2_result}, "
            + quoted
            + ")})}",
        observationResult(new CopyNode("$.value", CopyValueType.ANY)));
  }

  /** Evaluated through NiFi's own EL parser, as the flow evaluates the placeholder. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "Number  | 21.5  | 21.5",
        "Number  | -1e3  | -1e3",
        "Number  | abc   | \"abc\"",
        "Number  | 007   | \"007\"",
        "Integer | 42    | 42",
        "Integer | 4.2   | \"4.2\"",
        "Boolean | true  | true",
        "Boolean | TRUE  | \"TRUE\"",
        "Number  | ''    | null",
        "Any     | 21.5  | 21.5",
        "Any     | -3    | -3",
        "Any     | true  | true",
        "Any     | false | false",
        "Any     | abc   | \"abc\"",
        "Any     | 007   | \"007\"",
        "Any     | True  | \"True\"",
        "Any     | 1 2   | \"1 2\"",
        "Any     | a\"b  | \"a\\\"b\"",
        "Any     | ''    | null"
      })
  void anyResultFromATypedCopyGivesValidJsonForEveryValue(
      String valueType, String value, String json) throws Exception {
    String placeholder =
        observationResult(new CopyNode("$.v", CopyValueType.fromJsonName(valueType).orElseThrow()));

    String rendered =
        Query.prepare(placeholder)
            .evaluateExpressions(
                new StandardEvaluationContext(Map.of("sta_2_result", value)), null);

    assertEquals(json, rendered);
  }

  @Test
  void anyResultFromACopyRendersQuotedString() throws Exception {
    // A copy is a string source: the ANY placeholder must quote+escape it (unquoted would be
    // invalid JSON for a text result).
    assertEquals("\"${sta_2_result:escapeJson()}\"", observationResult(new CopyNode("$.reading")));
  }

  @Test
  void anyResultFromAStringConstRendersQuoted() throws Exception {
    assertEquals("\"${sta_2_result:escapeJson()}\"", observationResult(new ConstNode("ok", null)));
  }

  // ─── Byte-deterministic ordering ─────────────────────────────────────────────

}
