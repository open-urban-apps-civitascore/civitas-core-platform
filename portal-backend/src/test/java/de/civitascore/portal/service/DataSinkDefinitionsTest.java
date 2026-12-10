package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.PayloadKind;
import de.civitascore.portal.service.DataSinkDefinitions.EntityTypeDefinition;
import de.civitascore.portal.service.DataSinkDefinitions.TableDefinition;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DataSinkDefinitionsTest {

  private static final String LOGICAL_URN =
      "urn:core:platform:civitas:datasink:common:00000000-0000-4000-8000-000000000013";
  private static final String VERSIONED_URN = LOGICAL_URN + ":1.0.0";
  private static final String ELEMENT =
      "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0";

  @Mock private ModelRegistryGateway modelRegistryGateway;

  @InjectMocks private DataSinkDefinitions dataSinkDefinitions;

  private static DataSink sink(DataSinkType type) {
    DataSink sink = new DataSink();
    sink.setId(UUID.randomUUID());
    sink.setDataSinkType(type);
    return sink;
  }

  private DataSink storedSink(Map<String, Object> definition) {
    DataSink sink = sink(DataSinkType.POSTGIS);
    sink.setConfigurationLogicalUrn(LOGICAL_URN);
    sink.setConfigurationUrn(VERSIONED_URN);
    when(modelRegistryGateway.fetchPayload(VERSIONED_URN))
        .thenReturn(Optional.of(new ModelRegistryGateway.RegistryDocument(definition, null)));
    return sink;
  }

  @Nested
  @DisplayName("tablesOf()")
  class TablesOf {

    @Test
    @DisplayName("Reads the tables in their stored order")
    void readsTablesInOrder() {
      DataSink sink =
          storedSink(
              Map.of(
                  "connectionType",
                  "postgis",
                  "tables",
                  List.of(
                      Map.of("name", "roads", "element", ELEMENT),
                      Map.of("name", "bridges", "element", ELEMENT))));

      assertThat(dataSinkDefinitions.tablesOf(sink))
          .containsExactly(
              new TableDefinition(null, "roads", ELEMENT),
              new TableDefinition(null, "bridges", ELEMENT));
    }

    @Test
    @DisplayName("Skips entries without a text name and element")
    void skipsMalformedEntries() {
      Map<String, Object> noElement = new HashMap<>();
      noElement.put("name", "no_element");
      Map<String, Object> numericName = Map.of("name", 7, "element", ELEMENT);
      DataSink sink =
          storedSink(
              Map.of(
                  "tables",
                  List.of(
                      "roads",
                      noElement,
                      numericName,
                      Map.of("name", "bridges", "element", ELEMENT))));

      assertThat(dataSinkDefinitions.tablesOf(sink))
          .containsExactly(new TableDefinition(null, "bridges", ELEMENT));
    }

    @Test
    @DisplayName("Gives no tables when 'tables' is not a list or the definition is missing")
    void emptyForMissingTables() {
      assertThat(dataSinkDefinitions.tablesOf(storedSink(Map.of("tables", "roads")))).isEmpty();

      DataSink missing = sink(DataSinkType.POSTGIS);
      missing.setConfigurationUrn(VERSIONED_URN);
      when(modelRegistryGateway.fetchPayload(VERSIONED_URN)).thenReturn(Optional.empty());
      assertThat(dataSinkDefinitions.tablesOf(missing)).isEmpty();
    }

    @Test
    @DisplayName("Gives no tables and reads nothing for a storage without a definition")
    void emptyWithoutDefinition() {
      assertThat(dataSinkDefinitions.tablesOf(sink(DataSinkType.POSTGIS))).isEmpty();
      verifyNoInteractions(modelRegistryGateway);
    }
  }

  @Nested
  @DisplayName("elementOf()")
  class ElementOf {

    @Test
    @DisplayName("Finds the element of a table ignoring the case of its name")
    void matchesNameIgnoringCase() {
      DataSink sink =
          storedSink(Map.of("tables", List.of(Map.of("name", "Roads", "element", ELEMENT))));

      assertThat(dataSinkDefinitions.elementOf(sink, "ROADS")).contains(ELEMENT);
    }

    @Test
    @DisplayName("Gives nothing for a name the definition does not have")
    void emptyForUnknownName() {
      DataSink sink =
          storedSink(Map.of("tables", List.of(Map.of("name", "roads", "element", ELEMENT))));

      assertThat(dataSinkDefinitions.elementOf(sink, "bridges")).isEmpty();
    }

    @Test
    @DisplayName("elementsByName looks names up ignoring case")
    void elementsByNameIgnoresCase() {
      DataSink sink =
          storedSink(Map.of("tables", List.of(Map.of("name", "Roads", "element", ELEMENT))));

      Map<String, String> elements = dataSinkDefinitions.elementsByName(sink);

      assertThat(elements.get("roads")).isEqualTo(ELEMENT);
      assertThat(elements.get("ROADS")).isEqualTo(ELEMENT);
      assertThat(elements).hasSize(1);
    }
  }

  @Nested
  @DisplayName("entityTypesOf()")
  class EntityTypesOf {

    @Test
    @DisplayName("Reads the entity types in their stored order")
    void readsEntityTypesInOrder() {
      DataSink sink =
          storedSink(
              Map.of(
                  "connectionType",
                  "ngsi_ld",
                  "entityTypes",
                  List.of(
                      Map.of("entityType", "WeatherObserved", "element", ELEMENT),
                      Map.of("entityType", "Station", "element", ELEMENT))));

      assertThat(dataSinkDefinitions.entityTypesOf(sink))
          .containsExactly(
              new EntityTypeDefinition(null, "WeatherObserved", ELEMENT),
              new EntityTypeDefinition(null, "Station", ELEMENT));
    }

    @Test
    @DisplayName("Skips entries without a text entity type and element")
    void skipsMalformedEntries() {
      Map<String, Object> noElement = new HashMap<>();
      noElement.put("entityType", "NoElement");
      DataSink sink =
          storedSink(
              Map.of(
                  "entityTypes",
                  List.of(
                      "Station",
                      noElement,
                      Map.of("name", "ByName", "element", ELEMENT),
                      Map.of("entityType", "WeatherObserved", "element", ELEMENT))));

      assertThat(dataSinkDefinitions.entityTypesOf(sink))
          .containsExactly(new EntityTypeDefinition(null, "WeatherObserved", ELEMENT));
    }

    @Test
    @DisplayName("Gives no entity types for a definition with tables only")
    void emptyForTablesOnly() {
      DataSink sink =
          storedSink(Map.of("tables", List.of(Map.of("name", "roads", "element", ELEMENT))));

      assertThat(dataSinkDefinitions.entityTypesOf(sink)).isEmpty();
    }

    @Test
    @DisplayName("Gives no entity types and reads nothing for a storage without a definition")
    void emptyWithoutDefinition() {
      assertThat(dataSinkDefinitions.entityTypesOf(sink(DataSinkType.NGSI_LD))).isEmpty();
      verifyNoInteractions(modelRegistryGateway);
    }
  }

  @Nested
  @DisplayName("store()")
  class Store {

    private void stubStore() {
      when(modelRegistryGateway.storePayload(any(), any(), any(), any(), any(), any()))
          .thenReturn(new ModelRegistryGateway.ModelPin(LOGICAL_URN, VERSIONED_URN, "1.0.0"));
    }

    @Test
    @DisplayName("Writes connectionType and tables of a POSTGIS storage and mirrors the pin")
    void storesPostgisDefinition() {
      stubStore();
      DataSink sink = sink(DataSinkType.POSTGIS);

      dataSinkDefinitions.store(sink, List.of(new TableDefinition(null, "roads", ELEMENT)));

      verify(modelRegistryGateway)
          .storePayload(
              PayloadKind.DATA_SINK,
              Optional.empty(),
              sink.getId(),
              "postgis-storage",
              Map.of(
                  "connectionType",
                  "postgis",
                  "tables",
                  List.of(Map.of("name", "roads", "element", ELEMENT))),
              null);
      assertThat(sink.getConfigurationLogicalUrn()).isEqualTo(LOGICAL_URN);
      assertThat(sink.getConfigurationUrn()).isEqualTo(VERSIONED_URN);
    }

    @Test
    @DisplayName("Writes only the connectionType of a FROST or NGSI_LD storage")
    void storesConnectionTypeOnlyForOtherTypes() {
      stubStore();
      DataSink frost = sink(DataSinkType.FROST);
      DataSink ngsiLd = sink(DataSinkType.NGSI_LD);

      dataSinkDefinitions.store(frost, List.of(new TableDefinition(null, "roads", ELEMENT)));
      dataSinkDefinitions.store(ngsiLd, List.of());

      verify(modelRegistryGateway)
          .storePayload(
              PayloadKind.DATA_SINK,
              Optional.empty(),
              frost.getId(),
              "frost-storage",
              Map.of("connectionType", "frost"),
              null);
      verify(modelRegistryGateway)
          .storePayload(
              PayloadKind.DATA_SINK,
              Optional.empty(),
              ngsiLd.getId(),
              "ngsi_ld-storage",
              Map.of("connectionType", "ngsi_ld"),
              null);
    }

    @Test
    @DisplayName("Overwrites the stored definition under its logical URN when it changed")
    void overwritesChangedDefinition() {
      stubStore();
      DataSink sink = sink(DataSinkType.POSTGIS);
      sink.setConfigurationLogicalUrn(LOGICAL_URN);
      sink.setConfigurationUrn(VERSIONED_URN);
      when(modelRegistryGateway.isUnchanged(eq(VERSIONED_URN), anyMap(), isNull()))
          .thenReturn(false);

      dataSinkDefinitions.store(sink, List.of());

      verify(modelRegistryGateway)
          .storePayload(
              eq(PayloadKind.DATA_SINK),
              eq(Optional.of(LOGICAL_URN)),
              eq(sink.getId()),
              any(),
              eq(Map.of("connectionType", "postgis", "tables", List.of())),
              isNull());
    }

    @Test
    @DisplayName("Writes connectionType and entity types of an NGSI_LD storage and mirrors the pin")
    void storesEntityTypes() {
      stubStore();
      DataSink sink = sink(DataSinkType.NGSI_LD);

      dataSinkDefinitions.storeEntityTypes(
          sink,
          List.of(
              new EntityTypeDefinition(null, "WeatherObserved", ELEMENT),
              new EntityTypeDefinition(null, "Station", ELEMENT)));

      verify(modelRegistryGateway)
          .storePayload(
              PayloadKind.DATA_SINK,
              Optional.empty(),
              sink.getId(),
              "ngsi_ld-storage",
              Map.of(
                  "connectionType",
                  "ngsi_ld",
                  "entityTypes",
                  List.of(
                      Map.of("entityType", "WeatherObserved", "element", ELEMENT),
                      Map.of("entityType", "Station", "element", ELEMENT))),
              null);
      assertThat(sink.getConfigurationLogicalUrn()).isEqualTo(LOGICAL_URN);
      assertThat(sink.getConfigurationUrn()).isEqualTo(VERSIONED_URN);
    }

    @Test
    @DisplayName("Writes no entity types when they did not change")
    void skipsUnchangedEntityTypes() {
      DataSink sink = sink(DataSinkType.NGSI_LD);
      sink.setConfigurationLogicalUrn(LOGICAL_URN);
      sink.setConfigurationUrn(VERSIONED_URN);
      when(modelRegistryGateway.isUnchanged(
              VERSIONED_URN,
              Map.<String, Object>of(
                  "connectionType",
                  "ngsi_ld",
                  "entityTypes",
                  List.of(Map.of("entityType", "Station", "element", ELEMENT))),
              null))
          .thenReturn(true);

      dataSinkDefinitions.storeEntityTypes(
          sink, List.of(new EntityTypeDefinition(null, "Station", ELEMENT)));

      verify(modelRegistryGateway, never()).storePayload(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Writes nothing when the definition did not change")
    void skipsUnchangedDefinition() {
      DataSink sink = sink(DataSinkType.FROST);
      sink.setConfigurationLogicalUrn(LOGICAL_URN);
      sink.setConfigurationUrn(VERSIONED_URN);
      when(modelRegistryGateway.isUnchanged(
              VERSIONED_URN, Map.<String, Object>of("connectionType", "frost"), null))
          .thenReturn(true);

      dataSinkDefinitions.store(sink, List.of());

      verify(modelRegistryGateway, never()).storePayload(any(), any(), any(), any(), any(), any());
      assertThat(sink.getConfigurationUrn()).isEqualTo(VERSIONED_URN);
    }
  }
}
