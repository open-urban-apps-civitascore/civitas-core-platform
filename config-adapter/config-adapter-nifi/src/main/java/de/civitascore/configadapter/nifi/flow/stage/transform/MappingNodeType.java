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

import com.fasterxml.jackson.databind.ObjectMapper;
import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.model.dataset.CoreUrn;
import de.civitascore.configadapter.nifi.flow.stage.MappingSupport;
import de.civitascore.configadapter.nifi.flow.stage.SinkStage;
import de.civitascore.configadapter.nifi.flow.stage.TransformNodeType;
import de.civitascore.configadapter.nifi.flow.stage.sink.FrostSinkSpec;
import de.civitascore.configadapter.nifi.flow.stage.sink.PostgisSinkSpec;
import de.civitascore.configadapter.nifi.flow.stage.sink.SinkSpec;
import de.civitascore.configadapter.nifi.graph.NodeKind;
import de.civitascore.configadapter.nifi.graph.PipelineGraph.GraphNode;
import de.civitascore.configadapter.nifi.mapping.CompiledTransform;
import de.civitascore.configadapter.nifi.mapping.ForkPlan;
import de.civitascore.configadapter.nifi.mapping.FrostMappingCompiler;
import de.civitascore.configadapter.nifi.mapping.JsltMappingCompiler;
import de.civitascore.configadapter.nifi.mapping.MappingConfig;
import de.civitascore.configadapter.nifi.mapping.MappingConfigParser;
import de.civitascore.configadapter.nifi.mapping.RecordPathCompiler;
import de.civitascore.configadapter.nifi.mapping.ValueNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The mapping node kind: resolves each node's {@code mappingRef} against the trigger's artifacts
 * and compiles the chain to JSLT (directly for a records sink, or via the flat fields of the FROST
 * mapping compiler for a mapped FROST sink). For a FROST sink the intermediate mappings stay plain
 * record transforms while the LAST mapping targets the sink's Thing-shaped structure and compiles
 * into flat intermediate fields plus the entity plan the sink's build half turns into its
 * find-or-create chain.
 */
public final class MappingNodeType implements TransformNodeType {

  private final ObjectMapper mapper = new ObjectMapper();
  private final MappingConfigParser mappingConfigParser;
  private final FrostMappingCompiler frostMappingCompiler;

  /**
   * Creates the mapping kind.
   *
   * @param mappingConfigParser the mapping parser
   * @param recordPathCompiler the RecordPath compiler
   */
  public MappingNodeType(
      MappingConfigParser mappingConfigParser, RecordPathCompiler recordPathCompiler) {
    this.mappingConfigParser = mappingConfigParser;
    this.frostMappingCompiler = new FrostMappingCompiler(recordPathCompiler);
  }

  @Override
  public NodeKind kind() {
    return NodeKind.MAPPING;
  }

