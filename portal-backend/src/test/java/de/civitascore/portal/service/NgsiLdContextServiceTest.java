package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.configuration.CivitasProperties;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.output.NamedApiOutputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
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

  private static final String BASE_URL = "https://api.example.com";
  private static final String ELEMENT_URN =
      "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0";
  private static final String NAMESPACE = BASE_URL + "/v1/contexts/" + ELEMENT_URN + "#";

  @Mock private ModelRegistryGateway modelRegistryGateway;
  @Mock private DataStructureVersionRepository dataStructureVersionRepository;
  @Mock private DataSinkRepository dataSinkRepository;

  private NgsiLdContextService service;

  @BeforeEach
  void createService() {
    service =
        new NgsiLdContextService(
            modelRegistryGateway,
            dataStructureVersionRepository,
            dataSinkRepository,
            new CivitasProperties("test-key", new CivitasProperties.Api(BASE_URL)));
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
    @DisplayName("builds the terms of the model, @vocab and the core context")
    @SuppressWarnings("unchecked")
    void buildsContext() {
      stubAvailable(ELEMENT_URN, true);
      when(modelRegistryGateway.fetchInlinedModel(ELEMENT_URN)).thenReturn(Optional.of(model()));

      Map<String, Object> document = service.context(ELEMENT_URN).orElseThrow();

      List<Object> context = (List<Object>) document.get("@context");
      assertThat(context).hasSize(2);
      assertThat(context.get(1)).isEqualTo(NgsiLdContextService.CORE_CONTEXT);
      Map<String, Object> terms = (Map<String, Object>) context.get(0);
      assertThat(terms)
          .containsExactly(
              Map.entry("@vocab", NAMESPACE),
              Map.entry("WeatherObserved", NAMESPACE + "WeatherObserved"),
              Map.entry("temperature", NAMESPACE + "temperature"),
              Map.entry("refDevice", NAMESPACE + "refDevice"));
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
              ((List<Object>) service.context(ELEMENT_URN).orElseThrow().get("@context")).get(0);

      assertThat(terms).containsOnlyKeys("@vocab", "humidity");
    }

    @Test
    @DisplayName("serves no context for a version that is not AVAILABLE")
    void rejectsDraftVersion() {
      stubAvailable(ELEMENT_URN, false);

      assertThat(service.context(ELEMENT_URN)).isEmpty();
      verifyNoInteractions(modelRegistryGateway);
    }

    @Test
    @DisplayName("serves no context for an old draft pin of a version that is now AVAILABLE")
    void rejectsOldDraftPinOfAvailableVersion() {
      // The record was edited as a draft (pin 1.0.0), then published with the pin 1.0.1.
      String oldDraftPin = ELEMENT_URN;
      stubAvailable(oldDraftPin, false);

      assertThat(service.context(oldDraftPin)).isEmpty();
      verifyNoInteractions(modelRegistryGateway);
    }

    @Test
    @DisplayName("serves no context for a URN that is no pinned CORE URN")
    void rejectsInvalidUrn() {
      assertThat(service.context("urn:core:platform:civitas:element:common:x")).isEmpty();
      assertThat(service.context(ELEMENT_URN.substring(0, ELEMENT_URN.lastIndexOf(':')))).isEmpty();

      verifyNoInteractions(dataStructureVersionRepository, modelRegistryGateway);
    }
  }

  @Nested
  @DisplayName("contextLinks()")
  class ContextLinks {

    private DataSink sink(DataSinkType type, Map<String, Object> configuration) {
      DataSink sink = new DataSink();
      sink.setId(UUID.randomUUID());
      sink.setDataSinkType(type);
      if (configuration != null) {
        String urn = "urn:core:platform:civitas:datasink:common:" + sink.getId() + ":1.0.0";
        sink.setConfigurationUrn(urn);
        when(modelRegistryGateway.fetchPayload(urn))
            .thenReturn(
                Optional.of(new ModelRegistryGateway.RegistryDocument(configuration, null)));
      }
      return sink;
    }

    @Test
    @DisplayName("links the context of every configured NGSI_LD sink, titled by its entity type")
    void linksNgsiLdSinks() {
      DataSet dataSet = new DataSet();
      dataSet.setId(UUID.randomUUID());
      List<DataSink> sinks =
          List.of(
              sink(
                  DataSinkType.NGSI_LD,
                  Map.of("element", ELEMENT_URN, "entityType", "WeatherObserved")),
              sink(DataSinkType.POSTGIS, null),
              sink(DataSinkType.NGSI_LD, null));
      when(dataSinkRepository.findByDataSetId(dataSet.getId())).thenReturn(sinks);

      assertThat(service.contextLinks(dataSet))
          .containsExactly(
              new NamedApiOutputDTO.Link(
                  NgsiLdContextService.CONTEXT_LINK_REL,
                  BASE_URL + "/v1/contexts/" + ELEMENT_URN,
                  "WeatherObserved"));
    }
  }
}
