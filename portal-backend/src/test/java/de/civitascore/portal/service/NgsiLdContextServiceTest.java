package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.output.NamedApiOutputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.service.DataSinkDefinitions.EntityTypeDefinition;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("NgsiLdContextService")
class NgsiLdContextServiceTest {

  private static final String LOGICAL_URN =
      "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7";
  private static final String ELEMENT_URN = LOGICAL_URN + ":1.0.0";
  private static final String NAMESPACE = LOGICAL_URN + "#";
  private static final String CONTEXT_ID = ELEMENT_URN + ":WeatherObserved";

  @Mock private ModelRegistryGateway modelRegistryGateway;
  @Mock private DataStructureVersionRepository dataStructureVersionRepository;
  @Mock private DataSinkRepository dataSinkRepository;
  @Mock private DataSinkDefinitions dataSinkDefinitions;

  private NgsiLdContextService service;

  @BeforeEach
  void createService() {
    service =
        new NgsiLdContextService(
            modelRegistryGateway,
            dataStructureVersionRepository,
            dataSinkRepository,
            dataSinkDefinitions);
  }

  private void stubAvailable(String urn, boolean available) {
    when(dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
            urn, DataStructureVersionStatus.AVAILABLE))
        .thenReturn(available);
  }

  private static Map<String, Object> model() {
    Map<String, Object> properties = new LinkedHashMap<>();
    properties.put("id", Map.of("type", "string"));
    properties.put("type", Map.of("type", "string"));
    properties.put("temperature", Map.of("type", "number"));
    properties.put("refDevice", Map.of("type", "string", "format", "uri"));
    properties.put("@graph", Map.of("type", "string"));
    properties.put("schema:name", Map.of("type", "string"));
    // W-4: a term of the core context gets no own term (the core context wins)
    properties.put("description", Map.of("type", "string"));
    Map<String, Object> model = new LinkedHashMap<>();
    model.put("title", "WeatherObserved");
    model.put("type", "object");
    model.put("properties", properties);
    return model;
  }

  @Nested
  @DisplayName("context()")
  class Context {

    @Test
    @DisplayName("builds the terms of the entity type and the model, and the core context last")
    @SuppressWarnings("unchecked")
    void buildsContext() {
      stubAvailable(ELEMENT_URN, true);
      when(modelRegistryGateway.fetchInlinedModel(ELEMENT_URN)).thenReturn(Optional.of(model()));

      Map<String, Object> document = service.context(CONTEXT_ID).orElseThrow();

      List<Object> context = (List<Object>) document.get("@context");
      assertThat(context).hasSize(2);
      assertThat(context.get(1)).isEqualTo(NgsiLdContextService.CORE_CONTEXT);
      Map<String, Object> terms = (Map<String, Object>) context.get(0);
      assertThat(terms)
          .containsExactly(
              Map.entry("WeatherObserved", NAMESPACE + "WeatherObserved"),
              Map.entry("temperature", NAMESPACE + "temperature"),
              Map.entry("refDevice", NAMESPACE + "refDevice"));
    }

    @Test
    @DisplayName("gives the entity type its own term, also when it differs from the title (V-2)")
    @SuppressWarnings("unchecked")
    void entityTypeTermDiffersFromTitle() {
      stubAvailable(ELEMENT_URN, true);
      when(modelRegistryGateway.fetchInlinedModel(ELEMENT_URN)).thenReturn(Optional.of(model()));

      Map<String, Object> terms =
          (Map<String, Object>)
              ((List<Object>)
                      service.context(ELEMENT_URN + ":Station").orElseThrow().get("@context"))
                  .get(0);

      // The core context comes last and sets its own @vocab: an own @vocab has no effect.
      assertThat(terms)
          .containsEntry("Station", NAMESPACE + "Station")
          .doesNotContainKeys("@vocab", "WeatherObserved");
    }

    @Test
    @DisplayName("gives a core context term no own term (W-4)")
    @SuppressWarnings("unchecked")
    void noOwnTermForCoreTerms() {
      stubAvailable(ELEMENT_URN, true);
      when(modelRegistryGateway.fetchInlinedModel(ELEMENT_URN)).thenReturn(Optional.of(model()));

      Map<String, Object> terms =
          (Map<String, Object>)
              ((List<Object>) service.context(CONTEXT_ID).orElseThrow().get("@context")).get(0);

      assertThat(terms).doesNotContainKey("description").containsKey("temperature");
    }

    @Test
    @DisplayName("gives the same IRIs to all versions of a data structure")
    @SuppressWarnings("unchecked")
    void sameIrisForAllVersions() {
      String nextVersion = LOGICAL_URN + ":1.1.0";
      stubAvailable(ELEMENT_URN, true);
      stubAvailable(nextVersion, true);
      when(modelRegistryGateway.fetchInlinedModel(ELEMENT_URN)).thenReturn(Optional.of(model()));
      when(modelRegistryGateway.fetchInlinedModel(nextVersion)).thenReturn(Optional.of(model()));

      Object first = ((List<Object>) service.context(CONTEXT_ID).orElseThrow().get("@context"));
      Object next =
          ((List<Object>)
              service.context(nextVersion + ":WeatherObserved").orElseThrow().get("@context"));

      assertThat(next).isEqualTo(first);
      assertThat(first.toString()).doesNotContain("http://", "https://api", ":1.0.0");
    }

    @Test
    @DisplayName("resolves the class a data-structure wrapper root points at")
    @SuppressWarnings("unchecked")
    void resolvesWrappedRoot() {
      stubAvailable(ELEMENT_URN, true);
      Map<String, Object> model =
          Map.of(
              "title",
              "Weather data",
              "properties",
              Map.of("observation", Map.of("$ref", "#/$defs/Observation")),
              "$defs",
              Map.of(
                  "Observation",
                  Map.of("type", "object", "properties", Map.of("humidity", Map.of()))));
      when(modelRegistryGateway.fetchInlinedModel(ELEMENT_URN)).thenReturn(Optional.of(model));

      Map<String, Object> terms =
          (Map<String, Object>)
              ((List<Object>) service.context(CONTEXT_ID).orElseThrow().get("@context")).get(0);

      assertThat(terms).containsOnlyKeys("WeatherObserved", "humidity");
    }

    @Test
    @DisplayName("serves no context for a version that is not AVAILABLE")
    void rejectsDraftVersion() {
      stubAvailable(ELEMENT_URN, false);

      assertThat(service.context(CONTEXT_ID)).isEmpty();
      verifyNoInteractions(modelRegistryGateway);
    }

    @Test
    @DisplayName("serves no context for an old draft pin of a version that is now AVAILABLE")
    void rejectsOldDraftPinOfAvailableVersion() {
      // The record was edited as a draft (pin 1.0.0), then published with the pin 1.0.1.
      String oldDraftPin = ELEMENT_URN;
      stubAvailable(oldDraftPin, false);

      assertThat(service.context(oldDraftPin + ":WeatherObserved")).isEmpty();
      verifyNoInteractions(modelRegistryGateway);
    }

    @Test
    @DisplayName("serves no context for an ID without a pinned CORE URN and an entity type")
    void rejectsInvalidId() {
      assertThat(service.context("urn:core:platform:civitas:element:common:x:Type")).isEmpty();
      assertThat(service.context(LOGICAL_URN + ":WeatherObserved")).isEmpty();
      assertThat(service.context(ELEMENT_URN)).isEmpty();
      assertThat(service.context(ELEMENT_URN + ":Weather-Observed")).isEmpty();

      verifyNoInteractions(dataStructureVersionRepository, modelRegistryGateway);
    }
  }

  @Nested
  @DisplayName("contextTypes() and contextLinks()")
  class ContextLinks {

    private static final String OTHER_ELEMENT_URN = LOGICAL_URN + ":1.1.0";

    private final DataSet dataSet = new DataSet();

    @BeforeEach
    void createDataSet() {
      dataSet.setId(UUID.randomUUID());
    }

    private DataSink sink(DataSinkType type) {
      DataSink sink = new DataSink();
      sink.setId(UUID.randomUUID());
      sink.setDataSet(dataSet);
      sink.setDataSinkType(type);
      sink.setConfigurationLogicalUrn("urn:core:platform:civitas:datasink:common:" + sink.getId());
      return sink;
    }

    private void definition(DataSink sink, EntityTypeDefinition... types) {
      when(dataSinkDefinitions.entityTypesOf(sink)).thenReturn(List.of(types));
    }

    @Test
    @DisplayName("gives the element and entity type of every entity type of the NGSI_LD storage")
    void typesOfNgsiLdStorage() {
      DataSink ngsiLd = sink(DataSinkType.NGSI_LD);
      DataSink frost = sink(DataSinkType.FROST);
      definition(ngsiLd, new EntityTypeDefinition(null, "WeatherObserved", ELEMENT_URN));
      when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
          .thenReturn(List.of(ngsiLd, frost));

      assertThat(service.contextTypes(dataSet))
          .containsExactly(new NgsiLdContextService.ContextType(ELEMENT_URN, "WeatherObserved"));
      verify(dataSinkDefinitions, never()).entityTypesOf(frost);
    }

    @Test
    @DisplayName("gives the entity types sorted by entity type")
    void typesSorted() {
      DataSink ngsiLd = sink(DataSinkType.NGSI_LD);
      definition(
          ngsiLd,
          new EntityTypeDefinition(null, "WeatherObserved", ELEMENT_URN),
          new EntityTypeDefinition(null, "ParkingSpot", OTHER_ELEMENT_URN));
      when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
          .thenReturn(List.of(ngsiLd));

      assertThat(service.contextTypes(dataSet))
          .containsExactly(
              new NgsiLdContextService.ContextType(OTHER_ELEMENT_URN, "ParkingSpot"),
              new NgsiLdContextService.ContextType(ELEMENT_URN, "WeatherObserved"));
    }

    @Test
    @DisplayName("gives no type when the NGSI_LD storage has no entity type")
    void noTypesWithoutEntityTypes() {
      DataSink ngsiLd = sink(DataSinkType.NGSI_LD);
      definition(ngsiLd);
      when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
          .thenReturn(List.of(ngsiLd));

      assertThat(service.contextTypes(dataSet)).isEmpty();
    }

    @Test
    @DisplayName("gives no type when the dataset has no NGSI_LD storage")
    void noTypesWithoutNgsiLdStorage() {
      when(dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE))
          .thenReturn(List.of(sink(DataSinkType.POSTGIS)));

      assertThat(service.contextTypes(dataSet)).isEmpty();
      verifyNoInteractions(dataSinkDefinitions);
    }

    @Test
    @DisplayName("links each context below the jsonldContexts path of the named API")
    void linksBelowNamedApi() {
      String namedApiUrl = "https://api.example.com/v1/datasets/" + UUID.randomUUID() + "/weather";

      assertThat(
              NgsiLdContextService.contextLinks(
                  namedApiUrl,
                  List.of(new NgsiLdContextService.ContextType(ELEMENT_URN, "WeatherObserved"))))
          .containsExactly(
              new NamedApiOutputDTO.Link(
                  NgsiLdContextService.CONTEXT_LINK_REL,
                  namedApiUrl + "/ngsi-ld/v1/jsonldContexts/" + CONTEXT_ID,
                  "WeatherObserved"));
    }

    @Test
    @DisplayName("gives no link when the named API has no URL yet")
    void noLinksWithoutNamedApiUrl() {
      List<NgsiLdContextService.ContextType> types =
          List.of(new NgsiLdContextService.ContextType(ELEMENT_URN, "WeatherObserved"));

      assertThat(NgsiLdContextService.contextLinks(null, types)).isEmpty();
      assertThat(NgsiLdContextService.contextLinks(" ", types)).isEmpty();
    }
  }
}