  @Override
  public Compilation compile(
      List<GraphNode> ownNodes,
      SinkStage<?> sink,
      SinkSpec sinkSpec,
      Map<String, Map<String, Object>> artifacts)
      throws FatalAdapterException {
    List<MappingConfig> mappingConfigs = parse(ownNodes, artifacts);
    if (sink.mappingSupport() == MappingSupport.NONE) {
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_TEMPLATE_ERROR, sink.mappingRejectionMessage());
    }
    requireChainedStructures(ownNodes, mappingConfigs);
    if (sink.mappingSupport() == MappingSupport.ENVELOPE) {
      return compileForFrost(mappingConfigs, sink, sinkSpec, artifacts);
    }
    List<CompiledTransform> units = new ArrayList<>();
    // Each node compiles in isolation, against the paths it was authored with: nothing here derives
    // the shape its predecessor emits. So a second node deriving its own fan-out is blind to one an
    // earlier node already applied, and its fan-out reads an array the record has lost. That shape
    // is unreachable while both nodes declare structure URNs — a node that fans out has no array
    // target, so its declared target is flat and the handover rule forces the next node's source
    // to be that flat structure — but nothing enforces it on the undeclared path. It fails loudly
    // there (the empty fan-out routes the record to the failure route), so it is left to the
    // chain-shape refactoring rather than papered over with a third rule saying what two already
    // imply.
    int last = mappingConfigs.size() - 1;
    for (int i = 0; i <= last; i++) {
      MappingConfig config = mappingConfigs.get(i);
      boolean tableRows = i == last && sinkSpec instanceof PostgisSinkSpec;
      units.add(compiler(config, artifacts).compile(config, sink.geometryEncoding(), tableRows));
    }
    requireElementLevelKey(mappingConfigs, sinkSpec);
    return new Compilation(units, null);
  }

  /**
   * The last mapping targets the sink's Thing-shaped structure; the ones before it are ordinary
   * record transformations between structures. The last one compiles to the flat fields that the
   * sink's find-or-create chain reads.
   */
  private Compilation compileForFrost(
      List<MappingConfig> mappingConfigs,
      SinkStage<?> sink,
      SinkSpec sinkSpec,
      Map<String, Map<String, Object>> artifacts)
      throws FatalAdapterException {
    if (!(sinkSpec instanceof FrostSinkSpec frost) || frost.staProperties() == null) {
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_TEMPLATE_ERROR,
          "a mapped FROST pipeline requires the mapping's target data structure on the FROST"
              + " datasink; re-publish the dataset");
    }
    List<CompiledTransform> units = new ArrayList<>();
    for (MappingConfig config : mappingConfigs.subList(0, mappingConfigs.size() - 1)) {
      units.add(compiler(config, artifacts).compile(config, sink.geometryEncoding(), false));
    }
    FrostMappingCompiler.FrostCompilation compilation =
        frostMappingCompiler.compile(mappingConfigs.getLast(), frost.staProperties(), frost.port());
    MappingConfig flat = compilation.flatMapping();
    units.add(compiler(flat, artifacts).compile(flat, sink.geometryEncoding(), false));
    return new Compilation(units, compilation.plan());
  }

  private static JsltMappingCompiler compiler(
      MappingConfig config, Map<String, Map<String, Object>> artifacts) {
    return new JsltMappingCompiler(config.source() == null ? null : artifacts.get(config.source()));
  }

  /**
   * Rejects a fan-out whose rows all carry the same primary key. With a key the sink writes UPSERT
   * keyed on it, and {@code PutDatabaseRecord} batches each record as its own {@code ON CONFLICT DO
   * UPDATE}: N elements sharing one key overwrite each other down to a single row, last element
   * winning, with no failure route and no error — the batching is what keeps Postgres from raising
   * its usual "cannot affect row a second time".
   *
   * <p>A key column is element-level when its value comes from below the forked array, see {@link
   * ForkPlan#readsAnElement}. The node that fans out can come before the node that writes the key,
   * so the key column is traced back through the rules of the later nodes to the node that fans
   * out.
   */
  private static void requireElementLevelKey(List<MappingConfig> chain, SinkSpec sinkSpec)
      throws FatalAdapterException {
    if (!(sinkSpec instanceof PostgisSinkSpec postgis) || postgis.primaryKeyColumns().isEmpty()) {
      return;
    }
    List<String> keyColumns = postgis.primaryKeyColumns();
    for (int node = 0; node < chain.size(); node++) {
      ForkPlan fork = ForkPlan.forMapping(chain.get(node));
      int forkingNode = node;
      if (fork.required()
          && keyColumns.stream().noneMatch(key -> readsAnElement(fork, chain, forkingNode, key))) {
        throw new FatalAdapterException(
            AdapterErrorCode.NIFI_MAPPING_ERROR,
            "the fan-out over '"
                + fork.recordPath()
                + "' writes one row per element, but every primary-key column ("
                + String.join(", ", keyColumns)
                + ") is mapped from outside that array, so all rows would share one key and"
                + " overwrite each other down to one; map a field from below the array onto a key"
                + " column");
      }
    }
  }

  private static boolean readsAnElement(
      ForkPlan fork, List<MappingConfig> chain, int forkingNode, String column) {
    List<String> paths = List.of("$." + column);
    for (int node = chain.size() - 1; node > forkingNode; node--) {
      Map<String, ValueNode> fields = chain.get(node).fields();
      paths =
          paths.stream()
              .map(fields::get)
              .filter(Objects::nonNull)
              .flatMap(rule -> rule.sourcePaths().stream())
              .toList();
    }
    Map<String, ValueNode> fields = chain.get(forkingNode).fields();
    return paths.stream()
        .map(fields::get)
        .anyMatch(rule -> rule != null && fork.readsAnElement(rule));
  }

  /**
   * Rejects a chain whose neighbours disagree on the structure between them. Each node compiles
   * against the paths it was authored with, never against the shape its predecessor actually emits,
   * so a stale declaration is not recoverable at runtime: paths resolve against nothing, and an
   * array selector makes the fan-out target an array the record no longer has.
   *
   * <p>Compared through {@link CoreUrn#sameStructureVersion}, not on the URN string. A version bump
   * is a different shape and does fail — the downstream node's paths were authored against the old
   * one.
   *
   * <p>A pair that declares neither URN is left alone: they are optional on a mapping. One side
   * declaring is rejected because the handover cannot be verified at all — the editor writes both
   * URNs or neither, but a chain half-migrated by editing only one node reaches this too.
   */
  private static void requireChainedStructures(
      List<GraphNode> ownNodes, List<MappingConfig> configs) throws FatalAdapterException {
    for (int i = 1; i < configs.size(); i++) {
      String upstreamTarget = configs.get(i - 1).target();
      String ownSource = configs.get(i).source();
      if (upstreamTarget == null && ownSource == null) {
        continue;
      }
      if (upstreamTarget == null || ownSource == null) {
        throw new FatalAdapterException(
            AdapterErrorCode.NIFI_MAPPING_ERROR,
            "mapping node '"
                + ownNodes.get(i).id()
                + "' declares "
                + describe("source", ownSource)
                + " while the preceding node '"
                + ownNodes.get(i - 1).id()
                + "' declares "
                + describe("target", upstreamTarget)
                + ": the handover between them cannot be verified; re-open both mappings and save"
                + " them again");
      }
      if (!CoreUrn.sameStructureVersion(upstreamTarget, ownSource)) {
        throw new FatalAdapterException(
            AdapterErrorCode.NIFI_MAPPING_ERROR,
            "mapping node '"
                + ownNodes.get(i).id()
                + "' reads structure '"
                + ownSource
                + "' but the preceding node '"
                + ownNodes.get(i - 1).id()
                + "' writes '"
                + upstreamTarget
                + "': its paths would resolve against a shape the chain never produces; re-open the"
                + " mapping and rebuild it against the current structure");
      }
    }
  }

  private static String describe(String side, String structure) {
    if (structure == null) {
      return "no " + side + " structure";
    }
    return side + " structure '" + structure + "'";
  }

  /**
   * Resolves each node's {@code mappingRef} against the trigger's artifacts and parses the mapping
   * document, in flow order. A wired mapping node with no ref is a corrupted payload that would
   * otherwise deploy untransformed.
   */
  private List<MappingConfig> parse(
      List<GraphNode> ownNodes, Map<String, Map<String, Object>> artifacts)
      throws FatalAdapterException {
    List<MappingConfig> configs = new ArrayList<>();
    for (GraphNode node : ownNodes) {
      String ref = node.mappingRef();
      if (ref == null || ref.isBlank()) {
        throw new FatalAdapterException(
            AdapterErrorCode.NIFI_TEMPLATE_ERROR, "mapping node has no mappingRef");
      }
      configs.add(mappingConfigParser.parse(mapper.valueToTree(artifacts.get(ref))));
    }
    return configs;
  }
}
