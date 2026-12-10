package de.civitascore.portal.service;

import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Reads the sink nodes of a Pipeline graph. A sink node refers to the Data storage it writes into
 * by the storage's {@code :latest} URN and selects a table, a port or an entity type, each part by
 * its id.
 */
@Component
@RequiredArgsConstructor
public class SinkNodes {

  private final ModelRegistryGateway modelRegistryGateway;

  /**
   * A sink node of a Pipeline graph.
   *
   * @param id the node id in the graph
   * @param sinkRef the URN of the Data storage, as the node names it
   * @param tableId POSTGIS: the id of the selected table
   * @param port FROST: the selected port
   * @param element FROST: the Data structure version the node writes
   * @param entityTypeId NGSI_LD: the id of the entity type the node writes
   */
  public record SinkNode(
      String id, String sinkRef, String tableId, String port, String element, String entityTypeId) {

    /** Whether the node names the storage, in any version form. */
    public boolean refersTo(DataSink sink) {
      String logicalUrn = sink.getConfigurationLogicalUrn();
      return sinkRef != null && logicalUrn != null && sinkRef.startsWith(logicalUrn + ":");
    }
  }

  /** The sink nodes of a graph; empty for a graph without nodes. */
  public static List<SinkNode> of(Map<String, Object> model) {
    if (model == null || !(model.get("nodes") instanceof Collection<?> nodes)) {
      return List.of();
    }
    List<SinkNode> sinkNodes = new ArrayList<>();
    for (Object entry : nodes) {
      if (entry instanceof Map<?, ?> node && "sink".equals(node.get("kind"))) {
        sinkNodes.add(
            new SinkNode(
                text(node, "id"),
                text(node, "sinkRef"),
                text(node, "tableId"),
                text(node, "port"),
                text(node, "element"),
                text(node, "entityTypeId")));
      }
    }
    return sinkNodes;
  }

  /** The sink nodes of the Pipeline's stored graph; empty while it has none. */
  public List<SinkNode> of(Pipeline pipeline) {
    if (pipeline.getModelUrn() == null) {
      return List.of();
    }
    return modelRegistryGateway
        .fetchPayload(pipeline.getModelUrn())
        .map(ModelRegistryGateway.RegistryDocument::content)
        .map(SinkNodes::of)
        .orElse(List.of());
  }

  private static String text(Map<?, ?> node, String key) {
    return node.get(key) instanceof String value ? value : null;
  }
}
