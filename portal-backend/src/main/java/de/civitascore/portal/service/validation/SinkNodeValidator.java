package de.civitascore.portal.service.validation;

import de.civitascore.portal.model.datasink.FrostSinkPort;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.service.DataStructureReferences;
import de.civitascore.portal.service.SinkNodes;
import de.civitascore.portal.service.SinkNodes.SinkNode;
import de.civitascore.portal.util.InvalidInputException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Checks the sink nodes of a Pipeline graph before it is saved. A sink node names a Data storage of
 * the Pipeline's Dataset by its {@code :latest} URN and selects what it writes into: a table of a
 * POSTGIS storage, a port of the FROST storage, or an entity type of the NGSI_LD storage. The
 * storages the nodes name are exactly the Pipeline's {@code dataSinkIds}.
 *
 * <p>A node may still lack its storage or selection while the graph is edited; the release checks
 * that it is complete.
 */
@Component
@RequiredArgsConstructor
public class SinkNodeValidator {

  private static final String PIPELINE = "Pipeline";
  private static final String MODEL = "model";
  private static final String LATEST = ":latest";

  private final DataSinkRepository dataSinkRepository;
  private final DataStructureReferences dataStructureReferences;

  /**
   * @param pipeline the Pipeline with its Dataset; its id is null before the first save
   * @param model the graph to save; null or empty for a Pipeline without one
   * @param dataSinkIds the storages the Pipeline declares
   * @throws InvalidInputException if a node names no active storage of the Dataset, names one in
   *     another form than {@code :latest}, selects what its storage does not offer, or the named
   *     storages differ from {@code dataSinkIds}
   */
  public void validate(Pipeline pipeline, Map<String, Object> model, Set<UUID> dataSinkIds) {
    List<DataSink> storages = dataSinkRepository.findByDataSetId(pipeline.getDataSet().getId());
    List<SinkNode> nodes = SinkNodes.of(model);
    Set<UUID> named = new HashSet<>();
    for (SinkNode node : nodes) {
      if (node.sinkRef() == null) {
        continue;
      }
      DataSink storage = requireStorage(node, storages);
      named.add(storage.getId());
      switch (storage.getDataSinkType()) {
        case POSTGIS -> validatePostgisNode(node, storage);
        case FROST -> validateFrostNode(node);
        case NGSI_LD -> validateNgsiLdNode(node, storage);
      }
    }
    if (!named.equals(dataSinkIds)) {
      throw new InvalidInputException(
          PIPELINE,
          "dataSinkIds",
          "dataSinkIds must name exactly the Data storages the sink nodes of the model write"
              + " into");
    }
  }

  /** A storage scheduled for deletion has no definition any more, so no node can name it. */
  private static DataSink requireStorage(SinkNode node, List<DataSink> storages) {
    if (!node.sinkRef().endsWith(LATEST)) {
      throw nodeError(node, "sinkRef must name the Data storage in its ':latest' form");
    }
    DataSink storage =
        storages.stream()
            .filter(DataSink::isActive)
            .filter(node::refersTo)
            .findFirst()
            .orElseThrow(
                () -> nodeError(node, "sinkRef names no active Data storage of this dataset"));
    if (!node.sinkRef().equals(storage.getConfigurationLogicalUrn() + LATEST)) {
      throw nodeError(node, "sinkRef must name the Data storage in its ':latest' form");
    }
    return storage;
  }

  private static void validatePostgisNode(SinkNode node, DataSink storage) {
    requireAbsent(node, "port", node.port());
    requireAbsent(node, "element", node.element());
    requireAbsent(node, "entityTypeId", node.entityTypeId());
    if (node.tableId() == null) {
      return;
    }
    DataSinkTable table =
        storage.getTables().stream()
            .filter(candidate -> candidate.getId().toString().equals(node.tableId()))
            .findFirst()
            .orElseThrow(() ->
                nodeError(
                    node,
                    "tableId '%s' is not a table of the Data storage".formatted(node.tableId())));
    if (!table.isActive()) {
      throw nodeError(node, "table '%s' is scheduled for deletion".formatted(table.getName()));
    }
  }

  private void validateFrostNode(SinkNode node) {
    requireAbsent(node, "tableId", node.tableId());
    requireAbsent(node, "entityTypeId", node.entityTypeId());
    if (node.port() != null) {
      try {
        FrostSinkPort.of(node.port());
      } catch (IllegalArgumentException e) {
        throw nodeError(
            node,
            "Unknown port '%s'. It must be one of: %s"
                .formatted(node.port(), FrostSinkPort.labels()));
      }
    }
    if (node.element() != null) {
      dataStructureReferences.requireUsable(node.element(), PIPELINE, MODEL);
    }
  }

  /** The node names an entity type of the storage by its id and writes with the type's version. */
  private static void validateNgsiLdNode(SinkNode node, DataSink storage) {
    requireAbsent(node, "tableId", node.tableId());
    requireAbsent(node, "port", node.port());
    requireAbsent(node, "element", node.element());
    if (node.entityTypeId() != null
        && storage.getEntityTypes().stream()
            .noneMatch(type -> type.getId().toString().equals(node.entityTypeId()))) {
      throw nodeError(
          node,
          "entityTypeId '%s' is not an entity type of the Data storage; add it to the storage first"
              .formatted(node.entityTypeId()));
    }
  }

  private static void requireAbsent(SinkNode node, String field, String value) {
    if (value != null) {
      throw nodeError(node, field + " does not apply to the type of the Data storage");
    }
  }

  private static InvalidInputException nodeError(SinkNode node, String message) {
    return new InvalidInputException(PIPELINE, MODEL, "Sink node '" + node.id() + "': " + message);
  }
}
