/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.graph;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The parsed CORE Pipeline graph carried in {@code dataPipelines[].data} — the clean {@code
 * nodes}/{@code edges} document, the authoritative description of the pipeline's data flow.
 * Construction enforces only payload integrity (node ids, edge endpoints); the flow semantics —
 * source/sink/transform extraction, positions, trigger binding — are derived by {@link FlowPath}
 * over the {@link NodeKind} vocabulary.
 *
 * @param nodes the graph nodes
 * @param edges the graph edges
 */
public record PipelineGraph(List<GraphNode> nodes, List<GraphEdge> edges) {

  public PipelineGraph {
    nodes = List.copyOf(Objects.requireNonNull(nodes, "nodes"));
    edges = List.copyOf(Objects.requireNonNull(edges, "edges"));
    // Graph-integrity checks run at construction so a corrupt payload always fails loud, regardless
    // of what a caller later derives from the graph.
    requireValidNodeIds(nodes);
    requireKnownEdgeEndpoints(nodes, edges);
  }

  /**
   * A CORE Pipeline graph node: its {@code kind} plus the CORE-URN reference carried by that kind
   * (all references optional — a draft pipeline may omit them). A {@code source} node carries a
   * {@code sourceRef}, a {@code sink} node a {@code sinkRef}, a {@code mapping} node a {@code
   * mappingRef}, a {@code cron} node a {@code cronExpression}; {@code start}/{@code end} carry
   * none.
   *
   * @param id the node id
   * @param kind the CORE node kind (e.g. {@code start}, {@code source}, {@code mapping}, {@code
   *     sink}, {@code end})
   * @param sourceRef the referenced DataSource configuration CORE URN, or null
   * @param apiCallId the id of the API call an HTTP/REST source node reads, or null
   * @param sinkRef the referenced DataSink configuration CORE URN, or null
   * @param mappingRef the referenced Mapping CORE URN, or null
   * @param cronExpression the cron schedule expression (cron nodes only), or null
   * @param sinkSelection what a sink node selects in its Data storage; empty for other kinds
   */
  public record GraphNode(
      String id,
      String kind,
      String sourceRef,
      String apiCallId,
      String sinkRef,
      String mappingRef,
      String cronExpression,
      SinkSelection sinkSelection) {

    public GraphNode {
      sinkSelection = sinkSelection == null ? SinkSelection.NONE : sinkSelection;
    }
  }

  /**
   * What a sink node selects in the Data storage its {@code sinkRef} names: the id of a table of a
   * POSTGIS storage, a port (and optional target structure) of the FROST storage, or the id of an
   * entity type of the NGSI_LD storage. Each field is null when not selected.
   */
  public record SinkSelection(String tableId, String port, String element, String entityTypeId) {
    public static final SinkSelection NONE = new SinkSelection(null, null, null, null);
  }

  /**
   * A directed graph edge.
   *
   * @param id the edge id
   * @param source the source node id
   * @param target the target node id
   */
  public record GraphEdge(String id, String source, String target) {}

  /**
   * Rejects nodes with a missing/blank id or a duplicate id (a corrupt graph, not an NPE later).
   */
  private static void requireValidNodeIds(List<GraphNode> nodes) {
    Set<String> seen = new HashSet<>();
    for (GraphNode node : nodes) {
      String id = node.id();
      if (id == null || id.isBlank()) {
        throw new IllegalStateException("pipeline graph has a node with a missing id");
      }
      if (!seen.add(id)) {
        throw new IllegalStateException("pipeline graph has a duplicate node id: " + id);
      }
    }
  }

  /** Rejects any edge whose endpoints are not declared, non-null {@code nodes[].id} values. */
  private static void requireKnownEdgeEndpoints(List<GraphNode> nodes, List<GraphEdge> edges) {
    Set<String> nodeIds = new HashSet<>();
    for (GraphNode node : nodes) {
      nodeIds.add(node.id());
    }
    for (GraphEdge edge : edges) {
      if (edge.source() == null
          || edge.target() == null
          || !nodeIds.contains(edge.source())
          || !nodeIds.contains(edge.target())) {
        throw new IllegalStateException(
            "pipeline graph edge references an unknown node: "
                + edge.source()
                + " -> "
                + edge.target());
      }
    }
  }
}
