package de.civitascore.portal.service;

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.input.DataSinkTableInputDTO;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.service.DataSinkDefinitions.TableDefinition;
import de.civitascore.portal.service.removal.DataSinkRemovalService;
import de.civitascore.portal.service.removal.RemovalNotConfirmedException;
import de.civitascore.portal.service.removal.UnconfirmedRemoval;
import de.civitascore.portal.service.removal.UnconfirmedRemoval.RemovedLayer;
import de.civitascore.portal.service.removal.UnconfirmedRemoval.RemovedTable;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * The tables of a POSTGIS Data storage. Name and Data structure version live in the storage's
 * definition in Model Forge, name and state in a {@link DataSinkTable} row whose id is the table's
 * id there. A release creates a table and never changes it, so name and version are fixed once it
 * is provisioned.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataSinkTableService {

  private static final String ENTITY = DataSinkTable.class.getSimpleName();

  private final DataSinkTableRepository dataSinkTableRepository;
  private final DataSinkRemovalService dataSinkRemovalService;
  private final DataSinkDefinitions dataSinkDefinitions;
  private final DataStructureReferences dataStructureReferences;
  private final SinkNodes sinkNodes;

  /**
   * Applies the tables of the storage's configuration to its rows: an entry with an id changes that
   * table, an entry without one adds a table, and an active table the list leaves out is removed.
   *
   * @return the tables of the definition to store: those of the list in its order, then the tables
   *     scheduled for deletion, which keep their Data structure version in use until the release
   * @throws InvalidInputException if an entry names a table the storage does not have, two entries
   *     share an id or a name, or a Data structure version is not usable
   * @throws ResourceInUseException if an entry changes a provisioned table or names a table
   *     scheduled for deletion, or the list leaves out a table that a sink node selects
   * @throws UniqueConstraintViolationException if another table of the dataset has the name
   */
  public List<TableDefinition> apply(
      DataSink sink, List<DataSinkTableInputDTO> entries, boolean confirmDataLoss) {
    Map<UUID, DataSinkTable> rows = new HashMap<>();
    sink.getTables().forEach(table -> rows.put(table.getId(), table));
    Map<UUID, String> elements = dataSinkDefinitions.elementsById(sink);
    Set<UUID> kept = requireKnownEntries(rows, entries);
    // Removals first, so a new or renamed table can take the name of an unprovisioned removed one.
    List<DataSinkTable> removed =
        rows.values().stream()
            .filter(table -> table.isActive() && !kept.contains(table.getId()))
            .toList();
    removed.forEach(table -> requireNotSelected(sink, table));
    if (!confirmDataLoss) {
      requireNoDataLoss(sink, removed);
    }
    removed.forEach(table -> remove(sink, table));
    dataSinkTableRepository.flush();
    Map<DataSinkTableInputDTO, DataSinkTable> tables = new IdentityHashMap<>();
    for (DataSinkTableInputDTO entry : entries) {
      if (entry.getId() != null) {
        DataSinkTable table = rows.get(entry.getId());
        change(sink, table, elements.get(entry.getId()), entry);
        tables.put(entry, table);
      }
    }
    dataSinkTableRepository.flush();
    for (DataSinkTableInputDTO entry : entries) {
      if (entry.getId() == null) {
        tables.put(entry, add(sink, entry));
      }
    }
    List<TableDefinition> definition =
        new ArrayList<>(
            entries.stream()
                .map(entry -> {
                  DataSinkTable table = tables.get(entry);
                  return new TableDefinition(table.getId(), table.getName(), entry.getElement());
                })
                .toList());
    rows.values().stream()
        .filter(table -> !table.isActive() && elements.get(table.getId()) != null)
        .sorted(Comparator.comparing(DataSinkTable::getName))
        .map(table ->
            new TableDefinition(table.getId(), table.getName(), elements.get(table.getId())))
        .forEach(definition::add);
    return definition;
  }

  /** The ids the entries keep, after checking that names and ids are distinct and known. */
  private static Set<UUID> requireKnownEntries(
      Map<UUID, DataSinkTable> rows, List<DataSinkTableInputDTO> entries) {
    Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    Set<UUID> kept = new HashSet<>();
    for (DataSinkTableInputDTO entry : entries) {
      if (!names.add(entry.getName())) {
        throw new InvalidInputException(
            ENTITY, "name", "Two tables of the list are named '%s'".formatted(entry.getName()));
      }
      if (entry.getId() == null) {
        continue;
      }
      DataSinkTable table = rows.get(entry.getId());
      if (table == null) {
        throw new InvalidInputException(
            ENTITY,
            entry.getId(),
            "'%s' is not a table of the Data storage".formatted(entry.getId()));
      }
      if (!kept.add(table.getId())) {
        throw new InvalidInputException(
            ENTITY,
            table.getId(),
            "Two entries of the list name table '%s'".formatted(table.getId()));
      }
      if (!table.isActive()) {
        throw new ResourceInUseException(
            ENTITY, table.getId(), "The table is scheduled for deletion at the next release");
      }
    }
    return kept;
  }

  private DataSinkTable add(DataSink sink, DataSinkTableInputDTO entry) {
    requireUniqueName(sink, entry.getName(), null);
    dataStructureReferences.requireUsable(entry.getElement(), ENTITY, "element");
    DataSinkTable table = new DataSinkTable();
    table.setDataSet(sink.getDataSet());
    table.setDataSink(sink);
    table.setName(entry.getName());
    sink.getTables().add(table);
    return dataSinkTableRepository.save(table);
  }

  private void change(
      DataSink sink, DataSinkTable table, String currentElement, DataSinkTableInputDTO entry) {
    boolean renamed = !table.getName().equals(entry.getName());
    boolean versionChanged = !Objects.equals(currentElement, entry.getElement());
    if (!renamed && !versionChanged) {
      return;
    }
    // A table without a version, as the migration can leave it, gets its first one.
    if (table.isProvisioned() && (renamed || currentElement != null)) {
      throw new ResourceInUseException(
          ENTITY,
          table.getId(),
          "The table is provisioned; its name and Data structure version can no longer change."
              + " Add a new table instead");
    }
    if (renamed) {
      requireUniqueName(sink, entry.getName(), table.getId());
      table.setName(entry.getName());
    }
    if (versionChanged) {
      dataStructureReferences.requireUsable(entry.getElement(), ENTITY, "element");
    }
  }

  /**
   * Removes the table with its Layers. A table that was never provisioned goes at once; a
   * provisioned one keeps its data and its name until the next release drops it.
   */
  private void remove(DataSink sink, DataSinkTable table) {
    List.copyOf(table.getLayers()).forEach(dataSinkRemovalService::deleteLayer);
    if (table.isProvisioned()) {
      table.markPendingUnprovision();
      // The definition keeps the table until the release, so nothing else marks the storage
      // changed.
      sink.setModifiedAt(LocalDateTime.now());
    } else {
      sink.getTables().remove(table);
      dataSinkTableRepository.delete(table);
    }
    log.info(
        "Table {} of data sink {} in dataset {} removed",
        table.getId(),
        sink.getId(),
        sink.getDataSet().getId());
  }

  private void requireUniqueName(DataSink sink, String name, UUID ownId) {
    dataSinkTableRepository
        .findByDataSetIdAndNameIgnoreCase(sink.getDataSet().getId(), name)
        .filter(other -> !other.getId().equals(ownId))
        .ifPresent(other -> {
          throw new UniqueConstraintViolationException(
              other.getState() == DataSinkState.PENDING_UNPROVISION
                  ? "A table '%s' of this dataset is scheduled for deletion; choose another name or"
                          .formatted(name)
                      + " release the dataset first"
                  : "This dataset already has a table '%s'".formatted(name));
        });
  }

  /** Removing a provisioned table deletes its stored data at the next release. */
  private static void requireNoDataLoss(DataSink sink, List<DataSinkTable> removed) {
    List<DataSinkTable> provisioned =
        removed.stream().filter(DataSinkTable::isProvisioned).toList();
    if (provisioned.isEmpty()) {
      return;
    }
    List<RemovedLayer> layers =
        removed.stream()
            .flatMap(table -> table.getLayers().stream())
            .map(layer -> new RemovedLayer(layer.getId(), layer.getLayerName(), layer.getTitle()))
            .toList();
    throw new RemovalNotConfirmedException(
        sink.getDataSet().getId(),
        new UnconfirmedRemoval(
            List.of(),
            provisioned.stream()
                .map(table -> new RemovedTable(table.getId(), table.getName()))
                .toList(),
            layers,
            List.of()),
        "This request deletes the stored data of the tables "
            + String.join(", ", provisioned.stream().map(DataSinkTable::getName).toList())
            + "; set confirmDataLoss=true to proceed");
  }

  private void requireNotSelected(DataSink sink, DataSinkTable table) {
    String tableId = table.getId().toString();
    List<String> selecting =
        sink.getPipelines().stream()
            .filter(pipeline ->
                sinkNodes.of(pipeline).stream()
                    .anyMatch(node -> node.refersTo(sink) && tableId.equals(node.tableId())))
            .map(Pipeline::getId)
            .map(UUID::toString)
            .sorted()
            .toList();
    if (!selecting.isEmpty()) {
      throw new ResourceInUseException(
          ENTITY,
          table.getId(),
          "Cannot remove table %s: a sink node selects it; remove it from its Pipelines first"
              .formatted(table.getName()),
          selecting);
    }
  }
}
