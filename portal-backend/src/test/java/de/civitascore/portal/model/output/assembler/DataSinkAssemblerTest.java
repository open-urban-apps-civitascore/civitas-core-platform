package de.civitascore.portal.model.output.assembler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.portal.mapper.DataSinkMapper;
import de.civitascore.portal.mapper.DataSinkTableMapper;
import de.civitascore.portal.mapper.DataStructureVersionMapper;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.output.DataSinkEntityTypeOutputDTO;
import de.civitascore.portal.model.output.DataSinkOutputDTO;
import de.civitascore.portal.model.output.DataSinkStatus;
import de.civitascore.portal.model.output.DataSinkTableOutputDTO;
import de.civitascore.portal.model.output.summary.DataStructureVersionSummaryDTO;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.service.DataSinkDefinitions;
import de.civitascore.portal.service.DataSinkDefinitions.EntityTypeDefinition;
import de.civitascore.portal.service.DataSinkDefinitions.TableDefinition;
import de.civitascore.portal.service.GoverningVersionLookup;
import java.util.List;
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
class DataSinkAssemblerTest {

  private static final String ELEMENT =
      "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0";

  @Mock private DataSinkMapper dataSinkMapper;
  @Mock private DataSinkTableMapper dataSinkTableMapper;
  @Mock private DataSinkDefinitions dataSinkDefinitions;
  @Mock private GoverningVersionLookup governingVersions;
  @Mock private DataStructureVersionMapper dataStructureVersionMapper;
  @Mock private LayerRepository layerRepository;

  @InjectMocks private DataSinkAssembler assembler;

  private DataSet dataSet;

  @BeforeEach
  void setUp() {
    dataSet = new DataSet();
    dataSet.setId(UUID.randomUUID());
    dataSet.setName("ds");
    // The case-insensitive lookup is the real one over the stubbed table list.
    lenient().when(dataSinkDefinitions.elementsByName(any())).thenCallRealMethod();
    // The mapper copies the plain fields; the assembler adds everything else.
    lenient()
        .when(dataSinkTableMapper.toOutput(any(DataSinkTable.class)))
        .thenAnswer(inv -> {
          DataSinkTableOutputDTO dto = new DataSinkTableOutputDTO();
          dto.setName(inv.<DataSinkTable>getArgument(0).getName());
          return dto;
        });
  }

  private DataSink storage(DataSinkType type) {
    DataSink sink = new DataSink();
    sink.setId(UUID.randomUUID());
    sink.setDataSet(dataSet);
    sink.setDataSinkType(type);
    return sink;
  }

  private DataSinkTable table(DataSink sink, String name) {
    DataSinkTable table = new DataSinkTable();
    table.setId(UUID.randomUUID());
    table.setDataSet(dataSet);
    table.setDataSink(sink);
    table.setName(name);
    sink.getTables().add(table);
    return table;
  }

  private DataSinkEntityType entityType(DataSink sink, String name) {
    DataSinkEntityType type = new DataSinkEntityType();
    type.setId(UUID.randomUUID());
    type.setDataSet(dataSet);
    type.setDataSink(sink);
    type.setEntityType(name);
    sink.getEntityTypes().add(type);
    return type;
  }

  private DataStructureVersionSummaryDTO stubResolvedVersion(String element) {
    DataStructureVersion version = new DataStructureVersion();
    version.setId(UUID.randomUUID());
    DataStructureVersionSummaryDTO summary = new DataStructureVersionSummaryDTO();
    summary.setId(version.getId());
    when(governingVersions.governing(element)).thenReturn(Optional.of(version));
    when(dataStructureVersionMapper.toSummary(version)).thenReturn(summary);
    return summary;
  }

  @Nested
  @DisplayName("enrichDto() — status")
  class Status {

    @Test
    @DisplayName("An active storage not yet provisioned is CONFIGURED")
    void configured() {
      DataSink sink = storage(DataSinkType.FROST);

      assertThat(assembler.enrichDto(new DataSinkOutputDTO(), sink).getStatus())
          .isEqualTo(DataSinkStatus.CONFIGURED);
    }

    @Test
    @DisplayName("An active provisioned storage is PROVISIONED")
    void provisioned() {
      DataSink sink = storage(DataSinkType.FROST);
      sink.setProvisioned(true);

      assertThat(assembler.enrichDto(new DataSinkOutputDTO(), sink).getStatus())
          .isEqualTo(DataSinkStatus.PROVISIONED);
    }

