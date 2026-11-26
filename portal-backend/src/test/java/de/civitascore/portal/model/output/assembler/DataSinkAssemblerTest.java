package de.civitascore.portal.model.output.assembler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import de.civitascore.portal.mapper.DataSinkMapper;
import de.civitascore.portal.mapper.DataStructureVersionMapper;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.output.DataSinkOutputDTO;
import de.civitascore.portal.model.output.FrostConfigurationOutput;
import de.civitascore.portal.model.output.NgsiLdConfigurationOutput;
import de.civitascore.portal.model.output.PostgisConfigurationOutput;
import de.civitascore.portal.model.output.summary.DataStructureVersionSummaryDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.service.GoverningVersionLookup;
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
class DataSinkAssemblerTest {

  @Mock private DataSinkMapper dataSinkMapper;
  @Mock private ModelRegistryGateway modelRegistryGateway;
  @Mock private GoverningVersionLookup governingVersions;
  @Mock private DataStructureVersionMapper dataStructureVersionMapper;
  @Mock private LayerRepository layerRepository;

  @InjectMocks private DataSinkAssembler assembler;

  /**
   * Pins a registry-stored configuration on the sink and stubs the gateway read for it. A null or
   * empty configuration means nothing was ever stored (FROST): the pin stays null.
   */
  private void applyConfiguration(DataSink entity, Map<String, Object> configuration) {
    if (configuration == null || configuration.isEmpty()) {
      return;
    }
    String urn = "urn:core:platform:civitas:datasink:common:" + UUID.randomUUID() + ":1.0.0";
    entity.setConfigurationUrn(urn);
    lenient()
        .when(modelRegistryGateway.fetchPayload(urn))
        .thenReturn(Optional.of(new ModelRegistryGateway.RegistryDocument(configuration, null)));
  }

  private DataSink sinkWithPipeline(DataSinkType type, Map<String, Object> configuration) {
    DataSet dataSet = new DataSet();
    dataSet.setId(UUID.randomUUID());
    dataSet.setName("ds");

    Pipeline pipeline = new Pipeline();
    pipeline.setId(UUID.randomUUID());
    pipeline.setName("pl");
    pipeline.setDataSet(dataSet);

    DataSink entity = new DataSink();
    entity.setDataSet(dataSet);
    entity.getPipelines().add(pipeline);
    entity.setDataSinkType(type);
    applyConfiguration(entity, configuration);
    return entity;
  }

  private DataSink sinkWithoutPipeline(DataSinkType type, Map<String, Object> configuration) {
    DataSet dataSet = new DataSet();
    dataSet.setId(UUID.randomUUID());
    dataSet.setName("ds");

    DataSink entity = new DataSink();
    entity.setDataSet(dataSet);
    entity.setDataSinkType(type);
    applyConfiguration(entity, configuration);
    return entity;
  }

  @Nested
  @DisplayName("enrichDto() — FROST")
  class FrostEnrichment {

    @Test
    @DisplayName("Should set an empty FrostConfiguration")
    void shouldSetEmptyFrostConfiguration() {
      DataSink entity = sinkWithPipeline(DataSinkType.FROST, Map.of());

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.getConfiguration()).isInstanceOf(FrostConfigurationOutput.class);
    }

