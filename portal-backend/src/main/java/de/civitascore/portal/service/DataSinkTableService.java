package de.civitascore.portal.service;

import de.civitascore.portal.mapper.DataSinkTableMapper;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.input.DataSinkTableInputDTO;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.service.DataSinkDefinitions.TableDefinition;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for the tables of a POSTGIS Data storage. The name and Data structure version of a table
 * live in the storage's definition in Model Forge, its state in a {@link DataSinkTable} row. A
 * release creates a table and never changes it, so name and version are fixed once it is
 * provisioned. A sink node selects a table by its name.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataSinkTableService {

  private static final String ENTITY = DataSinkTable.class.getSimpleName();

  private final DataSinkRepository dataSinkRepository;
  private final DataSinkTableRepository dataSinkTableRepository;
  private final DataSinkTableMapper dataSinkTableMapper;
  private final LayerRepository layerRepository;
  private final DataSetMutationGuard dataSetMutationGuard;
  private final DataSinkDefinitions dataSinkDefinitions;
  private final DataStructureReferences dataStructureReferences;
  private final SinkNodes sinkNodes;

  /** The tables of the storage in every state, sorted by name. */
  @Transactional(readOnly = true)
  public List<DataSinkTable> findAll(UUID dataSetId, UUID dataSinkId) {
    return findStorage(dataSetId, dataSinkId).getTables().stream()
        .sorted(Comparator.comparing(DataSinkTable::getName))
        .toList();
  }

  /**
   * @throws ResourceNotFoundException if the table is not a table of the storage in the dataset
   */
  @Transactional(readOnly = true)
  public DataSinkTable findOwned(UUID dataSetId, UUID dataSinkId, UUID tableId) {
    findStorage(dataSetId, dataSinkId);
    return dataSinkTableRepository
        .findById(tableId)
        .filter(table -> table.getDataSink().getId().equals(dataSinkId))
        .orElseThrow(() -> new ResourceNotFoundException(ENTITY, tableId));
  }

  /**
   * @throws ResourceNotFoundException if the storage is not a storage of the dataset
   * @throws InvalidInputException if the storage is not POSTGIS or the element is not usable
   * @throws ResourceInUseException if the storage is scheduled for deletion
   * @throws UniqueConstraintViolationException if the dataset has a table of that name
   */
  @Transactional
  public DataSinkTable create(UUID dataSetId, UUID dataSinkId, DataSinkTableInputDTO input) {
    DataSink sink = requireWritableStorage(dataSetId, dataSinkId, "create " + ENTITY);
    requireUniqueName(sink, input.getName(), null);
    dataStructureReferences.requireUsable(input.getElement(), ENTITY, "element");

    DataSinkTable table = dataSinkTableMapper.toEntity(input);
    table.setDataSet(sink.getDataSet());
    table.setDataSink(sink);
    sink.getTables().add(table);
    DataSinkTable saved = dataSinkTableRepository.save(table);

    List<TableDefinition> tables = new ArrayList<>(dataSinkDefinitions.tablesOf(sink));
    tables.add(new TableDefinition(input.getName(), input.getElement()));
    dataSinkDefinitions.store(sink, tables);
    return saved;
  }

  /**
   * @throws ResourceInUseException if the table or its storage is scheduled for deletion, the
   *     request changes the name or version of a provisioned table, or it renames a table that a
   *     sink node selects
   * @throws UniqueConstraintViolationException if another table of the dataset has the new name
   */
  @Transactional
  public DataSinkTable update(
      UUID dataSetId, UUID dataSinkId, UUID tableId, DataSinkTableInputDTO input) {
    // A table the storage does not hold is not found, whatever the storage is.
    DataSinkTable table = findOwned(dataSetId, dataSinkId, tableId);
    DataSink sink = requireWritableStorage(dataSetId, dataSinkId, "update " + ENTITY);
    requireActive(table);
    String currentElement = dataSinkDefinitions.elementOf(sink, table.getName()).orElse(null);
    boolean renamed = !table.getName().equals(input.getName());
    boolean versionChanged = !Objects.equals(currentElement, input.getElement());
    if (!renamed && !versionChanged) {
      return table;
    }
    if (table.isProvisioned()) {
      throw new ResourceInUseException(
          ENTITY,
          tableId,
          "The table is provisioned; its name and Data structure version can no longer change."
              + " Add a new table instead");
    }
    if (renamed) {
      requireUniqueName(sink, input.getName(), tableId);
      requireNotSelected(sink, table, "rename");
    }
    if (versionChanged) {
      dataStructureReferences.requireUsable(input.getElement(), ENTITY, "element");
    }

    String oldName = table.getName();
    List<TableDefinition> tables =
        new ArrayList<>(
            dataSinkDefinitions.tablesOf(sink).stream()
                .map(definition ->
                    definition.name().equalsIgnoreCase(oldName)
                        ? new TableDefinition(input.getName(), input.getElement())
                        : definition)
                .toList());
    if (currentElement == null) {
      // A migrated table can lack its entry in the definition.
      tables.add(new TableDefinition(input.getName(), input.getElement()));
    }
    table.setName(input.getName());
    DataSinkTable saved = dataSinkTableRepository.save(table);
    dataSinkDefinitions.store(sink, tables);
    return saved;
  }

  /**
   * Deletes the table with its Layers. A table that was never provisioned goes at once; a
   * provisioned one keeps its data and its name until the next release drops it.
   *
   * @throws ResourceInUseException if a sink node selects the table, or the table is already
   *     scheduled for deletion
   */
  @Transactional
  public void delete(UUID dataSetId, UUID dataSinkId, UUID tableId) {
    // A table the storage does not hold is not found, whatever the storage is.
    DataSinkTable table = findOwned(dataSetId, dataSinkId, tableId);
    DataSink sink = requireWritableStorage(dataSetId, dataSinkId, "delete " + ENTITY);
    requireActive(table);
    requireNotSelected(sink, table, "delete");

    List.copyOf(table.getLayers()).forEach(layer -> deleteLayer(table, layer));
    String name = table.getName();
    if (table.isProvisioned()) {
      table.markPendingUnprovision();
      dataSinkTableRepository.save(table);
    } else {
      sink.getTables().remove(table);
      dataSinkTableRepository.delete(table);
    }
    dataSinkDefinitions.store(
        sink,
        dataSinkDefinitions.tablesOf(sink).stream()
            .filter(definition -> !definition.name().equalsIgnoreCase(name))
            .toList());
    log.info(
        "Table {} of data sink {} in dataset {} deleted",
        tableId,
        dataSinkId,
        sink.getDataSet().getId());
  }

  private DataSink findStorage(UUID dataSetId, UUID dataSinkId) {
    return dataSinkRepository
        .findByIdWithRelations(dataSinkId)
        .filter(sink -> sink.getDataSet().getId().equals(dataSetId))
        .orElseThrow(
            () -> new ResourceNotFoundException(DataSink.class.getSimpleName(), dataSinkId));
  }

  private DataSink requireWritableStorage(UUID dataSetId, UUID dataSinkId, String action) {
    DataSink sink = findStorage(dataSetId, dataSinkId);
    dataSetMutationGuard.requireMutable(sink, action);
    if (sink.getDataSinkType() != DataSinkType.POSTGIS) {
      throw new InvalidInputException(
          ENTITY, "dataSinkId", "Only a POSTGIS Data storage has tables");
    }
    if (!sink.isActive()) {
      throw new ResourceInUseException(
          DataSink.class.getSimpleName(),
          dataSinkId,
          "The Data storage is scheduled for deletion at the next release");
    }
    return sink;
  }

  private static void requireActive(DataSinkTable table) {
    if (!table.isActive()) {
      throw new ResourceInUseException(
          ENTITY, table.getId(), "The table is scheduled for deletion at the next release");
    }
  }

  /**
   * The dataset's tables share one PostGIS schema, and PostgreSQL folds unquoted names to lower
   * case. A table that waits for its drop keeps its name until the release.
   */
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

  /** A sink node selects a table by its name, so a selected table keeps it. */
  private void requireNotSelected(DataSink sink, DataSinkTable table, String action) {
    List<String> selecting =
        sink.getPipelines().stream()
            .filter(pipeline ->
                sinkNodes.of(pipeline).stream()
                    .anyMatch(node ->
                        node.refersTo(sink) && table.getName().equalsIgnoreCase(node.table())))
            .map(Pipeline::getId)
            .map(UUID::toString)
            .sorted()
            .toList();
    if (!selecting.isEmpty()) {
      throw new ResourceInUseException(
          ENTITY,
          table.getId(),
          "Cannot %s table %s: a sink node selects it; remove it from its Pipelines first"
              .formatted(action, table.getName()),
          selecting);
    }
  }

  /**
   * Detaches the Layer from both parents first: their {@code cascade = ALL} collections would
   * persist it again on flush.
   */
  private void deleteLayer(DataSinkTable table, Layer layer) {
    table.getLayers().remove(layer);
    layer.getDataSet().getLayers().remove(layer);
    layerRepository.delete(layer);
  }
}
