package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.input.DataSinkEntityTypeInputDTO;
import de.civitascore.portal.repository.DataSinkEntityTypeRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.service.DataSinkDefinitions.EntityTypeDefinition;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DataSinkEntityTypeServiceTest {

  private static final String SINK_URN =
      "urn:core:platform:civitas:datasink:common:00000000-0000-4000-8000-000000000014";
  private static final String ELEMENT =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0";
  private static final String OTHER_ELEMENT =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.1.0";

  @Mock private DataSinkRepository dataSinkRepository;
  @Mock private DataSinkEntityTypeRepository dataSinkEntityTypeRepository;
  @Mock private DataSetMutationGuard dataSetMutationGuard;
  @Mock private DataSinkDefinitions dataSinkDefinitions;
  @Mock private DataStructureReferences dataStructureReferences;

  @InjectMocks private DataSinkEntityTypeService service;

  private DataSet dataSet;
  private DataSink sink;

  @BeforeEach
  void createStorage() {
    dataSet = new DataSet();
    dataSet.setId(UUID.randomUUID());
    dataSet.setName("ds");
    sink = storage(DataSinkType.NGSI_LD);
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

  private DataSinkEntityType entityType(String name) {
    DataSinkEntityType type = new DataSinkEntityType();
    type.setId(UUID.randomUUID());
    type.setDataSet(dataSet);
    type.setDataSink(sink);
    type.setEntityType(name);
    sink.getEntityTypes().add(type);
    return type;
  }

  private static DataSinkEntityTypeInputDTO input(String entityType, String element) {
    DataSinkEntityTypeInputDTO input = new DataSinkEntityTypeInputDTO();
    input.setEntityType(entityType);
    input.setElement(element);
    return input;
  }

  private void stubStorage(DataSink storage) {
    when(dataSinkRepository.findByIdWithRelations(storage.getId()))
        .thenReturn(Optional.of(storage));
  }

  @SuppressWarnings("unchecked")
  private List<EntityTypeDefinition> storedDefinitions() {
    ArgumentCaptor<List<EntityTypeDefinition>> definitions = ArgumentCaptor.forClass(List.class);
    verify(dataSinkDefinitions).storeEntityTypes(eq(sink), definitions.capture());
    return definitions.getValue();
  }

  @Nested
  @DisplayName("create()")
  class Create {

    @Test
    @DisplayName("Saves the row and adds the entity type to the storage definition")
    void createsEntityType() {
      stubStorage(sink);
      entityType("Station");
      when(dataSinkDefinitions.entityTypesOf(sink))
          .thenReturn(List.of(new EntityTypeDefinition("Station", OTHER_ELEMENT)));
      when(dataSinkEntityTypeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSinkEntityType created =
          service.create(dataSet.getId(), sink.getId(), input("WeatherObserved", ELEMENT));

      assertThat(created.getEntityType()).isEqualTo("WeatherObserved");
      assertThat(created.getDataSink()).isSameAs(sink);
      assertThat(created.getDataSet()).isSameAs(dataSet);
      assertThat(created.isProvisioned()).isFalse();
      assertThat(sink.getEntityTypes()).contains(created);
      assertThat(storedDefinitions())
          .containsExactly(
              new EntityTypeDefinition("Station", OTHER_ELEMENT),
              new EntityTypeDefinition("WeatherObserved", ELEMENT));
      verify(dataSetMutationGuard).requireMutable(sink, "create DataSinkEntityType");
      verify(dataStructureReferences).requireUsable(ELEMENT, "DataSinkEntityType", "element");
      verify(dataSinkEntityTypeRepository).save(created);
    }

    @ParameterizedTest
    @EnumSource(
        value = DataSinkType.class,
        names = {"POSTGIS", "FROST"})
    @DisplayName("Rejects an entity type for a storage that is not NGSI_LD")
    void rejectsOtherStorageTypes(DataSinkType type) {
      DataSink other = storage(type);
      stubStorage(other);

      assertThatThrownBy(() ->
              service.create(dataSet.getId(), other.getId(), input("WeatherObserved", ELEMENT)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Only an NGSI_LD Data storage has entity types");

      verifyNoInteractions(dataSinkDefinitions, dataSinkEntityTypeRepository);
    }

    @Test
    @DisplayName("Rejects an entity type for a storage scheduled for deletion")
    void rejectsPendingStorage() {
      sink.markPendingUnprovision();
      stubStorage(sink);

      assertThatThrownBy(() ->
              service.create(dataSet.getId(), sink.getId(), input("WeatherObserved", ELEMENT)))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("scheduled for deletion");

      verifyNoInteractions(dataSinkDefinitions, dataSinkEntityTypeRepository);
    }

    @Test
    @DisplayName("Rejects an entity type the storage already has")
    void rejectsExistingEntityType() {
      stubStorage(sink);
      entityType("WeatherObserved");

      assertThatThrownBy(() ->
              service.create(
                  dataSet.getId(), sink.getId(), input("WeatherObserved", OTHER_ELEMENT)))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("'WeatherObserved'");

      verifyNoInteractions(dataSinkDefinitions, dataSinkEntityTypeRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1Weather", "Weather-Observed", "Weather Observed", ""})
    @DisplayName("Rejects an entity type that does not match the pattern")
    void rejectsInvalidName(String entityType) {
      stubStorage(sink);

      assertThatThrownBy(
              () -> service.create(dataSet.getId(), sink.getId(), input(entityType, ELEMENT)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("entityType must start with a letter");

      verifyNoInteractions(dataSinkDefinitions, dataSinkEntityTypeRepository);
    }

    @Test
    @DisplayName("Rejects an entity type longer than 63 characters")
    void rejectsTooLongName() {
      stubStorage(sink);

      assertThatThrownBy(
              () -> service.create(dataSet.getId(), sink.getId(), input("W".repeat(64), ELEMENT)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("at most 63 characters");
    }

    @Test
    @DisplayName("Rejects an entity type that is an NGSI-LD core term")
    void rejectsCoreTerm() {
      stubStorage(sink);

      assertThatThrownBy(
              () -> service.create(dataSet.getId(), sink.getId(), input("Property", ELEMENT)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("'Property' is a term of the NGSI-LD core context");

      verifyNoInteractions(dataSinkDefinitions, dataSinkEntityTypeRepository);
    }

    @Test
    @DisplayName("Rejects an element that is not usable before any write")
    void rejectsUnusableElement() {
      stubStorage(sink);
      doThrow(new InvalidInputException("DataSinkEntityType", "element", "not available"))
          .when(dataStructureReferences)
          .requireUsable(ELEMENT, "DataSinkEntityType", "element");

      assertThatThrownBy(() ->
              service.create(dataSet.getId(), sink.getId(), input("WeatherObserved", ELEMENT)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("not available");

      verifyNoInteractions(dataSinkDefinitions, dataSinkEntityTypeRepository);
      assertThat(sink.getEntityTypes()).isEmpty();
    }

    @Test
    @DisplayName("Rejects a storage of another dataset as not found")
    void rejectsStorageOfOtherDataset() {
      stubStorage(sink);

      assertThatThrownBy(() ->
              service.create(UUID.randomUUID(), sink.getId(), input("WeatherObserved", ELEMENT)))
          .isInstanceOf(ResourceNotFoundException.class);

      verifyNoInteractions(dataSinkDefinitions, dataSinkEntityTypeRepository);
    }
  }
}