    @Test
    @DisplayName("Should set FrostConfiguration even when entity configuration is null")
    void shouldHandleNullConfigurationForFrost() {
      DataSink entity = sinkWithPipeline(DataSinkType.FROST, null);

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.getConfiguration()).isInstanceOf(FrostConfigurationOutput.class);
    }

    @Test
    @DisplayName("Should echo the referenced element URN back onto the output")
    void shouldEchoElement() {
      String elementUrn =
          "urn:core:platform:civitas:element:common:04bf31b8-bbf7-8d98-8912-f0bfa0e8585a:1.0.0";
      DataSink entity = sinkWithPipeline(DataSinkType.FROST, Map.of("element", elementUrn));

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.getConfiguration()).isInstanceOf(FrostConfigurationOutput.class);
      FrostConfigurationOutput config = (FrostConfigurationOutput) result.getConfiguration();
      assertThat(config.getElement()).isEqualTo(elementUrn);
    }
  }

  @Nested
  @DisplayName("enrichDto() — POSTGIS")
  class PostgisEnrichment {

    @Test
    @DisplayName("Should build PostgisConfigurationOutput with tableName and element URN")
    void shouldBuildPostgisConfigurationWithElement() {
      String elementUrn =
          "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0";
      DataSink entity =
          sinkWithPipeline(
              DataSinkType.POSTGIS, Map.of("tableName", "traffic_data", "element", elementUrn));

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.getConfiguration()).isInstanceOf(PostgisConfigurationOutput.class);
      PostgisConfigurationOutput config = (PostgisConfigurationOutput) result.getConfiguration();
      assertThat(config.getTableName()).isEqualTo("traffic_data");
      assertThat(config.getElement()).isEqualTo(elementUrn);
    }

    /** Stubs the URN-to-version lookup and its summary mapping for the given element URN. */
    private DataStructureVersionSummaryDTO stubResolvedVersion(String elementUrn) {
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());

      DataStructureVersion version = new DataStructureVersion();
      version.setId(UUID.randomUUID());
      version.setModelUrn(elementUrn);
      version.setDataStructure(dataStructure);

      DataStructureVersionSummaryDTO summary = new DataStructureVersionSummaryDTO();
      summary.setId(version.getId());
      summary.setDataStructureId(dataStructure.getId());

      lenient().when(governingVersions.governing(elementUrn)).thenReturn(Optional.of(version));
      lenient().when(dataStructureVersionMapper.toSummary(version)).thenReturn(summary);
      return summary;
    }

    @Test
    @DisplayName("Should resolve the element URN to the DataStructureVersion it pins")
    void shouldResolveElementUrnToDataStructureVersion() {
      String elementUrn =
          "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0";
      DataStructureVersionSummaryDTO expected = stubResolvedVersion(elementUrn);
      DataSink entity =
          sinkWithPipeline(
              DataSinkType.POSTGIS,
              Map.of("tableName", "sld_test_features", "element", elementUrn));

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      PostgisConfigurationOutput config = (PostgisConfigurationOutput) result.getConfiguration();
      assertThat(config.getElement()).isEqualTo(elementUrn);
      assertThat(config.getDataStructureVersion()).isSameAs(expected);
    }

    @Test
    @DisplayName("Should leave dataStructureVersion unset when the element URN resolves to nothing")
    void shouldLeaveVersionUnsetWhenElementResolvesToNothing() {
      String elementUrn =
          "urn:core:platform:civitas:element:common:02fbbf15-184b-85c7-ac0b-e24c7eb3f80f:1.0.0";
      lenient().when(governingVersions.governing(elementUrn)).thenReturn(Optional.empty());
      DataSink entity =
          sinkWithPipeline(
              DataSinkType.POSTGIS, Map.of("tableName", "traffic_data", "element", elementUrn));

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      PostgisConfigurationOutput config = (PostgisConfigurationOutput) result.getConfiguration();
      assertThat(config.getElement()).isEqualTo(elementUrn);
      assertThat(config.getDataStructureVersion()).isNull();
    }

    @Test
    @DisplayName("Should return empty PostgisConfigurationOutput when entity configuration is null")
    void shouldHandleNullConfigurationForPostgis() {
      DataSink entity = sinkWithPipeline(DataSinkType.POSTGIS, null);

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.getConfiguration()).isInstanceOf(PostgisConfigurationOutput.class);
      PostgisConfigurationOutput config = (PostgisConfigurationOutput) result.getConfiguration();
      assertThat(config.getTableName()).isNull();
      assertThat(config.getElement()).isNull();
    }
  }

  @Nested
  @DisplayName("enrichDto() — null type")
  class NullType {

    @Test
    @DisplayName("Should leave configuration null when dataSinkType is null")
    void shouldLeaveConfigurationNullWhenTypeIsNull() {
      DataSink entity = sinkWithPipeline(null, null);

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.getConfiguration()).isNull();
    }
  }

  @Nested
  @DisplayName("enrichDto() — inUseByPipeline")
  class InUseByPipelineFlag {

    @Test
    @DisplayName("Should set inUseByPipeline=true when the DataSink has a linked pipeline")
    void shouldSetInUseByPipelineTrueWhenPipelineLinked() {
      DataSink entity = sinkWithPipeline(DataSinkType.FROST, Map.of());

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.isInUseByPipeline()).isTrue();
    }

    @Test
    @DisplayName("Should set inUseByPipeline=false when the DataSink has no linked pipeline")
    void shouldSetInUseByPipelineFalseWhenNoPipeline() {
      DataSink entity = sinkWithoutPipeline(DataSinkType.FROST, Map.of());

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.isInUseByPipeline()).isFalse();
    }
  }

  @Nested
  @DisplayName("enrichDto() — inUseByLayer")
  class InUseByLayerFlag {

    @Test
    @DisplayName("Should set inUseByLayer=true when a Layer references this DataSink")
    void shouldSetInUseByLayerTrueWhenLayerReferences() {
      DataSink entity = sinkWithoutPipeline(DataSinkType.FROST, Map.of());
      entity.setId(UUID.randomUUID());
      when(layerRepository.existsByDataSinkId(entity.getId())).thenReturn(true);

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.isInUseByLayer()).isTrue();
    }

    @Test
    @DisplayName("Should set inUseByLayer=false when no Layer references this DataSink")
    void shouldSetInUseByLayerFalseWhenNoLayerReferences() {
      DataSink entity = sinkWithPipeline(DataSinkType.FROST, Map.of());
      entity.setId(UUID.randomUUID());
      when(layerRepository.existsByDataSinkId(entity.getId())).thenReturn(false);

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.isInUseByLayer()).isFalse();
    }
  }

  @Nested
  @DisplayName("enrichDto() — NGSI_LD")
  class NgsiLdEnrichment {

    private static final String ELEMENT_URN =
        "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0";

    @Test
    @DisplayName(
        "Should build the NGSI_LD configuration with element and entity type, and ignore an old"
            + " stored allowlist (R-49)")
    void shouldBuildNgsiLdConfiguration() {
      DataStructureVersion version = new DataStructureVersion();
      version.setId(UUID.randomUUID());
      DataStructureVersionSummaryDTO summary = new DataStructureVersionSummaryDTO();
      when(governingVersions.governing(ELEMENT_URN)).thenReturn(Optional.of(version));
      when(dataStructureVersionMapper.toSummary(version)).thenReturn(summary);
      DataSink entity =
          sinkWithPipeline(
              DataSinkType.NGSI_LD,
              Map.of(
                  "element",
                  ELEMENT_URN,
                  "entityType",
                  "WeatherObserved",
                  "notificationAllowlist",
                  List.of("https://*.stadt-x.de/"),
                  "connectionType",
                  "ngsi_ld"));

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      NgsiLdConfigurationOutput config = (NgsiLdConfigurationOutput) result.getConfiguration();
      assertThat(config.getElement()).isEqualTo(ELEMENT_URN);
      assertThat(config.getDataStructureVersion()).isSameAs(summary);
      assertThat(config.getEntityType()).isEqualTo("WeatherObserved");
      assertThat(config)
          .as("the allowlist is on the named API now")
          .hasAllNullFieldsOrPropertiesExcept("element", "dataStructureVersion", "entityType");
    }

    @Test
    @DisplayName("Should give an empty NGSI_LD configuration when none is stored")
    void shouldHandleMissingNgsiLdConfiguration() {
      DataSink entity = sinkWithoutPipeline(DataSinkType.NGSI_LD, null);

      DataSinkOutputDTO result = assembler.enrichDto(new DataSinkOutputDTO(), entity);

      assertThat(result.getConfiguration()).isInstanceOf(NgsiLdConfigurationOutput.class);
    }
  }
}
