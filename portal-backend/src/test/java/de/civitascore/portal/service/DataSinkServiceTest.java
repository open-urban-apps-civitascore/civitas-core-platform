package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.configuration.NgsiLdProperties;
import de.civitascore.portal.mapper.DataSinkMapper;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.input.DataSinkConfigurationInputDTO;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.model.input.DataSinkTableInputDTO;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.service.DataSinkDefinitions.TableDefinition;
import de.civitascore.portal.service.removal.DataSinkChange;
import de.civitascore.portal.service.removal.DataSinkRemovalService;
import de.civitascore.portal.service.removal.PreparedDataSinkChange;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

@ExtendWith(MockitoExtension.class)
class DataSinkServiceTest {

  private static final String ELEMENT =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0";

  @Mock private DataSinkRepository dataSinkRepository;
  @Mock private DataSinkMapper dataSinkMapper;
  @Mock private DataSetRepository dataSetRepository;
  @Mock private DataSetMutationGuard dataSetMutationGuard;
  @Mock private DataSinkRemovalService dataSinkRemovalService;
  @Mock private DataSinkDefinitions dataSinkDefinitions;
  @Mock private DataSinkTableService dataSinkTableService;
  @Mock private DataSinkEntityTypeService dataSinkEntityTypeService;

  private DataSinkService service(boolean ngsiLdEnabled) {
    return new DataSinkService(
        dataSinkRepository,
        dataSinkMapper,
        dataSetRepository,
        dataSetMutationGuard,
        new NgsiLdProperties(ngsiLdEnabled),
        dataSinkRemovalService,
        dataSinkDefinitions,
        dataSinkTableService,
        dataSinkEntityTypeService);
  }

  private static DataSet dataSet(UUID id) {
    DataSet ds = new DataSet();
    ds.setId(id);
    ds.setName("ds");
    return ds;
  }

  private static DataSinkInputDTO input(UUID dataSetId, DataSinkType type) {
    DataSinkInputDTO input = new DataSinkInputDTO();
    input.setDataSetId(dataSetId);
    input.setDataSinkType(type);
    return input;
  }

  private static DataSink storage(DataSet dataSet, DataSinkType type) {
    DataSink sink = new DataSink();
    sink.setId(UUID.randomUUID());
    sink.setDataSet(dataSet);
    sink.setDataSinkType(type);
    return sink;
  }

