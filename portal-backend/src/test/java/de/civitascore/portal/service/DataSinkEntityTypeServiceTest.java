package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.input.DataSinkEntityTypeInputDTO;
import de.civitascore.portal.repository.DataSinkEntityTypeRepository;
import de.civitascore.portal.service.DataSinkDefinitions.EntityTypeDefinition;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DataSinkEntityTypeServiceTest {

  private static final String ELEMENT =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0";
  private static final String OTHER_ELEMENT =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.1.0";

  @Mock private DataSinkEntityTypeRepository dataSinkEntityTypeRepository;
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
    sink = new DataSink();
    sink.setId(UUID.randomUUID());
    sink.setDataSet(dataSet);
    sink.setDataSinkType(DataSinkType.NGSI_LD);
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

  private static DataSinkEntityTypeInputDTO entry(UUID id, String entityType, String element) {
    DataSinkEntityTypeInputDTO entry = new DataSinkEntityTypeInputDTO();
    entry.setId(id);
    entry.setEntityType(entityType);
    entry.setElement(element);
    return entry;
  }

  private void stubSaveGivesId() {
    when(dataSinkEntityTypeRepository.save(any()))
        .thenAnswer(inv -> {
          DataSinkEntityType saved = inv.getArgument(0);
          saved.setId(UUID.randomUUID());
          return saved;
        });
  }

  @Nested
  @DisplayName("a new entry")
  class NewEntry {

    @Test
    @DisplayName("Saves the row and names its id in the definition, after the existing types")
    void addsTheEntityType() {
      DataSinkEntityType weather = entityType("WeatherObserved");
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of(weather.getId(), ELEMENT));
      stubSaveGivesId();

      List<EntityTypeDefinition> definition =
          service.apply(
              sink,
              List.of(
                  entry(weather.getId(), "WeatherObserved", ELEMENT),
                  entry(null, "Station", OTHER_ELEMENT)));

      DataSinkEntityType station =
          sink.getEntityTypes().stream()
              .filter(type -> type.getEntityType().equals("Station"))
              .findFirst()
              .orElseThrow();
      assertThat(station.getDataSet()).isSameAs(dataSet);
      assertThat(definition)
          .containsExactly(
              new EntityTypeDefinition(weather.getId(), "WeatherObserved", ELEMENT),
              new EntityTypeDefinition(station.getId(), "Station", OTHER_ELEMENT));
      verify(dataStructureReferences).requireUsable(OTHER_ELEMENT, "DataSinkEntityType", "element");
    }

    @Test
    @DisplayName("Rejects two new entries with one entity type")
    void rejectsTwoNewEntriesWithOneType() {
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of());
      stubSaveGivesId();

      assertThatThrownBy(() ->
              service.apply(
                  sink,
                  List.of(
                      entry(null, "WeatherObserved", ELEMENT),
                      entry(null, "WeatherObserved", OTHER_ELEMENT))))
          .isInstanceOf(InvalidInputException.class)
          .hasMessage("Two entries of the list name the entity type 'WeatherObserved'");
    }

    @Test
    @DisplayName("Rejects an entity type the storage already has")
    void rejectsADuplicate() {
      DataSinkEntityType weather = entityType("WeatherObserved");
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of(weather.getId(), ELEMENT));

      assertThatThrownBy(() ->
              service.apply(
                  sink,
                  List.of(
                      entry(weather.getId(), "WeatherObserved", ELEMENT),
                      entry(null, "WeatherObserved", OTHER_ELEMENT))))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessage("This Data storage already has the entity type 'WeatherObserved'");
      verify(dataSinkEntityTypeRepository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1Weather", "Weather-Observed", "Property"})
    @DisplayName(
        "Rejects a name that is no valid entity type or a term of the NGSI-LD core context")
    void rejectsAnInvalidName(String name) {
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of());

      assertThatThrownBy(() -> service.apply(sink, List.of(entry(null, name, ELEMENT))))
          .isInstanceOf(InvalidInputException.class);
      verifyNoInteractions(dataStructureReferences);
    }

    @Test
    @DisplayName("Rejects a name longer than 63 characters")
    void rejectsALongName() {
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of());

      assertThatThrownBy(
              () -> service.apply(sink, List.of(entry(null, "A" + "b".repeat(63), ELEMENT))))
          .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("Rejects an element that is not usable before any write")
    void rejectsAnUnusableElement() {
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of());
      doThrow(new InvalidInputException("DataSinkEntityType", "element", "not available"))
          .when(dataStructureReferences)
          .requireUsable(ELEMENT, "DataSinkEntityType", "element");

      assertThatThrownBy(() -> service.apply(sink, List.of(entry(null, "Station", ELEMENT))))
          .isInstanceOf(InvalidInputException.class);
      verify(dataSinkEntityTypeRepository, never()).save(any());
    }
  }

  @Nested
  @DisplayName("an existing entity type")
  class ExistingEntityType {

    @Test
    @DisplayName("Keeps an unchanged entity type without any check")
    void keepsAnUnchangedType() {
      DataSinkEntityType weather = entityType("WeatherObserved");
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of(weather.getId(), ELEMENT));

      List<EntityTypeDefinition> definition =
          service.apply(sink, List.of(entry(weather.getId(), "WeatherObserved", ELEMENT)));

      assertThat(definition)
          .containsExactly(new EntityTypeDefinition(weather.getId(), "WeatherObserved", ELEMENT));
      verifyNoInteractions(dataStructureReferences);
    }

    @Test
    @DisplayName("Rejects a change of the name or of the element")
    void rejectsAChange() {
      DataSinkEntityType weather = entityType("WeatherObserved");
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of(weather.getId(), ELEMENT));

      assertThatThrownBy(
              () -> service.apply(sink, List.of(entry(weather.getId(), "Weather", ELEMENT))))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("is not supported");
      assertThatThrownBy(() ->
              service.apply(
                  sink, List.of(entry(weather.getId(), "WeatherObserved", OTHER_ELEMENT))))
          .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("Rejects a list that leaves an entity type out")
    void rejectsARemoval() {
      entityType("WeatherObserved");
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of());

      assertThatThrownBy(() -> service.apply(sink, List.of()))
          .isInstanceOf(InvalidInputException.class)
          .hasMessage(
              "Removing an entity type is not supported; the list must keep entity type"
                  + " 'WeatherObserved'");
    }

    @Test
    @DisplayName("Rejects two entries with one id")
    void rejectsTwoEntriesWithOneId() {
      DataSinkEntityType weather = entityType("WeatherObserved");
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of(weather.getId(), ELEMENT));

      assertThatThrownBy(() ->
              service.apply(
                  sink,
                  List.of(
                      entry(weather.getId(), "WeatherObserved", ELEMENT),
                      entry(weather.getId(), "WeatherObserved", ELEMENT))))
          .isInstanceOf(InvalidInputException.class)
          .hasMessage("Two entries of the list name entity type '%s'".formatted(weather.getId()));
    }

    @Test
    @DisplayName("Rejects an id that is not an entity type of the storage")
    void rejectsAnUnknownId() {
      when(dataSinkDefinitions.elementsById(sink)).thenReturn(Map.of());

      assertThatThrownBy(
              () -> service.apply(sink, List.of(entry(UUID.randomUUID(), "Station", ELEMENT))))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("is not an entity type of the Data storage");
    }
  }
}
