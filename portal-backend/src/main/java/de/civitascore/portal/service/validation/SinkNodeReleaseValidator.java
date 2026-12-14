package de.civitascore.portal.service.validation;

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.service.DataSinkDefinitions;
import de.civitascore.portal.service.GoverningVersionLookup;
import de.civitascore.portal.service.SinkNodes;
import de.civitascore.portal.service.SinkNodes.SinkNode;
import de.civitascore.portal.util.InvalidInputException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
 * <p>An active table of a POSTGIS storage needs a released data structure version, as the closure
 * check judges it. Every entity type of an NGSI_LD storage needs a data structure version that is
 * AVAILABLE under exactly the pinned URN: the context endpoint serves only AVAILABLE versions. The
 * check reports every problem at once.
 */
@Component
@RequiredArgsConstructor
public class SinkNodeReleaseValidator {

  private final DataSinkRepository dataSinkRepository;
  private final DataStructureVersionRepository dataStructureVersionRepository;
  private final SinkNodes sinkNodes;
  private final DataSinkDefinitions dataSinkDefinitions;
  private final GoverningVersionLookup governingVersions;

  /**
   * @param dataSet the dataset to release
   * @throws InvalidInputException if a sink node is not complete, or a table or an entity type has
   *     no AVAILABLE data structure version; the message names each of them
   */
  public void validate(DataSet dataSet) {
    List<DataSink> storages =
        dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE);
    List<String> problems = new ArrayList<>();
    for (Pipeline pipeline : dataSet.getPipelines()) {
      for (SinkNode node : sinkNodes.of(pipeline)) {
        String why = incompleteness(node, storages);
        if (why != null) {
          problems.add(
              "Sink node '%s' of Pipeline '%s' is not complete: %s."
                  .formatted(node.id(), pipeline.getName(), why));
        }
      }
    }
    for (DataSink storage : storages) {
      switch (storage.getDataSinkType()) {
        case POSTGIS -> {
          Map<UUID, String> elements = dataSinkDefinitions.elementsById(storage);
          storage.getTables().stream()
              .filter(DataSinkTable::isActive)
              .sorted(Comparator.comparing(DataSinkTable::getName))
              .filter(table -> isUnreleased(elements.get(table.getId())))
              .forEach(table ->
                  problems.add(
                      "The table '%s' of the Geospatial Data storage uses a data structure version"
                              .formatted(table.getName())
                          + " that is not AVAILABLE."));
        }
        case NGSI_LD ->
            dataSinkDefinitions.entityTypesOf(storage).stream()
                .filter(type -> !isAvailable(type.element()))
                .forEach(type ->
                    problems.add(
                        "The entity type '%s' of the NGSI-LD Data storage uses a data structure"
                                .formatted(type.entityType())
                            + " version that is not AVAILABLE."));
        case FROST -> {
          // A FROST node carries its own version, which the save checks.
        }
      }
    }
    if (!problems.isEmpty()) {
      throw new InvalidInputException(
          "dataSets",
          dataSet.getId(),
          String.join(" ", problems)
              + " Complete the sink nodes and release the data structure versions before the"
              + " release");
    }
  }

  /** Why the node is not complete, or {@code null} when it is. */
  private static String incompleteness(SinkNode node, List<DataSink> storages) {
    DataSink storage = storages.stream().filter(node::refersTo).findFirst().orElse(null);
    if (storage == null) {
      return "it writes into no Data storage";
    }
    return switch (storage.getDataSinkType()) {
      case POSTGIS -> {
        if (node.tableId() == null) {
          yield "it selects no table";
        }
        boolean active =
            storage.getTables().stream()
                .anyMatch(
                    table -> table.isActive() && table.getId().toString().equals(node.tableId()));
        yield active ? null : "its table '%s' is not an active table".formatted(node.tableId());
      }
      case FROST -> node.port() == null ? "it selects no port" : null;
      case NGSI_LD ->
          node.entityTypeId() == null
                  || storage.getEntityTypes().stream()
                      .noneMatch(type -> type.getId().toString().equals(node.entityTypeId()))
              ? "it selects no entity type of the Data storage"
              : null;
    };
  }

  /**
   * Whether a Data structure governs the table's version and none of its records is AVAILABLE, as
   * the closure check of the release judges it.
   */
  private boolean isUnreleased(String element) {
    if (element == null) {
      return false;
    }
    List<DataStructureVersion> records =
        governingVersions.governingAll(List.of(element)).get(element);
    return records != null
        && records.stream()
            .noneMatch(version ->
                version.getDataStructureVersionStatus() == DataStructureVersionStatus.AVAILABLE);
  }

  /** The broker, the guard plugin and the Pipelines load the context of this version. */
  private boolean isAvailable(String element) {
    return element != null
        && dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
            element, DataStructureVersionStatus.AVAILABLE);
  }
}
