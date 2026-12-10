package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.mapper.DataSinkTableMapper;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.input.DataSinkTableInputDTO;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.service.DataSinkDefinitions.TableDefinition;
import de.civitascore.portal.service.SinkNodes.SinkNode;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DataSinkTableServiceTest {

  private static final String SINK_URN =
      "urn:core:platform:civitas:datasink:common:00000000-0000-4000-8000-000000000013";
  private static final String ELEMENT =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0";
  private static final String OTHER_ELEMENT =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.1.0";

  @Mock private DataSinkRepository dataSinkRepository;
  @Mock private DataSinkTableRepository dataSinkTableRepository;
  @Mock private DataSinkTableMapper dataSinkTableMapper;
  @Mock private LayerRepository layerRepository;
  @Mock private DataSetMutationGuard dataSetMutationGuard;
  @Mock private DataSinkDefinitions dataSinkDefinitions;
  @Mock private DataStructureReferences dataStructureReferences;
  @Mock private SinkNodes sinkNodes;

  @InjectMocks private DataSinkTableService service;

  private DataSet dataSet;
  private DataSink sink;

  @BeforeEach
  void createStorage() {
    dataSet = new DataSet();
    dataSet.setId(UUID.randomUUID());
    dataSet.setName("ds");
    sink = storage(DataSinkType.POSTGIS);
  }

  private DataSink storage(DataSinkType type) {
    DataSink storage = new DataSink();
    storage.setId(UUID.randomUUID());
    storage.setDataSet(dataSet);
    storage.setDataSinkType(type);
    storage.setConfigurationLogicalUrn(SINK_URN);
    storage.setConfigurationUrn(SINK_URN + ":1.0.0");
    return storage;
  }

  private DataSinkTable table(String name) {
    DataSinkTable table = new DataSinkTable();
    table.setId(UUID.randomUUID());
    table.setDataSet(dataSet);
    table.setDataSink(sink);
    table.setName(name);
    sink.getTables().add(table);
    return table;
  }

  private static DataSinkTableInputDTO input(String name, String element) {
    DataSinkTableInputDTO input = new DataSinkTableInputDTO();
    input.setName(name);
    input.setElement(element);
    return input;
  }

  private void stubStorage() {
    when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));
  }

  private void stubTable(DataSinkTable table) {
    stubStorage();
    when(dataSinkTableRepository.findById(table.getId())).thenReturn(Optional.of(table));
  }

  /** Links a Pipeline whose graph has a sink node of the storage selecting the given table. */
  private Pipeline pipelineSelecting(String tableName) {
    Pipeline pipeline = new Pipeline();
    pipeline.setId(UUID.randomUUID());
    sink.getPipelines().add(pipeline);
    when(sinkNodes.of(pipeline))
        .thenReturn(List.of(new SinkNode("n1", SINK_URN + ":latest", tableName, null, null, null)));
    return pipeline;
  }

  private void stubNameFree(String name) {
    when(dataSinkTableRepository.findByDataSetIdAndNameIgnoreCase(dataSet.getId(), name))
        .thenReturn(Optional.empty());
  }

  @Nested
  @DisplayName("create()")
  class Create {

    @Test
    @DisplayName("Saves the row and adds the table to the storage definition")
    void createsTable() {
      stubStorage();
      stubNameFree("roads");
      when(dataSinkTableMapper.toEntity(any())).thenAnswer(inv -> new DataSinkTable());
      when(dataSinkTableRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      when(dataSinkDefinitions.tablesOf(sink))
          .thenReturn(List.of(new TableDefinition("bridges", ELEMENT)));

      DataSinkTable created =
          service.create(dataSet.getId(), sink.getId(), input("roads", ELEMENT));

      assertThat(created.getDataSink()).isSameAs(sink);
      assertThat(created.getDataSet()).isSameAs(dataSet);
      assertThat(sink.getTables()).contains(created);
      verify(dataStructureReferences).requireUsable(ELEMENT, "DataSinkTable", "element");
      verify(dataSinkDefinitions)
          .store(
              sink,
              List.of(
                  new TableDefinition("bridges", ELEMENT), new TableDefinition("roads", ELEMENT)));
    }

    @ParameterizedTest
    @EnumSource(
        value = DataSinkType.class,
        names = {"FROST", "NGSI_LD"})
    @DisplayName("Rejects a table in a storage that is not POSTGIS")
    void rejectsNonPostgisStorage(DataSinkType type) {
      sink = storage(type);
      stubStorage();

      assertThatThrownBy(
              () -> service.create(dataSet.getId(), sink.getId(), input("roads", ELEMENT)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Only a POSTGIS Data storage has tables");
      verify(dataSinkTableRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rejects a table in a storage scheduled for deletion")
    void rejectsPendingStorage() {
      sink.markPendingUnprovision();
      stubStorage();

      assertThatThrownBy(
              () -> service.create(dataSet.getId(), sink.getId(), input("roads", ELEMENT)))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("scheduled for deletion");
      verify(dataSinkTableRepository, never()).save(any());
    }

    @Test
    @DisplayName("Does not find a storage of another dataset")
    void rejectsStorageOfOtherDataSet() {
      stubStorage();

      assertThatThrownBy(
              () -> service.create(UUID.randomUUID(), sink.getId(), input("roads", ELEMENT)))
          .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("Rejects a name another table of the dataset has, ignoring case")
    void rejectsDuplicateName() {
      stubStorage();
      DataSinkTable existing = table("roads");
      when(dataSinkTableRepository.findByDataSetIdAndNameIgnoreCase(dataSet.getId(), "ROADS"))
          .thenReturn(Optional.of(existing));

      assertThatThrownBy(
              () -> service.create(dataSet.getId(), sink.getId(), input("ROADS", ELEMENT)))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("This dataset already has a table 'ROADS'");
      verify(dataSinkTableRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rejects the name of a table that waits for deletion")
    void rejectsNameOfPendingTable() {
      stubStorage();
      DataSinkTable pending = table("roads");
      pending.markPendingUnprovision();
      assertThat(pending.getState()).isEqualTo(DataSinkState.PENDING_UNPROVISION);
      when(dataSinkTableRepository.findByDataSetIdAndNameIgnoreCase(dataSet.getId(), "roads"))
          .thenReturn(Optional.of(pending));

      assertThatThrownBy(
              () -> service.create(dataSet.getId(), sink.getId(), input("roads", ELEMENT)))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("is scheduled for deletion")
          .hasMessageContaining("release the dataset first");
    }

    @Test
    @DisplayName("Rejects an element that is not usable")
    void rejectsUnusableElement() {
      stubStorage();
      stubNameFree("roads");
      doThrow(new InvalidInputException("DataSinkTable", "element", "not available"))
          .when(dataStructureReferences)
          .requireUsable(ELEMENT, "DataSinkTable", "element");

      assertThatThrownBy(
              () -> service.create(dataSet.getId(), sink.getId(), input("roads", ELEMENT)))
          .isInstanceOf(InvalidInputException.class);
      verify(dataSinkTableRepository, never()).save(any());
      verify(dataSinkDefinitions, never()).store(any(), any());
    }
  }

  @Nested
  @DisplayName("update()")
  class Update {

    @Test
    @DisplayName("Writes nothing when name and element are unchanged")
    void unchangedWritesNothing() {
      DataSinkTable table = table("roads");
      table.setProvisioned(true);
      stubTable(table);
      when(dataSinkDefinitions.elementOf(sink, "roads")).thenReturn(Optional.of(ELEMENT));

      DataSinkTable result =
          service.update(dataSet.getId(), sink.getId(), table.getId(), input("roads", ELEMENT));

      assertThat(result).isSameAs(table);
      verify(dataSinkTableRepository, never()).save(any());
      verify(dataSinkDefinitions, never()).store(any(), any());
    }

    @Test
    @DisplayName("Rejects a rename of a provisioned table")
    void rejectsRenameOfProvisionedTable() {
      DataSinkTable table = table("roads");
      table.setProvisioned(true);
      stubTable(table);
      when(dataSinkDefinitions.elementOf(sink, "roads")).thenReturn(Optional.of(ELEMENT));

      assertThatThrownBy(() ->
              service.update(
                  dataSet.getId(), sink.getId(), table.getId(), input("streets", ELEMENT)))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("The table is provisioned");
      assertThat(table.getName()).isEqualTo("roads");
      verify(dataSinkTableRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rejects an element change of a provisioned table")
    void rejectsElementChangeOfProvisionedTable() {
      DataSinkTable table = table("roads");
      table.setProvisioned(true);
      stubTable(table);
      when(dataSinkDefinitions.elementOf(sink, "roads")).thenReturn(Optional.of(ELEMENT));

      assertThatThrownBy(() ->
              service.update(
                  dataSet.getId(), sink.getId(), table.getId(), input("roads", OTHER_ELEMENT)))
          .isInstanceOf(ResourceInUseException.class);
      verify(dataSinkDefinitions, never()).store(any(), any());
    }

    @Test
    @DisplayName("Rejects a rename while a sink node selects the table")
    void rejectsRenameOfSelectedTable() {
      DataSinkTable table = table("roads");
      stubTable(table);
      stubNameFree("streets");
      when(dataSinkDefinitions.elementOf(sink, "roads")).thenReturn(Optional.of(ELEMENT));
      pipelineSelecting("ROADS");

      assertThatThrownBy(() ->
              service.update(
                  dataSet.getId(), sink.getId(), table.getId(), input("streets", ELEMENT)))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("Cannot rename table roads: a sink node selects it");
      assertThat(table.getName()).isEqualTo("roads");
      verify(dataSinkTableRepository, never()).save(any());
    }

    @Test
    @DisplayName("Renames a table and its definition entry when only other tables are selected")
    void renamesTable() {
      DataSinkTable table = table("roads");
      stubTable(table);
      stubNameFree("streets");
      when(dataSinkDefinitions.elementOf(sink, "roads")).thenReturn(Optional.of(ELEMENT));
      when(dataSinkDefinitions.tablesOf(sink))
          .thenReturn(
              List.of(
                  new TableDefinition("roads", ELEMENT), new TableDefinition("bridges", ELEMENT)));
      when(dataSinkTableRepository.save(table)).thenReturn(table);
      pipelineSelecting("bridges");

      service.update(dataSet.getId(), sink.getId(), table.getId(), input("streets", ELEMENT));

      assertThat(table.getName()).isEqualTo("streets");
      verify(dataSinkDefinitions)
          .store(
              sink,
              List.of(
                  new TableDefinition("streets", ELEMENT),
                  new TableDefinition("bridges", ELEMENT)));
    }

    @Test
    @DisplayName("Gives a table without Data structure version its first one")
    void addsTheMissingElementOfATable() {
      DataSinkTable table = table("roads");
      stubTable(table);
      when(dataSinkDefinitions.elementOf(sink, "roads")).thenReturn(Optional.empty());
      when(dataSinkDefinitions.tablesOf(sink))
          .thenReturn(List.of(new TableDefinition("bridges", ELEMENT)));
      when(dataSinkTableRepository.save(table)).thenReturn(table);

      service.update(dataSet.getId(), sink.getId(), table.getId(), input("roads", OTHER_ELEMENT));

      verify(dataSinkDefinitions)
          .store(
              sink,
              List.of(
                  new TableDefinition("bridges", ELEMENT),
                  new TableDefinition("roads", OTHER_ELEMENT)));
    }

    @Test
    @DisplayName("Changes the element of an unprovisioned table after checking it")
    void changesElement() {
      DataSinkTable table = table("roads");
      stubTable(table);
      when(dataSinkDefinitions.elementOf(sink, "roads")).thenReturn(Optional.of(ELEMENT));
      when(dataSinkDefinitions.tablesOf(sink))
          .thenReturn(List.of(new TableDefinition("roads", ELEMENT)));
      when(dataSinkTableRepository.save(table)).thenReturn(table);

      service.update(dataSet.getId(), sink.getId(), table.getId(), input("roads", OTHER_ELEMENT));

      verify(dataStructureReferences).requireUsable(OTHER_ELEMENT, "DataSinkTable", "element");
      verify(dataSinkDefinitions).store(sink, List.of(new TableDefinition("roads", OTHER_ELEMENT)));
      verify(dataSinkTableRepository, never()).findByDataSetIdAndNameIgnoreCase(any(), anyString());
    }

    @Test
    @DisplayName("Rejects a rename onto the name of another table of the dataset")
    void rejectsRenameOntoOtherTable() {
      DataSinkTable table = table("roads");
      DataSinkTable other = table("bridges");
      stubTable(table);
      when(dataSinkDefinitions.elementOf(sink, "roads")).thenReturn(Optional.of(ELEMENT));
      when(dataSinkTableRepository.findByDataSetIdAndNameIgnoreCase(dataSet.getId(), "Bridges"))
          .thenReturn(Optional.of(other));

      assertThatThrownBy(() ->
              service.update(
                  dataSet.getId(), sink.getId(), table.getId(), input("Bridges", ELEMENT)))
          .isInstanceOf(UniqueConstraintViolationException.class);
    }

    @Test
    @DisplayName("Rejects a change of a table that waits for deletion")
    void rejectsPendingTable() {
      DataSinkTable table = table("roads");
      table.markPendingUnprovision();
      stubTable(table);

      assertThatThrownBy(() ->
              service.update(
                  dataSet.getId(), sink.getId(), table.getId(), input("streets", ELEMENT)))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("The table is scheduled for deletion");
    }
  }

  @Nested
  @DisplayName("delete()")
  class Delete {

    @Test
    @DisplayName("Rejects the delete while a sink node selects the table")
    void rejectsSelectedTable() {
      DataSinkTable table = table("roads");
      stubTable(table);
      Pipeline pipeline = pipelineSelecting("roads");

      assertThatThrownBy(() -> service.delete(dataSet.getId(), sink.getId(), table.getId()))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("Cannot delete table roads")
          .extracting("blockedBy")
          .isEqualTo(List.of(pipeline.getId().toString()));
      assertThat(sink.getTables()).contains(table);
      assertThat(sink.getPipelines()).contains(pipeline);
      verify(dataSinkTableRepository, never()).delete(any(DataSinkTable.class));
      verifyNoInteractions(layerRepository);
    }

    @Test
    @DisplayName("Deletes an unprovisioned table and removes its definition entry")
    void deletesUnprovisionedTable() {
      DataSinkTable table = table("roads");
      stubTable(table);
      when(dataSinkDefinitions.tablesOf(sink))
          .thenReturn(
              List.of(
                  new TableDefinition("Roads", ELEMENT), new TableDefinition("bridges", ELEMENT)));

      service.delete(dataSet.getId(), sink.getId(), table.getId());

      verify(dataSinkTableRepository).delete(table);
      assertThat(sink.getTables()).doesNotContain(table);
      verify(dataSinkDefinitions).store(sink, List.of(new TableDefinition("bridges", ELEMENT)));
    }

    @Test
    @DisplayName("Keeps a provisioned table as pending until the next release")
    void marksProvisionedTablePending() {
      DataSinkTable table = table("roads");
      table.setProvisioned(true);
      stubTable(table);
      when(dataSinkDefinitions.tablesOf(sink))
          .thenReturn(List.of(new TableDefinition("roads", ELEMENT)));

      service.delete(dataSet.getId(), sink.getId(), table.getId());

      assertThat(table.getState()).isEqualTo(DataSinkState.PENDING_UNPROVISION);
      assertThat(sink.getTables()).contains(table);
      verify(dataSinkTableRepository).save(table);
      verify(dataSinkTableRepository, never()).delete(any(DataSinkTable.class));
      verify(dataSinkDefinitions).store(sink, List.of());
    }

    @Test
    @DisplayName("Deletes the Layers of the table")
    void deletesLayers() {
      DataSinkTable table = table("roads");
      Layer layer = new Layer();
      layer.setId(UUID.randomUUID());
      layer.setDataSet(dataSet);
      layer.setTable(table);
      table.getLayers().add(layer);
      dataSet.getLayers().add(layer);
      stubTable(table);
      when(dataSinkDefinitions.tablesOf(sink)).thenReturn(List.of());

      service.delete(dataSet.getId(), sink.getId(), table.getId());

      verify(layerRepository).delete(layer);
      assertThat(table.getLayers()).isEmpty();
      assertThat(dataSet.getLayers()).isEmpty();
    }

    @Test
    @DisplayName("Rejects the delete of a table that waits for deletion")
    void rejectsPendingTable() {
      DataSinkTable table = table("roads");
      table.setProvisioned(true);
      table.markPendingUnprovision();
      stubTable(table);

      assertThatThrownBy(() -> service.delete(dataSet.getId(), sink.getId(), table.getId()))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("The table is scheduled for deletion");
      verify(dataSinkTableRepository, never()).save(any());
      verify(dataSinkDefinitions, never()).store(any(), any());
    }

    @Test
    @DisplayName("Does not find a table of another storage")
    void rejectsTableOfOtherStorage() {
      DataSinkTable table = table("roads");
      table.setDataSink(storage(DataSinkType.POSTGIS));
      stubTable(table);

      assertThatThrownBy(() -> service.delete(dataSet.getId(), sink.getId(), table.getId()))
          .isInstanceOf(ResourceNotFoundException.class);
      verify(dataSinkTableRepository, never()).delete(any(DataSinkTable.class));
    }
  }
}
