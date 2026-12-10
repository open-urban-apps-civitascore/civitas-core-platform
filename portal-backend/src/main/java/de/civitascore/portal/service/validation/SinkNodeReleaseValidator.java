package de.civitascore.portal.service.validation;

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.service.DataSinkDefinitions;
import de.civitascore.portal.service.DataSinkDefinitions.EntityTypeDefinition;
import de.civitascore.portal.service.SinkNodes;
import de.civitascore.portal.service.SinkNodes.SinkNode;
import de.civitascore.portal.util.InvalidInputException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Checks before a release that every sink node of the dataset's Pipelines is complete. The save of
 * a Pipeline accepts a node that is still being edited; the release needs:
 *
 * <ul>
 *   <li>a Data storage the node writes into;
 *   <li>POSTGIS: an active table of the storage; FROST: the port;
 *   <li>NGSI_LD: an entity type of the storage.
 * </ul>
 *
 * <p>Every entity type of an NGSI_LD storage needs a data structure version that is AVAILABLE under
 * exactly the pinned URN: the context endpoint serves only AVAILABLE versions.
 */
@Component
@RequiredArgsConstructor
public class SinkNodeReleaseValidator {

  private static final String PIPELINES = "pipelines";

  private final DataSinkRepository dataSinkRepository;
  private final DataStructureVersionRepository dataStructureVersionRepository;
  private final SinkNodes sinkNodes;
  private final DataSinkDefinitions dataSinkDefinitions;

  /**
   * @param dataSet the dataset to release
   * @throws InvalidInputException if a sink node is not complete, or an entity type of an NGSI_LD
   *     storage has no AVAILABLE data structure version
   */
  public void validate(DataSet dataSet) {
    List<DataSink> storages =
        dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE);
    for (Pipeline pipeline : dataSet.getPipelines()) {
      for (SinkNode node : sinkNodes.of(pipeline)) {
        DataSink storage =
            storages.stream()
                .filter(node::refersTo)
                .findFirst()
                .orElseThrow(() -> incomplete(pipeline, node, "it writes into no Data storage"));
        switch (storage.getDataSinkType()) {
          case POSTGIS -> {
            if (node.tableId() == null) {
              throw incomplete(pipeline, node, "it selects no table");
            }
            if (storage.getTables().stream()
                .noneMatch(
                    table -> table.isActive() && table.getId().toString().equals(node.tableId()))) {
              throw incomplete(
                  pipeline,
                  node,
                  "its table '%s' is not an active table".formatted(node.tableId()));
            }
          }
          case FROST -> {
            if (node.port() == null) {
              throw incomplete(pipeline, node, "it selects no port");
            }
          }
          case NGSI_LD -> {
            if (node.entityTypeId() == null
                || storage.getEntityTypes().stream()
                    .noneMatch(type -> type.getId().toString().equals(node.entityTypeId()))) {
              throw incomplete(pipeline, node, "it selects no entity type of the Data storage");
            }
          }
        }
      }
    }
    storages.stream()
        .filter(storage -> storage.getDataSinkType() == DataSinkType.NGSI_LD)
        .flatMap(storage -> dataSinkDefinitions.entityTypesOf(storage).stream())
        .forEach(this::requireAvailable);
  }

  /** The broker, the guard plugin and the Pipelines load the {@code @context} of this version. */
  private void requireAvailable(EntityTypeDefinition entityType) {
    if (!dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
        entityType.element(), DataStructureVersionStatus.AVAILABLE)) {
      throw new InvalidInputException(
          "dataSinks",
          entityType.entityType(),
          ("The entity type '%s' of the NGSI-LD Data storage uses a data structure version that"
                  + " is not AVAILABLE. Release the data structure version")
              .formatted(entityType.entityType()));
    }
  }

  private static InvalidInputException incomplete(Pipeline pipeline, SinkNode node, String why) {
    return new InvalidInputException(
        PIPELINES,
        pipeline.getId(),
        "Sink node '%s' of Pipeline '%s' is not complete: %s. Complete it before the release"
            .formatted(node.id(), pipeline.getName(), why));
  }
}
