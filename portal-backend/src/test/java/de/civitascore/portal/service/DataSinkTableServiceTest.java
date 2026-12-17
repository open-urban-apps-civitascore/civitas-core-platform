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

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.input.DataSinkTableInputDTO;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.service.DataSinkDefinitions.TableDefinition;
import de.civitascore.portal.service.SinkNodes.SinkNode;
import de.civitascore.portal.service.removal.DataSinkRemovalService;
import de.civitascore.portal.service.removal.RemovalNotConfirmedException;
import de.civitascore.portal.service.removal.UnconfirmedRemoval;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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

  @Mock private DataSinkTableRepository dataSinkTableRepository;
  @Mock private DataSinkRemovalService dataSinkRemovalService;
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
    sink = new DataSink();
    sink.setId(UUID.randomUUID());
    sink.setDataSet(dataSet);
    sink.setDataSinkType(DataSinkType.POSTGIS);
    sink.setConfigurationLogicalUrn(SINK_URN);
    sink.setConfigurationUrn(SINK_URN + ":1.0.0");
  }

  /** A table of the storage whose definition entry names the given element. */
  private DataSinkTable table(String name, String element) {
    DataSinkTable table = new DataSinkTable();
    table.setId(UUID.randomUUID());
    table.setDataSet(dataSet);
    table.setDataSink(sink);
    table.setName(name);
    sink.getTables().add(table);
    return table;
  }

  private void stubElements(Map<UUID, String> elements) {
    when(dataSinkDefinitions.elementsById(sink)).thenReturn(elements);
  }

  private static DataSinkTableInputDTO entry(UUID id, String name, String element) {
    DataSinkTableInputDTO entry = new DataSinkTableInputDTO();
    entry.setId(id);
    entry.setName(name);
    entry.setElement(element);
    return entry;
  }

  private void stubNameFree(String name) {
    when(dataSinkTableRepository.findByDataSetIdAndNameIgnoreCase(dataSet.getId(), name))
        .thenReturn(Optional.empty());
  }

  private void stubSaveGivesId() {
    when(dataSinkTableRepository.save(any()))
        .thenAnswer(inv -> {
          DataSinkTable saved = inv.getArgument(0);
          saved.setId(UUID.randomUUID());
          return saved;
        });
  }

  /** Links a Pipeline whose graph has a sink node of the storage selecting the given table. */
  private void pipelineSelecting(DataSinkTable table) {
    Pipeline pipeline = new Pipeline();
    pipeline.setId(UUID.randomUUID());
    sink.getPipelines().add(pipeline);
    when(sinkNodes.of(pipeline))
        .thenReturn(
            List.of(
                new SinkNode(
                    "n1", SINK_URN + ":latest", table.getId().toString(), null, null, null)));
  }

  @Nested
  @DisplayName("a new entry")
  class NewEntry {

    @Test
    @DisplayName("Saves the row and names its id in the definition")
    void addsTheTable() {
      stubElements(Map.of());
      stubNameFree("roads");
      stubSaveGivesId();

      List<TableDefinition> definition =
          service.apply(sink, List.of(entry(null, "roads", ELEMENT)), false);

      DataSinkTable saved = sink.getTables().iterator().next();
      assertThat(saved.getName()).isEqualTo("roads");
      assertThat(saved.getDataSet()).isSameAs(dataSet);
      assertThat(definition).containsExactly(new TableDefinition(saved.getId(), "roads", ELEMENT));
      verify(dataStructureReferences).requireUsable(ELEMENT, "DataSinkTable", "element");
    }

    @Test
    @DisplayName("Rejects a name another table of the dataset has, ignoring case")
    void rejectsATakenName() {
      stubElements(Map.of());
      DataSinkTable other = new DataSinkTable();
      other.setId(UUID.randomUUID());
      other.setName("Roads");
      when(dataSinkTableRepository.findByDataSetIdAndNameIgnoreCase(dataSet.getId(), "roads"))
          .thenReturn(Optional.of(other));

      assertThatThrownBy(() -> service.apply(sink, List.of(entry(null, "roads", ELEMENT)), false))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessage("This dataset already has a table 'roads'");
      verify(dataSinkTableRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rejects the name of a table that waits for deletion")
    void rejectsTheNameOfAPendingTable() {
      stubElements(Map.of());
      DataSinkTable pending = new DataSinkTable();
      pending.setId(UUID.randomUUID());
      pending.setName("roads");
      pending.setProvisioned(true);
      pending.markPendingUnprovision();
      when(dataSinkTableRepository.findByDataSetIdAndNameIgnoreCase(dataSet.getId(), "roads"))
          .thenReturn(Optional.of(pending));

      assertThatThrownBy(() -> service.apply(sink, List.of(entry(null, "roads", ELEMENT)), false))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("is scheduled for deletion");
      assertThat(pending.getState()).isEqualTo(DataSinkState.PENDING_UNPROVISION);
    }

    @Test
    @DisplayName("Rejects an element that is not usable")
    void rejectsAnUnusableElement() {
      stubElements(Map.of());
      stubNameFree("roads");
      doThrow(new InvalidInputException("DataSinkTable", "element", "not available"))
          .when(dataStructureReferences)
          .requireUsable(ELEMENT, "DataSinkTable", "element");

      assertThatThrownBy(() -> service.apply(sink, List.of(entry(null, "roads", ELEMENT)), false))
          .isInstanceOf(InvalidInputException.class);
      verify(dataSinkTableRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rejects two entries with one name, ignoring case")
    void rejectsTwoEntriesWithOneName() {

      assertThatThrownBy(() ->
              service.apply(
                  sink,
                  List.of(entry(null, "roads", ELEMENT), entry(null, "ROADS", ELEMENT)),
                  false))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Two tables of the list are named 'ROADS'");
    }
  }

  @Nested
  @DisplayName("an entry with an id")
  class ExistingEntry {

    @Test
    @DisplayName("Keeps an unchanged table without any check")
    void keepsAnUnchangedTable() {
      DataSinkTable roads = table("roads", ELEMENT);
      roads.setProvisioned(true);
      stubElements(Map.of(roads.getId(), ELEMENT));

      List<TableDefinition> definition =
          service.apply(sink, List.of(entry(roads.getId(), "roads", ELEMENT)), false);

      assertThat(definition).containsExactly(new TableDefinition(roads.getId(), "roads", ELEMENT));
      verifyNoInteractions(dataStructureReferences);
      verify(dataSinkTableRepository, never()).findByDataSetIdAndNameIgnoreCase(any(), anyString());
    }

    @Test
    @DisplayName("Renames an unprovisioned table and changes its element after checking both")
    void renamesAndChangesAnUnprovisionedTable() {
      DataSinkTable roads = table("roads", ELEMENT);
      stubElements(Map.of(roads.getId(), ELEMENT));
      stubNameFree("streets");

      List<TableDefinition> definition =
          service.apply(sink, List.of(entry(roads.getId(), "streets", OTHER_ELEMENT)), false);

      assertThat(roads.getName()).isEqualTo("streets");
      assertThat(definition)
          .containsExactly(new TableDefinition(roads.getId(), "streets", OTHER_ELEMENT));
      verify(dataStructureReferences).requireUsable(OTHER_ELEMENT, "DataSinkTable", "element");
    }

    @Test
    @DisplayName("Renames a table that a sink node selects, which names it by id")
    void renamesASelectedTable() {
      DataSinkTable roads = table("roads", ELEMENT);
      stubElements(Map.of(roads.getId(), ELEMENT));
      stubNameFree("streets");

      service.apply(sink, List.of(entry(roads.getId(), "streets", ELEMENT)), false);

      assertThat(roads.getName()).isEqualTo("streets");
      verifyNoInteractions(sinkNodes);
    }

    @Test
    @DisplayName("Gives a table without Data structure version its first one")
    void givesATableItsFirstElement() {
      DataSinkTable roads = table("roads", null);
      stubElements(Map.of());

      List<TableDefinition> definition =
          service.apply(sink, List.of(entry(roads.getId(), "roads", ELEMENT)), false);

      assertThat(definition).containsExactly(new TableDefinition(roads.getId(), "roads", ELEMENT));
      verify(dataStructureReferences).requireUsable(ELEMENT, "DataSinkTable", "element");
    }

    @Test
    @DisplayName("Gives a provisioned table without Data structure version its first one")
    void givesAProvisionedTableItsFirstElement() {
      DataSinkTable roads = table("roads", null);
      roads.setProvisioned(true);
      stubElements(Map.of());

      List<TableDefinition> definition =
          service.apply(sink, List.of(entry(roads.getId(), "roads", ELEMENT)), false);

      assertThat(definition).containsExactly(new TableDefinition(roads.getId(), "roads", ELEMENT));
    }

    @Test
    @DisplayName("Rejects a rename or an element change of a provisioned table")
    void rejectsAChangeOfAProvisionedTable() {
      DataSinkTable roads = table("roads", ELEMENT);
      roads.setProvisioned(true);
      stubElements(Map.of(roads.getId(), ELEMENT));

      assertThatThrownBy(
              () -> service.apply(sink, List.of(entry(roads.getId(), "streets", ELEMENT)), false))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("The table is provisioned");
      assertThatThrownBy(() ->
              service.apply(sink, List.of(entry(roads.getId(), "roads", OTHER_ELEMENT)), false))
          .isInstanceOf(ResourceInUseException.class);
      assertThat(roads.getName()).isEqualTo("roads");
    }

    @Test
    @DisplayName("Rejects a rename onto the name of another table of the dataset")
    void rejectsARenameOntoATakenName() {
      DataSinkTable roads = table("roads", ELEMENT);
      stubElements(Map.of(roads.getId(), ELEMENT));
      DataSinkTable other = new DataSinkTable();
      other.setId(UUID.randomUUID());
      other.setName("streets");
      when(dataSinkTableRepository.findByDataSetIdAndNameIgnoreCase(dataSet.getId(), "streets"))
          .thenReturn(Optional.of(other));

      assertThatThrownBy(
              () -> service.apply(sink, List.of(entry(roads.getId(), "streets", ELEMENT)), false))
          .isInstanceOf(UniqueConstraintViolationException.class);
      assertThat(roads.getName()).isEqualTo("roads");
    }

    @Test
    @DisplayName("Rejects an id that is not a table of the storage")
    void rejectsAnUnknownId() {
      stubElements(Map.of());
      UUID unknown = UUID.randomUUID();

      assertThatThrownBy(
              () -> service.apply(sink, List.of(entry(unknown, "roads", ELEMENT)), false))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("is not a table of the Data storage");
    }

    @Test
    @DisplayName("Rejects two entries with one id")
    void rejectsTwoEntriesWithOneId() {
      DataSinkTable roads = table("roads", ELEMENT);
      stubElements(Map.of(roads.getId(), ELEMENT));

      assertThatThrownBy(() ->
              service.apply(
                  sink,
                  List.of(
                      entry(roads.getId(), "roads", ELEMENT),
                      entry(roads.getId(), "streets", ELEMENT)),
                  false))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Two entries of the list name table");
    }

    @Test
    @DisplayName("Rejects an entry for a table that waits for deletion")
    void rejectsAPendingTable() {
      DataSinkTable roads = table("roads", ELEMENT);
      roads.setProvisioned(true);
      roads.markPendingUnprovision();
      stubElements(Map.of());

      assertThatThrownBy(
              () -> service.apply(sink, List.of(entry(roads.getId(), "roads", ELEMENT)), false))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("scheduled for deletion");
    }
  }

  @Nested
  @DisplayName("a table the list leaves out")
  class RemovedTable {

    @Test
    @DisplayName("Deletes an unprovisioned table with its Layers at once")
    void deletesAnUnprovisionedTable() {
      DataSinkTable roads = table("roads", ELEMENT);
      Layer layer = new Layer();
      layer.setDataSet(dataSet);
      layer.setTable(roads);
      roads.getLayers().add(layer);
      dataSet.getLayers().add(layer);
      stubElements(Map.of(roads.getId(), ELEMENT));

      List<TableDefinition> definition = service.apply(sink, List.of(), false);

      assertThat(definition).isEmpty();
      assertThat(sink.getTables()).isEmpty();
      verify(dataSinkRemovalService).deleteLayer(layer);
      verify(dataSinkTableRepository).delete(roads);
    }

    @Test
    @DisplayName(
        "Keeps a confirmed provisioned table as pending until the next release, in the definition")
    void schedulesAProvisionedTable() {
      DataSinkTable roads = table("roads", ELEMENT);
      roads.setProvisioned(true);
      stubElements(Map.of(roads.getId(), ELEMENT));

      List<TableDefinition> definition = service.apply(sink, List.of(), true);

      assertThat(definition).containsExactly(new TableDefinition(roads.getId(), "roads", ELEMENT));
      assertThat(roads.getState()).isEqualTo(DataSinkState.PENDING_UNPROVISION);
      assertThat(sink.getModifiedAt()).isNotNull();
      assertThat(sink.getTables()).containsExactly(roads);
      verify(dataSinkTableRepository, never()).delete(any(DataSinkTable.class));
    }

    @Test
    @DisplayName("Rejects the removal of a provisioned table without confirmation")
    void rejectsAnUnconfirmedRemovalOfAProvisionedTable() {
      DataSinkTable roads = table("roads", ELEMENT);
      roads.setProvisioned(true);
      Layer layer = new Layer();
      layer.setLayerName("roads");
      layer.setDataSet(dataSet);
      layer.setTable(roads);
      roads.getLayers().add(layer);
      stubElements(Map.of(roads.getId(), ELEMENT));

      assertThatThrownBy(() -> service.apply(sink, List.of(), false))
          .isInstanceOfSatisfying(
              RemovalNotConfirmedException.class,
              e -> {
                assertThat(e.getRemoval().tables())
                    .containsExactly(new UnconfirmedRemoval.RemovedTable(roads.getId(), "roads"));
                assertThat(e.getRemoval().layers())
                    .extracting(UnconfirmedRemoval.RemovedLayer::layerName)
                    .containsExactly("roads");
              });
      assertThat(roads.getState()).isEqualTo(DataSinkState.ACTIVE);
      assertThat(roads.getLayers()).containsExactly(layer);
      verify(dataSinkRemovalService, never()).deleteLayer(any(Layer.class));
    }

    @Test
    @DisplayName("Rejects the removal of a table that a sink node selects")
    void rejectsTheRemovalOfASelectedTable() {
      DataSinkTable roads = table("roads", ELEMENT);
      stubElements(Map.of(roads.getId(), ELEMENT));
      pipelineSelecting(roads);

      assertThatThrownBy(() -> service.apply(sink, List.of(), false))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("Cannot remove table roads: a sink node selects it");
      assertThat(sink.getTables()).containsExactly(roads);
      verify(dataSinkTableRepository, never()).delete(any(DataSinkTable.class));
    }

    @Test
    @DisplayName("Leaves a table that already waits for deletion alone, in the definition")
    void leavesAPendingTableAlone() {
      DataSinkTable old = table("old_roads", ELEMENT);
      old.setProvisioned(true);
      old.markPendingUnprovision();
      stubElements(Map.of(old.getId(), ELEMENT));

      List<TableDefinition> definition = service.apply(sink, List.of(), false);

      assertThat(definition)
          .containsExactly(new TableDefinition(old.getId(), "old_roads", ELEMENT));
      assertThat(sink.getTables()).containsExactly(old);
      verifyNoInteractions(sinkNodes);
    }
  }
}