    @Test
    @DisplayName("A storage that waits for deletion is SCHEDULED_FOR_DELETION")
    void scheduledForDeletion() {
      DataSink sink = storage(DataSinkType.FROST);
      sink.setProvisioned(true);
      sink.markPendingUnprovision();

      assertThat(assembler.enrichDto(new DataSinkOutputDTO(), sink).getStatus())
          .isEqualTo(DataSinkStatus.SCHEDULED_FOR_DELETION);
    }
  }

  @Nested
  @DisplayName("enrichDto() — usage flags")
  class UsageFlags {

    @Test
    @DisplayName("inUseByPipeline follows the linked Pipelines")
    void inUseByPipeline() {
      DataSink linked = storage(DataSinkType.FROST);
      linked.getPipelines().add(new Pipeline());
      DataSink unlinked = storage(DataSinkType.NGSI_LD);

      assertThat(assembler.enrichDto(new DataSinkOutputDTO(), linked).isInUseByPipeline()).isTrue();
      assertThat(assembler.enrichDto(new DataSinkOutputDTO(), unlinked).isInUseByPipeline())
          .isFalse();
    }

    @Test
    @DisplayName("inUseByLayer is true when a Layer shows a table of the storage")
    void inUseByLayer() {
      DataSink sink = storage(DataSinkType.POSTGIS);
      when(layerRepository.existsByTableDataSinkId(sink.getId())).thenReturn(true);

      assertThat(assembler.enrichDto(new DataSinkOutputDTO(), sink).isInUseByLayer()).isTrue();
    }

    @Test
    @DisplayName("inUseByLayer is false when no Layer shows a table of the storage")
    void notInUseByLayer() {
      DataSink sink = storage(DataSinkType.POSTGIS);
      when(layerRepository.existsByTableDataSinkId(sink.getId())).thenReturn(false);

      assertThat(assembler.enrichDto(new DataSinkOutputDTO(), sink).isInUseByLayer()).isFalse();
    }
  }

  @Nested
  @DisplayName("enrichDto() — tables")
  class Tables {

    @Test
    @DisplayName("Lists the tables by name with element and Data structure version")
    void listsTablesWithElement() {
      DataSink sink = storage(DataSinkType.POSTGIS);
      DataSinkTable roads = table(sink, "roads");
      DataSinkTable bridges = table(sink, "bridges");
      when(dataSinkDefinitions.tablesOf(sink))
          .thenReturn(
              List.of(
                  new TableDefinition("ROADS", ELEMENT), new TableDefinition("bridges", ELEMENT)));
      DataStructureVersionSummaryDTO summary = stubResolvedVersion(ELEMENT);
      when(layerRepository.existsByTableId(roads.getId())).thenReturn(true);
      when(layerRepository.existsByTableId(bridges.getId())).thenReturn(false);

      DataSinkOutputDTO dto = assembler.enrichDto(new DataSinkOutputDTO(), sink);

      assertThat(dto.getTables())
          .extracting(DataSinkTableOutputDTO::getName)
          .containsExactly("bridges", "roads");
      assertThat(dto.getTables())
          .allSatisfy(table -> {
            assertThat(table.getElement()).isEqualTo(ELEMENT);
            assertThat(table.getDataStructureVersion()).isSameAs(summary);
            assertThat(table.getStatus()).isEqualTo(DataSinkStatus.CONFIGURED);
          });
      assertThat(dto.getTables())
          .extracting(DataSinkTableOutputDTO::isInUseByLayer)
          .containsExactly(false, true);
    }

    @Test
    @DisplayName("Gives a provisioned table PROVISIONED and a pending one no element")
    void tableStatusAndPendingElement() {
      DataSink sink = storage(DataSinkType.POSTGIS);
      table(sink, "roads").setProvisioned(true);
      DataSinkTable old = table(sink, "old_roads");
      old.setProvisioned(true);
      old.markPendingUnprovision();
      when(dataSinkDefinitions.tablesOf(sink))
          .thenReturn(List.of(new TableDefinition("roads", ELEMENT)));
      stubResolvedVersion(ELEMENT);

      List<DataSinkTableOutputDTO> tables =
          assembler.enrichDto(new DataSinkOutputDTO(), sink).getTables();

      assertThat(tables)
          .extracting(DataSinkTableOutputDTO::getName)
          .containsExactly("old_roads", "roads");
      assertThat(tables.get(0).getStatus()).isEqualTo(DataSinkStatus.SCHEDULED_FOR_DELETION);
      assertThat(tables.get(0).getElement()).isNull();
      assertThat(tables.get(0).getDataStructureVersion()).isNull();
      assertThat(tables.get(1).getStatus()).isEqualTo(DataSinkStatus.PROVISIONED);
    }