  /** Stubs the create path up to the save; the saved storage gets an id. */
  private void stubCreate(DataSet dataSet, DataSinkType type) {
    when(dataSinkMapper.toEntity(any()))
        .thenAnswer(inv -> {
          DataSink entity = new DataSink();
          entity.setDataSinkType(type);
          return entity;
        });
    when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));
    when(dataSinkRepository.save(any()))
        .thenAnswer(inv -> {
          DataSink saved = inv.getArgument(0);
          saved.setId(UUID.randomUUID());
          return saved;
        });
  }

  @Nested
  @DisplayName("create()")
  class Create {

    @ParameterizedTest
    @EnumSource(DataSinkType.class)
    @DisplayName("Creates a storage of each type and stores its empty definition")
    void createsStorageOfEachType(DataSinkType type) {
      DataSet dataSet = dataSet(UUID.randomUUID());
      when(dataSinkRepository.findByDataSetId(dataSet.getId())).thenReturn(List.of());
      stubCreate(dataSet, type);

      DataSink created = service(true).create(input(dataSet.getId(), type));

      assertThat(created.getDataSet()).isSameAs(dataSet);
      assertThat(created.getDataSinkType()).isEqualTo(type);
      assertThat(created.getPipelines()).isEmpty();
      if (type == DataSinkType.NGSI_LD) {
        verify(dataSinkDefinitions).storeEntityTypes(created, List.of());
      } else {
        verify(dataSinkDefinitions).store(created, List.of());
      }
    }

    @Test
    @DisplayName("Creates a POSTGIS storage with its tables and stores them in its definition")
    void createsStorageWithTables() {
      DataSet dataSet = dataSet(UUID.randomUUID());
      when(dataSinkRepository.findByDataSetId(dataSet.getId())).thenReturn(List.of());
      stubCreate(dataSet, DataSinkType.POSTGIS);
      DataSinkInputDTO input = input(dataSet.getId(), DataSinkType.POSTGIS);
      input.setConfiguration(configurationWithTable("roads"));
      List<TableDefinition> tables =
          List.of(new TableDefinition(UUID.randomUUID(), "roads", ELEMENT));
      when(dataSinkTableService.apply(any(), eq(input.getConfiguration().getTables())))
          .thenReturn(tables);

      DataSink created = service(true).create(input);

      verify(dataSinkDefinitions).store(created, tables);
    }

    @Test
    @DisplayName("Rejects tables in the configuration of a storage that is not POSTGIS")
    void rejectsTablesOnAnotherType() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = input(dataSetId, DataSinkType.FROST);
      input.setConfiguration(configurationWithTable("roads"));

      assertThatThrownBy(() -> service(true).create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Only a POSTGIS Data storage has tables");
      verify(dataSinkRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rejects an NGSI_LD storage when NGSI-LD is off")
    void rejectsNgsiLdWhenDisabled() {
      UUID dataSetId = UUID.randomUUID();

      assertThatThrownBy(() -> service(false).create(input(dataSetId, DataSinkType.NGSI_LD)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled");
      verify(dataSinkRepository, never()).save(any());
      verifyNoInteractions(dataSinkDefinitions);
    }

    @Test
    @DisplayName("Creates a POSTGIS storage also when NGSI-LD is off")
    void createsPostgisWhenNgsiLdDisabled() {
      DataSet dataSet = dataSet(UUID.randomUUID());
      when(dataSinkRepository.findByDataSetId(dataSet.getId())).thenReturn(List.of());
      stubCreate(dataSet, DataSinkType.POSTGIS);

      assertThat(service(false).create(input(dataSet.getId(), DataSinkType.POSTGIS))).isNotNull();
    }

    @Test
    @DisplayName("Rejects a second storage of a type the dataset already has")
    void rejectsSecondStorageOfType() {
      DataSet dataSet = dataSet(UUID.randomUUID());
      when(dataSinkRepository.findByDataSetId(dataSet.getId()))
          .thenReturn(List.of(storage(dataSet, DataSinkType.FROST)));

      assertThatThrownBy(() -> service(true).create(input(dataSet.getId(), DataSinkType.FROST)))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("This dataset already has a FROST Data storage");
      verify(dataSinkRepository, never()).save(any());
    }

    @Test
    @DisplayName("Rejects a new storage while the old one of the type waits for deletion")
    void rejectsNewStorageWhileOldIsPending() {
      DataSet dataSet = dataSet(UUID.randomUUID());
      DataSink pending = storage(dataSet, DataSinkType.POSTGIS);
      pending.markPendingUnprovision();
      when(dataSinkRepository.findByDataSetId(dataSet.getId())).thenReturn(List.of(pending));

      assertThatThrownBy(() -> service(true).create(input(dataSet.getId(), DataSinkType.POSTGIS)))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("POSTGIS Data storage of this dataset is scheduled for deletion")
          .hasMessageContaining("release the dataset first");
      verify(dataSinkRepository, never()).save(any());
    }

    @Test
    @DisplayName("Creates a storage beside a storage of another type")
    void createsBesideOtherType() {
      DataSet dataSet = dataSet(UUID.randomUUID());
      when(dataSinkRepository.findByDataSetId(dataSet.getId()))
          .thenReturn(List.of(storage(dataSet, DataSinkType.POSTGIS)));
      stubCreate(dataSet, DataSinkType.FROST);

      assertThat(service(true).create(input(dataSet.getId(), DataSinkType.FROST))).isNotNull();
    }

    @Test
    @DisplayName("Rejects a storage in a dataset that does not exist")
    void rejectsUnknownDataSet() {
      UUID dataSetId = UUID.randomUUID();
      when(dataSinkRepository.findByDataSetId(dataSetId)).thenReturn(List.of());
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> service(true).create(input(dataSetId, DataSinkType.FROST)))
          .isInstanceOf(ResourceNotFoundException.class);
      verifyNoInteractions(dataSinkDefinitions);
    }

    @Test
    @DisplayName("Rejects a storage in a dataset that cannot change")
    void rejectsImmutableDataSet() {
      UUID dataSetId = UUID.randomUUID();
      doThrow(new AccessDeniedException("released"))
          .when(dataSetMutationGuard)
          .requireMutable(dataSetId, "create DataSink");

      assertThatThrownBy(() -> service(true).create(input(dataSetId, DataSinkType.FROST)))
          .isInstanceOf(AccessDeniedException.class);
      verify(dataSinkRepository, never()).save(any());
    }
  }

  @Nested
  @DisplayName("update()")
  class Update {

    @Test
    @DisplayName("Applies the tables of the configuration and stores them in the definition")
    void appliesTheTables() {
      DataSet dataSet = dataSet(UUID.randomUUID());
      DataSink sink = storage(dataSet, DataSinkType.POSTGIS);
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));
      when(dataSetRepository.findById(dataSet.getId())).thenReturn(Optional.of(dataSet));
      when(dataSinkRepository.save(sink)).thenReturn(sink);
      DataSinkInputDTO input = input(dataSet.getId(), DataSinkType.POSTGIS);
      input.setConfiguration(configurationWithTable("roads"));
      List<TableDefinition> tables =
          List.of(new TableDefinition(UUID.randomUUID(), "roads", ELEMENT));
      when(dataSinkTableService.apply(sink, input.getConfiguration().getTables()))
          .thenReturn(tables);

      service(true).update(dataSet.getId(), sink.getId(), input);

      verify(dataSinkDefinitions).store(sink, tables);
    }

    @Test
    @DisplayName("Rejects a change of the type")
    void rejectsATypeChange() {
      DataSet dataSet = dataSet(UUID.randomUUID());
      DataSink sink = storage(dataSet, DataSinkType.POSTGIS);
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));

      assertThatThrownBy(() ->
              service(true)
                  .update(
                      dataSet.getId(), sink.getId(), input(dataSet.getId(), DataSinkType.FROST)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("cannot change");
      verify(dataSinkDefinitions, never()).store(any(), any());
    }

    @Test
    @DisplayName("Rejects a change of a storage that waits for deletion")
    void rejectsAPendingStorage() {
      DataSet dataSet = dataSet(UUID.randomUUID());
      DataSink sink = storage(dataSet, DataSinkType.POSTGIS);
      sink.markPendingUnprovision();
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));

      assertThatThrownBy(() ->
              service(true)
                  .update(
                      dataSet.getId(), sink.getId(), input(dataSet.getId(), DataSinkType.POSTGIS)))
          .isInstanceOf(ResourceInUseException.class);
      verify(dataSinkTableService, never()).apply(any(), any());
    }
  }

  private static DataSinkConfigurationInputDTO configurationWithTable(String name) {
    DataSinkTableInputDTO table = new DataSinkTableInputDTO();
    table.setName(name);
    table.setElement(ELEMENT);
    DataSinkConfigurationInputDTO configuration = new DataSinkConfigurationInputDTO();
    configuration.getTables().add(table);
    return configuration;
  }

  @Nested
  @DisplayName("delete()")
  class Delete {

    @Test
    @DisplayName("Hands the delete to the removal service with the data-loss confirmation")
    void delegatesToRemovalService() {
      DataSet dataSet = dataSet(UUID.randomUUID());
      DataSink sink = storage(dataSet, DataSinkType.POSTGIS);
      PreparedDataSinkChange prepared = mock(PreparedDataSinkChange.class);
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));
      when(dataSinkRemovalService.prepare(DataSinkChange.deleteDataSink(sink), true))
          .thenReturn(prepared);

      service(true).delete(dataSet.getId(), sink.getId(), true);

      verify(dataSinkRemovalService).apply(prepared);
    }

    @Test
    @DisplayName("Does not confirm data loss on a delete without the flag")
    void deleteByIdDoesNotConfirm() {
      DataSink sink = storage(dataSet(UUID.randomUUID()), DataSinkType.FROST);
      PreparedDataSinkChange prepared = mock(PreparedDataSinkChange.class);
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));
      when(dataSinkRemovalService.prepare(DataSinkChange.deleteDataSink(sink), false))
          .thenReturn(prepared);

      service(true).deleteById(sink.getId());

      verify(dataSinkRemovalService).apply(prepared);
    }

    @Test
    @DisplayName("Rejects the delete of a storage that already waits for deletion")
    void rejectsPendingStorage() {
      DataSet dataSet = dataSet(UUID.randomUUID());
      DataSink pending = storage(dataSet, DataSinkType.POSTGIS);
      pending.markPendingUnprovision();
      when(dataSinkRepository.findByIdWithRelations(pending.getId()))
          .thenReturn(Optional.of(pending));

      assertThatThrownBy(() -> service(true).delete(dataSet.getId(), pending.getId(), true))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("already scheduled for deletion");
      verifyNoInteractions(dataSinkRemovalService);
    }

    @Test
    @DisplayName("Does not find a storage of another dataset")
    void rejectsStorageOfOtherDataSet() {
      DataSink sink = storage(dataSet(UUID.randomUUID()), DataSinkType.FROST);
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));

      assertThatThrownBy(() -> service(true).delete(UUID.randomUUID(), sink.getId(), false))
          .isInstanceOf(ResourceNotFoundException.class);
      verifyNoInteractions(dataSinkRemovalService);
    }

    @Test
    @DisplayName("Does not find a storage that does not exist")
    void rejectsUnknownStorage() {
      UUID id = UUID.randomUUID();
      when(dataSinkRepository.findByIdWithRelations(id)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> service(true).deleteById(id, false))
          .isInstanceOf(ResourceNotFoundException.class);
      verifyNoInteractions(dataSinkRemovalService);
    }
  }
}
