/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.flow.stage.transform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.nifi.flow.stage.sink.FrostSinkAuth;
import de.civitascore.configadapter.nifi.flow.stage.sink.FrostSinkSpec;
import de.civitascore.configadapter.nifi.flow.stage.sink.FrostSinkStage;
import de.civitascore.configadapter.nifi.flow.stage.sink.PostgisSinkSpec;
import de.civitascore.configadapter.nifi.flow.stage.sink.PostgisSinkStage;
import de.civitascore.configadapter.nifi.graph.PipelineGraph.GraphNode;
import de.civitascore.configadapter.nifi.mapping.FrostMappingCompiler.StaProperties;
import de.civitascore.configadapter.nifi.mapping.MappingConfigParser;
import de.civitascore.configadapter.nifi.mapping.RecordPathCompiler;
import de.civitascore.configadapter.nifi.mapping.SinkPort;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MappingNodeTypeTest {

  private final MappingNodeType mappingNodeType =
      new MappingNodeType(new MappingConfigParser(), new RecordPathCompiler());
  private final FrostSinkStage envelopeSink =
      new FrostSinkStage("https://frost.example/FROST", FrostSinkAuth.basicAuth("frost", "secret"));

  private static final String REF_1 =
      "urn:core:dataset:d:mapping:c:a71c28f9-da26-8f55-a930-a2872ecb24fa:1.0.0";
  private static final String REF_2 =
      "urn:core:dataset:d:mapping:c:007c13d1-2e63-8a72-baac-d2720256dc0b:1.0.0";
  private static final String REF_3 =
      "urn:core:dataset:d:mapping:c:0ce752c2-bbc2-8895-9d5d-1a9c3d6a7876:1.0.0";

  private static final String STRUCTURE_A =
      "urn:core:platform:civitas:datastructure:common:f7c1d4fd-2c6e-8b7b-985a-5f13c16b432c:1.0.0";
  private static final String STRUCTURE_B =
      "urn:core:platform:civitas:datastructure:common:de96c47e-bb88-87c7-becf-ee40109662ce:1.0.0";
  private static final String STRUCTURE_B_V2 =
      "urn:core:platform:civitas:datastructure:common:de96c47e-bb88-87c7-becf-ee40109662ce:2.0.0";
  private static final String STRUCTURE_B_ROOT_ELEMENT =
      "urn:core:platform:civitas:element:common:de96c47e-bb88-87c7-becf-ee40109662ce:1.0.0";

  private static GraphNode mappingNode(String id, String mappingRef) {
    return new GraphNode(id, "mapping", null, null, null, mappingRef, null);
  }

  /** A mapping document ({@code fields} only). */
  private static Map<String, Object> mappingDoc(Map<String, Object> fields) {
    return Map.of("fields", fields);
  }

  /** A mapping document that declares the structures it reads and writes. */
  private static Map<String, Object> mappingDoc(
      String source, String target, Map<String, Object> fields) {
    return Map.of("source", source, "target", target, "fields", fields);
  }

  @Test
  void mappedFrostSinkWithoutTargetStructureIsRejected() {
    // The FROST compiler derives match keys from the mapping's target structure — a datasink
    // without it cannot deploy a mapped flow, only a passthrough.
    GraphNode mapping = mappingNode("m1", REF_1);
    Map<String, Map<String, Object>> artifacts =
        Map.of(REF_1, mappingDoc(Map.of("$.properties.reference", "$.ref")));

    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                mappingNodeType.compile(
                    List.of(mapping),
                    envelopeSink,
                    new FrostSinkSpec("1", SinkPort.THING_TREE, null),
                    artifacts));
    assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
  }

  @Test
  void mappingChainBeforeAFrostSinkCompilesIntermediatesAsRecordTransforms() throws Exception {
    // Earlier mappings of a chain are ordinary record transformations; only the last one compiles
    // against the FROST catalog.
    GraphNode first = mappingNode("m1", REF_1);
    GraphNode last = mappingNode("m2", REF_2);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1, mappingDoc(Map.of("$.stationName", "$.raw")),
            REF_2, mappingDoc(Map.of("$.properties.reference", "$.stationName")));

    var compilation =
        mappingNodeType.compile(
            List.of(first, last),
            envelopeSink,
            new FrostSinkSpec(
                "1", SinkPort.THING_TREE, StaProperties.ofKeys(List.of("reference"), List.of())),
            artifacts);

    assertEquals(2, compilation.units().size());
  }

  @Test
  void mappingNodeWithoutRefIsRejected() {
    // A wired mapping node that carries no mappingRef is a corrupted payload — it must not deploy
    // untransformed.
    GraphNode mapping = mappingNode("m1", null);

    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                mappingNodeType.compile(
                    List.of(mapping),
                    envelopeSink,
                    new FrostSinkSpec(
                        "1",
                        SinkPort.THING_TREE,
                        StaProperties.ofKeys(List.of("reference"), List.of())),
                    Map.of()));
    assertEquals(AdapterErrorCode.NIFI_TEMPLATE_ERROR, ex.getErrorCode());
  }

  @Test
  void handoverNamingTheRootElementOfTheStructureDeploysUnchanged() throws Exception {
    // A grouping and its root Element share UUID and version, so they describe one shape. Comparing
    // the URNs verbatim would fail a correct deploy whose mappings name the two sides differently.
    GraphNode first = mappingNode("m1", REF_1);
    GraphNode last = mappingNode("m2", REF_2);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1, mappingDoc(STRUCTURE_A, STRUCTURE_B_ROOT_ELEMENT, Map.of("$.name", "$.raw")),
            REF_2,
                mappingDoc(STRUCTURE_B, STRUCTURE_A, Map.of("$.properties.reference", "$.name")));

    var compilation =
        mappingNodeType.compile(
            List.of(first, last),
            envelopeSink,
            new FrostSinkSpec(
                "1", SinkPort.THING_TREE, StaProperties.ofKeys(List.of("reference"), List.of())),
            artifacts);

    assertEquals(2, compilation.units().size());
  }

  @Test
  void aFanOutWhoseKeyColumnsAllSitAboveTheArrayIsRejected() {
    // With a key the sink writes UPSERT, and PutDatabaseRecord batches each record as its own ON
    // CONFLICT DO UPDATE — so N elements sharing the parent's key overwrite each other down to one
    // row, last element winning, with no failure route and no bulletin.
    GraphNode mapping = mappingNode("m1", REF_1);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1,
            mappingDoc(Map.of("$.stationid", "$.stationid", "$.value", "$.measurements[].value")));

    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                mappingNodeType.compile(
                    List.of(mapping),
                    new PostgisSinkStage(null),
                    new PostgisSinkSpec("readings", List.of("stationid")),
                    artifacts));

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    assertTrue(ex.getMessage().contains("every primary-key column"), ex.getMessage());
  }

  @Test
  void aFanOutWhoseKeyColumnSitsOnAnOuterArrayIsRejected() {
    // Every reading of one station shares the station's id, so the readings overwrite each other.
    GraphNode mapping = mappingNode("m1", REF_1);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1,
            mappingDoc(
                Map.of(
                    "$.stationid", "$.stations[].id",
                    "$.readingid", "$.stations[].readings[].id")));

    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                mappingNodeType.compile(
                    List.of(mapping),
                    new PostgisSinkStage(null),
                    new PostgisSinkSpec("readings", List.of("stationid")),
                    artifacts));

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    assertTrue(ex.getMessage().contains("every primary-key column"), ex.getMessage());
  }

  @Test
  void aFanOutWhoseConcatKeyReadsOnlyOuterArrayFieldsIsRejected() {
    // Every reading of one station would share the key built from the station's fields.
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () -> compileConcatKey("$.stations[].id", "$.stations[].code"));

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    assertTrue(ex.getMessage().contains("every primary-key column"), ex.getMessage());
  }

  @Test
  void aFanOutWhoseConcatKeyReadsOneElementFieldCompiles() throws Exception {
    // The counterpart: one input from inside the forked array makes the key distinct per row.
    assertEquals(
        1, compileConcatKey("$.stations[].id", "$.stations[].readings[].id").units().size());
  }

  private MappingNodeType.Compilation compileConcatKey(String first, String second)
      throws FatalAdapterException {
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1,
            mappingDoc(
                Map.of(
                    "$.key",
                    Map.of("op", "concat", "separator", "-", "inputs", List.of(first, second)),
                    "$.value",
                    "$.stations[].readings[].value")));
    return mappingNodeType.compile(
        List.of(mappingNode("m1", REF_1)),
        new PostgisSinkStage(null),
        new PostgisSinkSpec("readings", List.of("key")),
        artifacts);
  }

  @Test
  void aFanOutWithOneElementLevelKeyColumnCompiles() throws Exception {
    // The counterpart: one key column read from below the array makes the rows distinct, which is
    // the shape the IT deploys.
    GraphNode mapping = mappingNode("m1", REF_1);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1,
            mappingDoc(
                Map.of(
                    "$.stationid", "$.stationid",
                    "$.measured_at", "$.measurements[].ts",
                    "$.value", "$.measurements[].value")));

    var compilation =
        mappingNodeType.compile(
            List.of(mapping),
            new PostgisSinkStage(null),
            new PostgisSinkSpec("readings", List.of("stationid", "measured_at")),
            artifacts);

    assertEquals(1, compilation.units().size());
  }

  @Test
  void aFanOutThatLeavesTheKeyColumnUnmappedIsRejected() {
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compileChainIntoKey(
                    "readingid",
                    Map.of("$.stationid", "$.stationid", "$.value", "$.readings[].value")));

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    assertTrue(ex.getMessage().contains("every primary-key column"), ex.getMessage());
  }

  @Test
  void aChainWhoseLaterNodeMapsTheKeyFromAnElementOfTheEarlierFanOutCompiles() throws Exception {
    var compilation =
        compileChainIntoKey(
            "readingid",
            Map.of("$.rid", "$.readings[].id", "$.value", "$.readings[].value"),
            Map.of("$.readingid", "$.rid", "$.value", "$.value"));

    assertEquals(2, compilation.units().size());
  }

  @Test
  void aChainWhoseLaterNodeMapsTheKeyFromAParentFieldOfTheEarlierFanOutIsRejected() {
    // Every reading of the batch would carry the station's id as its key.
    FatalAdapterException ex =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compileChainIntoKey(
                    "readingid",
                    Map.of("$.rid", "$.stationid", "$.value", "$.readings[].value"),
                    Map.of("$.readingid", "$.rid", "$.value", "$.value")));

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    assertTrue(ex.getMessage().contains("every primary-key column"), ex.getMessage());
  }

  @SafeVarargs
  private MappingNodeType.Compilation compileChainIntoKey(
      String keyColumn, Map<String, Object>... fieldsPerNode) throws FatalAdapterException {
    List<String> refs = List.of(REF_1, REF_2, REF_3);
    Map<String, Map<String, Object>> artifacts = new HashMap<>();
    List<GraphNode> nodes = new ArrayList<>();
    for (int i = 0; i < fieldsPerNode.length; i++) {
      artifacts.put(refs.get(i), mappingDoc(fieldsPerNode[i]));
      nodes.add(mappingNode("m" + i, refs.get(i)));
    }
    return mappingNodeType.compile(
        nodes,
        new PostgisSinkStage(null),
        new PostgisSinkSpec("readings", List.of(keyColumn)),
        artifacts);
  }

  private FatalAdapterException compileExpectingRejection(
      Map<String, Map<String, Object>> artifacts, GraphNode... nodes) {
    return assertThrows(
        FatalAdapterException.class,
        () ->
            mappingNodeType.compile(
                List.of(nodes),
                envelopeSink,
                new FrostSinkSpec(
                    "1",
                    SinkPort.THING_TREE,
                    StaProperties.ofKeys(List.of("reference"), List.of())),
                artifacts));
  }

  @Test
  void aChainWhoseNeighboursDisagreeOnTheStructureBetweenThemIsRejected() {
    GraphNode first = mappingNode("m1", REF_1);
    GraphNode last = mappingNode("m2", REF_2);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1, mappingDoc(STRUCTURE_A, STRUCTURE_B, Map.of("$.name", "$.raw")),
            REF_2,
                mappingDoc(STRUCTURE_A, STRUCTURE_B, Map.of("$.properties.reference", "$.name")));

    FatalAdapterException ex = compileExpectingRejection(artifacts, first, last);

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    // Asserted on the message, not the code alone: four other compilers share NIFI_MAPPING_ERROR,
    // so the code by itself would stay green if this check were dropped entirely.
    assertTrue(ex.getMessage().contains("mapping node 'm2'"), ex.getMessage());
  }

  @Test
  void aNewStructureVersionBetweenTwoNodesIsRejected() {
    // A version bump is a different shape, so a comparison that ignored the version would pass.
    GraphNode first = mappingNode("m1", REF_1);
    GraphNode last = mappingNode("m2", REF_2);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1, mappingDoc(STRUCTURE_A, STRUCTURE_B_V2, Map.of("$.name", "$.raw")),
            REF_2,
                mappingDoc(STRUCTURE_B, STRUCTURE_A, Map.of("$.properties.reference", "$.name")));

    FatalAdapterException ex = compileExpectingRejection(artifacts, first, last);

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    assertTrue(ex.getMessage().contains("mapping node 'm2'"), ex.getMessage());
  }

  @Test
  void aBreakInTheSecondPairOfAThreeNodeChainIsRejected() {
    // The first pair matching must not end the walk, and the reported node must be the offending
    // one — a loop that only ever checks pair one stays green on every two-node fixture.
    GraphNode first = mappingNode("m1", REF_1);
    GraphNode second = mappingNode("m2", REF_2);
    GraphNode third = mappingNode("m3", REF_3);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1, mappingDoc(STRUCTURE_A, STRUCTURE_B, Map.of("$.name", "$.raw")),
            REF_2, mappingDoc(STRUCTURE_B, STRUCTURE_A, Map.of("$.label", "$.name")),
            REF_3,
                mappingDoc(STRUCTURE_B, STRUCTURE_A, Map.of("$.properties.reference", "$.label")));

    FatalAdapterException ex = compileExpectingRejection(artifacts, first, second, third);

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    assertTrue(ex.getMessage().contains("mapping node 'm3'"), ex.getMessage());
  }

  @Test
  void aDownstreamNodeWithoutASourceStructureIsRejectedWhenTheUpstreamDeclaresOne() {
    // The editor writes both URNs or neither, so a half-declared pair is a corrupt payload, not a
    // legacy one — and its paths are as unverifiable as an outright mismatch.
    GraphNode first = mappingNode("m1", REF_1);
    GraphNode last = mappingNode("m2", REF_2);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1, mappingDoc(STRUCTURE_A, STRUCTURE_B, Map.of("$.name", "$.raw")),
            REF_2, mappingDoc(Map.of("$.properties.reference", "$.name")));

    FatalAdapterException ex = compileExpectingRejection(artifacts, first, last);

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    assertTrue(ex.getMessage().contains("no source structure"), ex.getMessage());
  }

  @Test
  void anUpstreamNodeWithoutATargetStructureIsRejectedWhenTheDownstreamDeclaresOne() {
    // The mirror case, which a single null-check on the downstream side alone would let through.
    GraphNode first = mappingNode("m1", REF_1);
    GraphNode last = mappingNode("m2", REF_2);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1, mappingDoc(Map.of("$.name", "$.raw")),
            REF_2,
                mappingDoc(STRUCTURE_B, STRUCTURE_A, Map.of("$.properties.reference", "$.name")));

    FatalAdapterException ex = compileExpectingRejection(artifacts, first, last);

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, ex.getErrorCode());
    assertTrue(ex.getMessage().contains("no target structure"), ex.getMessage());
  }

  @Test
  void aChainThatHandsOverTheSameStructureCompiles() throws Exception {
    GraphNode first = mappingNode("m1", REF_1);
    GraphNode last = mappingNode("m2", REF_2);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1, mappingDoc(STRUCTURE_A, STRUCTURE_B, Map.of("$.name", "$.raw")),
            REF_2,
                mappingDoc(STRUCTURE_B, STRUCTURE_A, Map.of("$.properties.reference", "$.name")));

    var compilation =
        mappingNodeType.compile(
            List.of(first, last),
            envelopeSink,
            new FrostSinkSpec(
                "1", SinkPort.THING_TREE, StaProperties.ofKeys(List.of("reference"), List.of())),
            artifacts);

    assertEquals(2, compilation.units().size());
  }

  @Test
  void aChainWithoutDeclaredStructuresStillCompiles() throws Exception {
    // The URNs are optional on a mapping, so a chain that declares none must keep deploying.
    GraphNode first = mappingNode("m1", REF_1);
    GraphNode last = mappingNode("m2", REF_2);
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            REF_1, mappingDoc(Map.of("$.stationName", "$.raw")),
            REF_2, mappingDoc(Map.of("$.properties.reference", "$.stationName")));

    var compilation =
        mappingNodeType.compile(
            List.of(first, last),
            envelopeSink,
            new FrostSinkSpec(
                "1", SinkPort.THING_TREE, StaProperties.ofKeys(List.of("reference"), List.of())),
            artifacts);

    assertEquals(2, compilation.units().size());
  }
}