    @Test
    @DisplayName("Gives an active table of a pending storage SCHEDULED_FOR_DELETION")
    void tableOfPendingStorage() {
      DataSink pending = storage(DataSinkType.POSTGIS);
      pending.markPendingUnprovision();
      DataSinkTable table = new DataSinkTable();
      table.setId(UUID.randomUUID());
      table.setDataSink(pending);
      table.setName("roads");

      DataSinkTableOutputDTO dto = assembler.toOutput(table);

      assertThat(dto.getStatus()).isEqualTo(DataSinkStatus.SCHEDULED_FOR_DELETION);
    }

    @Test
    @DisplayName("Keeps the element but no version when the element resolves to nothing")
    void unresolvedElement() {
      DataSink sink = storage(DataSinkType.POSTGIS);
      DataSinkTable table = table(sink, "roads");
      when(dataSinkDefinitions.tablesOf(sink))
          .thenReturn(List.of(new TableDefinition("roads", ELEMENT)));
      when(governingVersions.governing(ELEMENT)).thenReturn(Optional.empty());

      DataSinkTableOutputDTO dto = assembler.toOutput(table);

      assertThat(dto.getElement()).isEqualTo(ELEMENT);
      assertThat(dto.getDataStructureVersion()).isNull();
    }

    @Test
    @DisplayName("Gives a storage without tables an empty list")
    void noTables() {
      DataSink sink = storage(DataSinkType.FROST);

      assertThat(assembler.enrichDto(new DataSinkOutputDTO(), sink).getTables()).isEmpty();
    }
  }

  @Nested
  @DisplayName("enrichDto() — entity types")
  class EntityTypes {

    private static final String OTHER_ELEMENT =
        "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.1.0";

    @Test
    @DisplayName("Lists the entity types by name with element, version and status")
    void listsEntityTypesWithElement() {
      DataSink sink = storage(DataSinkType.NGSI_LD);
      DataSinkEntityType weather = entityType(sink, "WeatherObserved");
      weather.setProvisioned(true);
      DataSinkEntityType station = entityType(sink, "Station");
      when(dataSinkDefinitions.entityTypesOf(sink))
          .thenReturn(
              List.of(
                  new EntityTypeDefinition("WeatherObserved", ELEMENT),
                  new EntityTypeDefinition("Station", OTHER_ELEMENT)));
      DataStructureVersionSummaryDTO summary = stubResolvedVersion(ELEMENT);
      when(governingVersions.governing(OTHER_ELEMENT)).thenReturn(Optional.empty());

      List<DataSinkEntityTypeOutputDTO> types =
          assembler.enrichDto(new DataSinkOutputDTO(), sink).getEntityTypes();

      assertThat(types)
          .extracting(DataSinkEntityTypeOutputDTO::getEntityType)
          .containsExactly("Station", "WeatherObserved");
      DataSinkEntityTypeOutputDTO first = types.get(0);
      assertThat(first.getId()).isEqualTo(station.getId());
      assertThat(first.getDataSinkId()).isEqualTo(sink.getId());
      assertThat(first.getElement()).isEqualTo(OTHER_ELEMENT);
      assertThat(first.getDataStructureVersion()).isNull();
      assertThat(first.getStatus()).isEqualTo(DataSinkStatus.CONFIGURED);
      DataSinkEntityTypeOutputDTO second = types.get(1);
      assertThat(second.getId()).isEqualTo(weather.getId());
      assertThat(second.getElement()).isEqualTo(ELEMENT);
      assertThat(second.getDataStructureVersion()).isSameAs(summary);
      assertThat(second.getStatus()).isEqualTo(DataSinkStatus.PROVISIONED);
    }

    @Test
    @DisplayName("Gives an entity type of a pending storage SCHEDULED_FOR_DELETION")
    void entityTypeOfPendingStorage() {
      DataSink sink = storage(DataSinkType.NGSI_LD);
      DataSinkEntityType weather = entityType(sink, "WeatherObserved");
      weather.setProvisioned(true);
      sink.markPendingUnprovision();

      List<DataSinkEntityTypeOutputDTO> types =
          assembler.toEntityTypeOutput(sink, List.of(weather));

      assertThat(types)
          .singleElement()
          .satisfies(type -> {
            assertThat(type.getStatus()).isEqualTo(DataSinkStatus.SCHEDULED_FOR_DELETION);
            assertThat(type.getElement()).isNull();
          });
    }

    @Test
    @DisplayName("Gives a storage without entity types an empty list and reads no definition")
    void noEntityTypes() {
      DataSink sink = storage(DataSinkType.NGSI_LD);

      assertThat(assembler.enrichDto(new DataSinkOutputDTO(), sink).getEntityTypes()).isEmpty();
      verify(dataSinkDefinitions, never()).entityTypesOf(any());
    }
  }
}
