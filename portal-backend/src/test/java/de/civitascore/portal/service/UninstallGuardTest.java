package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.DataSourceStatus;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.embedded.UseCaseArtifactType;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.entity.Style;
import de.civitascore.portal.model.entity.UseCaseArtifact;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.repository.DataSinkEntityTypeRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.repository.DataSourceRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.repository.PipelineRepository;
import de.civitascore.portal.service.MappingService.MappingSummary;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.SagaInFlightException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for {@link UninstallGuard}: which artifacts of a use case stop an uninstall, and which
 * references do not count.
 */
@ExtendWith(MockitoExtension.class)
class UninstallGuardTest {

  private static final UUID USE_CASE_ID = UUID.fromString("10101010-1010-4000-8000-000000000001");
  private static final UUID STRUCTURE_ID = UUID.fromString("20202020-2020-4000-8000-000000000002");
  private static final UUID VERSION_ID = UUID.fromString("30303030-3030-4000-8000-000000000003");
  private static final UUID SOURCE_ID = UUID.fromString("40404040-4040-4000-8000-000000000004");
  private static final UUID DATASET_ID = UUID.fromString("50505050-5050-4000-8000-000000000005");
  private static final UUID OTHER_DATASET_ID =
      UUID.fromString("60606060-6060-4000-8000-000000000006");
  private static final UUID OTHER_SOURCE_ID =
      UUID.fromString("70707070-7070-4000-8000-000000000007");

  /** The ids of the members of the Dataset that the install created. */
  private static final UUID PIPELINE_ID = UUID.fromString("a1a1a1a1-a1a1-4000-8000-0000000000a1");

  private static final UUID LAYER_ID = UUID.fromString("a2a2a2a2-a2a2-4000-8000-0000000000a2");
  private static final UUID MAPPING_ID = UUID.fromString("80808080-8080-4000-8000-000000000008");

  /** The ids of what a user added after the install. */
  private static final UUID OTHER_VERSION_ID =
      UUID.fromString("b1b1b1b1-b1b1-4000-8000-0000000000b1");

  private static final UUID OTHER_PIPELINE_ID =
      UUID.fromString("b2b2b2b2-b2b2-4000-8000-0000000000b2");
  private static final UUID OTHER_MAPPING_ID =
      UUID.fromString("90909090-9090-4000-8000-000000000009");
  private static final UUID SINK_ID = UUID.fromString("a4a4a4a4-a4a4-4000-8000-0000000000a4");
  private static final UUID TABLE_ID = UUID.fromString("a5a5a5a5-a5a5-4000-8000-0000000000a5");
  private static final UUID OTHER_TABLE_ID =
      UUID.fromString("b8b8b8b8-b8b8-4000-8000-0000000000b8");
  private static final UUID ENTITY_TYPE_ID =
      UUID.fromString("b9b9b9b9-b9b9-4000-8000-0000000000b9");
  private static final UUID OTHER_SINK_ID = UUID.fromString("b3b3b3b3-b3b3-4000-8000-0000000000b3");
  private static final UUID OTHER_API_ID = UUID.fromString("b4b4b4b4-b4b4-4000-8000-0000000000b4");
  private static final UUID OTHER_STYLE_ID =
      UUID.fromString("b5b5b5b5-b5b5-4000-8000-0000000000b5");
  private static final UUID OTHER_LAYER_ID =
      UUID.fromString("b6b6b6b6-b6b6-4000-8000-0000000000b6");

  private static final UUID DASHBOARD_ID = UUID.fromString("b7b7b7b7-b7b7-4000-8000-0000000000b7");

  private static final String STRUCTURE_URN =
      "urn:core:platform:civitas:datastructure:common:20202020-2020-4000-8000-000000000002";
  private static final String VERSIONED_STRUCTURE_URN = STRUCTURE_URN + ":1.0.0";
  private static final String ELEMENT_URN =
      "urn:core:platform:civitas:element:common:20202020-2020-4000-8000-000000000002";
  private static final String SOURCE_URN =
      "urn:core:platform:civitas:datasource:common:40404040-4040-4000-8000-000000000004";
  private static final String MANIFEST_URN =
      "urn:core:platform:civitas:dataset:common:50505050-5050-4000-8000-000000000005";
  private static final String MAPPING_URN =
      "urn:core:platform:civitas:mapping:common:80808080-8080-4000-8000-000000000008";
  private static final String OTHER_MAPPING_URN =
      "urn:core:platform:civitas:mapping:common:90909090-9090-4000-8000-000000000009";
  private static final String PIPELINE_URN =
      "urn:core:platform:civitas:pipeline:common:a1a1a1a1-a1a1-4000-8000-0000000000a1";

  /** A version token as the registry adds it to a reference. */
  private static final String VERSION = ":1.0.0";

  @Mock private DataSetService dataSetService;
  @Mock private DataSourceService dataSourceService;
  @Mock private DataStructureService dataStructureService;
  @Mock private MappingService mappingService;
  @Mock private PipelineRepository pipelineRepository;
  @Mock private DataSourceRepository dataSourceRepository;
  @Mock private DataSinkRepository dataSinkRepository;
  @Mock private DataSinkTableRepository dataSinkTableRepository;
  @Mock private DataSinkEntityTypeRepository dataSinkEntityTypeRepository;
  @Mock private LayerRepository layerRepository;
  @Mock private DashboardRepository dashboardRepository;
  @Mock private ModelRegistryGateway modelRegistryGateway;

  @InjectMocks private UninstallGuard guard;

  /** The registry removes the version token, and an artifact in these tests has no host model. */
  @BeforeEach
  void registryWithoutHosts() {
    lenient()
        .when(modelRegistryGateway.logicalUrn(anyString()))
        .thenAnswer(invocation -> invocation.<String>getArgument(0).replace(VERSION, ""));
    lenient().when(modelRegistryGateway.hostModelUrnsOf(anyString())).thenReturn(Set.of());
  }

  @Test
  void requireRemovable_whenEachArtifactIsADraftThatOnlyTheUseCaseUses_passes() {
    dataSetIs(dataSet(DataSetStatus.DRAFT));
    dataSourceIs(DataSourceStatus.DRAFT);
    pipelinesOfTheDataSourceAreIn(DATASET_ID);
    dataStructureIsPinnedBy(SOURCE_ID);
    when(modelRegistryGateway.referencesTo(VERSIONED_STRUCTURE_URN))
        .thenReturn(List.of(SOURCE_URN + VERSION, MAPPING_URN + VERSION));

    assertThatCode(() -> guard.requireRemovable(USE_CASE_ID, treeMap())).doesNotThrowAnyException();
  }

  @Test
  void requireRemovable_whenAnElementOfTheInstalledStructureReferencesIt_passes() {
    dataSetIs(dataSet(DataSetStatus.DRAFT));
    dataSourceIs(DataSourceStatus.DRAFT);
    pipelinesOfTheDataSourceAreIn(DATASET_ID);
    dataStructureIsPinnedBy(SOURCE_ID);
    when(modelRegistryGateway.referencesTo(VERSIONED_STRUCTURE_URN))
        .thenReturn(List.of(ELEMENT_URN + VERSION));
    when(modelRegistryGateway.hostModelUrnsOf(ELEMENT_URN + VERSION))
        .thenReturn(Set.of(STRUCTURE_URN, ELEMENT_URN));

    assertThatCode(() -> guard.requireRemovable(USE_CASE_ID, treeMap())).doesNotThrowAnyException();
  }

  @Test
  void requireRemovable_whenNoArtifactExistsAnyMore_passes() {
    when(dataSetService.findById(DATASET_ID)).thenReturn(Optional.empty());
    when(dataSourceService.findById(SOURCE_ID)).thenReturn(Optional.empty());
    when(dataStructureService.findById(STRUCTURE_ID)).thenReturn(Optional.empty());

    assertThatCode(() -> guard.requireRemovable(USE_CASE_ID, treeMap())).doesNotThrowAnyException();

    verifyNoInteractions(
        pipelineRepository, dataSourceRepository, dataSinkRepository, mappingService);
  }

  @Test
  void requireRemovable_whenDataSetIsReleased_throwsResourceInUse() {
    dataSetIs(dataSet(DataSetStatus.AVAILABLE));

    assertThatThrownBy(() -> guard.requireRemovable(USE_CASE_ID, treeMap()))
        .isInstanceOf(ResourceInUseException.class)
        .hasMessageContaining("is released")
        .hasMessageContaining("Unrelease the Dataset");
  }

  @Test
  void requireRemovable_whenDataSetHasInfrastructure_throwsResourceInUse() {
    DataSet dataSet = dataSet(DataSetStatus.DRAFT);
    dataSet.setProvisioned(true);
    dataSetIs(dataSet);

    assertThatThrownBy(() -> guard.requireRemovable(USE_CASE_ID, treeMap()))
        .isInstanceOf(ResourceInUseException.class)
        .hasMessageContaining("has infrastructure");
  }

  @Test
  void requireRemovable_whenOperationOnDataSetIsInProgress_throwsSagaInFlight() {
    DataSet dataSet = dataSet(DataSetStatus.READY);
    dataSet.setPendingSagaType(PendingSagaType.UNRELEASE);
    dataSetIs(dataSet);

    assertThatThrownBy(() -> guard.requireRemovable(USE_CASE_ID, treeMap()))
        .isInstanceOf(SagaInFlightException.class);
  }

  @Test
  void requireRemovable_whenTheDataSetContainsOnlyWhatTheUseCaseCreated_passes() {
    DataSet dataSet = dataSet(DataSetStatus.DRAFT);
    dataSet.getPipelines().add(pipeline(PIPELINE_ID));
    dataSetIs(dataSet);
    when(layerRepository.findByDataSetId(DATASET_ID)).thenReturn(List.of(layer(LAYER_ID)));
    when(dataSinkRepository.findByDataSetId(DATASET_ID)).thenReturn(List.of(dataSink(SINK_ID)));
    when(dataSinkTableRepository.findByDataSinkId(SINK_ID)).thenReturn(List.of(table(TABLE_ID)));
    when(mappingService.list(DATASET_ID)).thenReturn(List.of(mapping(MAPPING_ID, MAPPING_URN)));
    dataSourceIs(DataSourceStatus.DRAFT);
    pipelinesOfTheDataSourceAreIn(DATASET_ID);
    dataStructureIsPinnedBy(SOURCE_ID);

    assertThatCode(() -> guard.requireRemovable(USE_CASE_ID, treeMap())).doesNotThrowAnyException();
  }

  @Test
  void requireRemovable_whenTheDataSetContainsWhatTheUseCaseDidNotCreate_namesEachKind() {
    DataSet dataSet = dataSet(DataSetStatus.DRAFT);
    dataSet.getPipelines().add(pipeline(PIPELINE_ID));
    dataSet.getPipelines().add(pipeline(OTHER_PIPELINE_ID));
    dataSet.getNamedApis().add(namedApi(OTHER_API_ID));
    dataSet.getStyles().add(style(OTHER_STYLE_ID));
    dataSetIs(dataSet);
    when(layerRepository.findByDataSetId(DATASET_ID))
        .thenReturn(List.of(layer(LAYER_ID), layer(OTHER_LAYER_ID)));
    when(mappingService.list(DATASET_ID))
        .thenReturn(
            List.of(
                mapping(MAPPING_ID, MAPPING_URN), mapping(OTHER_MAPPING_ID, OTHER_MAPPING_URN)));
    when(dataSinkRepository.findByDataSetId(DATASET_ID))
        .thenReturn(List.of(dataSink(SINK_ID), dataSink(OTHER_SINK_ID)));
    when(dataSinkTableRepository.findByDataSinkId(SINK_ID))
        .thenReturn(List.of(table(TABLE_ID), table(OTHER_TABLE_ID)));
    when(dataSinkEntityTypeRepository.findByDataSinkId(SINK_ID)).thenReturn(List.of(entityType()));
    when(dashboardRepository.findByDataSetId(DATASET_ID)).thenReturn(List.of(dashboard()));

    Throwable refused = catchThrowable(() -> guard.requireRemovable(USE_CASE_ID, treeMap()));

    assertThat(refused)
        .isInstanceOf(ResourceInUseException.class)
        .hasMessageContaining("Dataset 'Street trees' contains artifacts")
        .hasMessageContaining(
            ": Pipeline, Mapping, Data sink, table, entity type, named API, style, layer,"
                + " dashboard.");
    assertThat(((ResourceInUseException) refused).getBlockedBy())
        .containsExactly(
            "Pipeline " + OTHER_PIPELINE_ID,
            "Mapping " + OTHER_MAPPING_ID,
            "Data sink " + OTHER_SINK_ID,
            "table " + OTHER_TABLE_ID,
            "entity type " + ENTITY_TYPE_ID,
            "named API " + OTHER_API_ID,
            "style " + OTHER_STYLE_ID,
            "layer " + OTHER_LAYER_ID,
            "dashboard " + DASHBOARD_ID);
    verifyNoInteractions(dataSourceService, dataStructureService);
  }

  @Test
  void
      requireRemovable_whenTheStructureHasAVersionThatTheUseCaseDidNotCreate_throwsResourceInUse() {
    dataSetIs(dataSet(DataSetStatus.DRAFT));
    dataSourceIs(DataSourceStatus.DRAFT);
    pipelinesOfTheDataSourceAreIn(DATASET_ID);
    dataStructureHas(
        version(VERSION_ID, VERSIONED_STRUCTURE_URN),
        version(OTHER_VERSION_ID, STRUCTURE_URN + ":1.1.0"));

    Throwable refused = catchThrowable(() -> guard.requireRemovable(USE_CASE_ID, treeMap()));

    assertThat(refused)
        .isInstanceOf(ResourceInUseException.class)
        .hasMessageContaining("Data structure 'Street tree' has a version")
        .hasMessageContaining("Delete the version.");
    assertThat(((ResourceInUseException) refused).getBlockedBy())
        .containsExactly(OTHER_VERSION_ID.toString());
    verifyNoInteractions(dataSourceRepository);
  }

  @Test
  void requireRemovable_whenDataSourceIsReleased_throwsResourceInUse() {
    dataSetIs(dataSet(DataSetStatus.DRAFT));
    dataSourceIs(DataSourceStatus.AVAILABLE);

    assertThatThrownBy(() -> guard.requireRemovable(USE_CASE_ID, treeMap()))
        .isInstanceOf(ResourceInUseException.class)
        .hasMessageContaining("Unrelease the Data source");
  }

  @Test
  void requireRemovable_whenPipelineOfAnotherDataSetUsesTheDataSource_throwsResourceInUse() {
    dataSetIs(dataSet(DataSetStatus.DRAFT));
    dataSourceIs(DataSourceStatus.DRAFT);
    pipelinesOfTheDataSourceAreIn(DATASET_ID, OTHER_DATASET_ID);

    assertThatThrownBy(() -> guard.requireRemovable(USE_CASE_ID, treeMap()))
        .isInstanceOf(ResourceInUseException.class)
        .hasMessageContaining("used by a Pipeline that the use case did not create");
  }

  @Test
  void requireRemovable_whenAnotherDataSourcePinsTheStructure_throwsResourceInUse() {
    dataSetIs(dataSet(DataSetStatus.DRAFT));
    dataSourceIs(DataSourceStatus.DRAFT);
    pipelinesOfTheDataSourceAreIn(DATASET_ID);
    dataStructureIsPinnedBy(SOURCE_ID, OTHER_SOURCE_ID);

    assertThatThrownBy(() -> guard.requireRemovable(USE_CASE_ID, treeMap()))
        .isInstanceOf(ResourceInUseException.class)
        .hasMessageContaining("used by a Data source that the use case did not create");
  }

  @Test
  void requireRemovable_whenAnotherArtifactReferencesTheStructure_throwsResourceInUse() {
    dataSetIs(dataSet(DataSetStatus.DRAFT));
    dataSourceIs(DataSourceStatus.DRAFT);
    pipelinesOfTheDataSourceAreIn(DATASET_ID);
    dataStructureIsPinnedBy(SOURCE_ID);
    when(modelRegistryGateway.referencesTo(VERSIONED_STRUCTURE_URN))
        .thenReturn(List.of(MAPPING_URN + VERSION, OTHER_MAPPING_URN + VERSION));

    assertThatThrownBy(() -> guard.requireRemovable(USE_CASE_ID, treeMap()))
        .isInstanceOf(ResourceInUseException.class)
        .hasMessageContaining("used by an artifact that the use case did not create");
  }

  @Test
  void requireRemovable_whenANewVersionHasTheUrnOfTheInstalledOne_throwsResourceInUse() {
    // The platform gives the number and the URN of a deleted version out again.
    dataStructureHas(version(OTHER_VERSION_ID, VERSIONED_STRUCTURE_URN));

    assertThatThrownBy(() -> guard.requireRemovable(USE_CASE_ID, treeMap()))
        .isInstanceOf(ResourceInUseException.class)
        .hasMessageContaining("has a version that the use case did not create")
        .extracting("blockedBy")
        .isEqualTo(List.of(OTHER_VERSION_ID.toString()));
  }

  private void dataSetIs(DataSet dataSet) {
    when(dataSetService.findById(DATASET_ID)).thenReturn(Optional.of(dataSet));
  }

  private void dataSourceIs(DataSourceStatus status) {
    DataSource dataSource = new DataSource();
    dataSource.setId(SOURCE_ID);
    dataSource.setName("Cadastre database");
    dataSource.setDataSourceStatus(status);
    when(dataSourceService.findById(SOURCE_ID)).thenReturn(Optional.of(dataSource));
  }

  private void pipelinesOfTheDataSourceAreIn(UUID... dataSetIds) {
    List<Pipeline> pipelines =
        List.of(dataSetIds).stream()
            .map(dataSetId -> {
              DataSet dataSet = new DataSet();
              dataSet.setId(dataSetId);
              Pipeline pipeline = pipeline(UUID.randomUUID());
              pipeline.setDataSet(dataSet);
              return pipeline;
            })
            .toList();
    when(pipelineRepository.findByDataSourcesId(SOURCE_ID)).thenReturn(pipelines);
  }

  /** The structure exists with the version of the install, and these DRAFT Data sources pin it. */
  private void dataStructureIsPinnedBy(UUID... dataSourceIds) {
    dataStructureHas(version(VERSION_ID, VERSIONED_STRUCTURE_URN));
    when(dataSourceRepository.findIdsByDataStructureVersionIdInAndStatus(any(), any()))
        .thenAnswer(invocation ->
            invocation.getArgument(1) == DataSourceStatus.DRAFT
                ? List.of(dataSourceIds)
                : List.of());
  }

  /** The structure exists with these versions. */
  private void dataStructureHas(DataStructureVersion... versions) {
    DataStructure dataStructure = new DataStructure();
    dataStructure.setId(STRUCTURE_ID);
    dataStructure.setName("Street tree");
    dataStructure.getDataStructureVersions().addAll(List.of(versions));
    when(dataStructureService.findById(STRUCTURE_ID)).thenReturn(Optional.of(dataStructure));
  }

  private static DataStructureVersion version(UUID id, String modelUrn) {
    DataStructureVersion version = new DataStructureVersion();
    version.setId(id);
    version.setModelUrn(modelUrn);
    return version;
  }

  private static DataSet dataSet(DataSetStatus status) {
    DataSet dataSet = new DataSet();
    dataSet.setId(DATASET_ID);
    dataSet.setName("Street trees");
    dataSet.setDataSetStatus(status);
    return dataSet;
  }

  private static Pipeline pipeline(UUID id) {
    Pipeline pipeline = new Pipeline();
    pipeline.setId(id);
    return pipeline;
  }

  private static Layer layer(UUID id) {
    Layer layer = new Layer();
    layer.setId(id);
    return layer;
  }

  private static DataSinkTable table(UUID id) {
    DataSinkTable table = new DataSinkTable();
    table.setId(id);
    return table;
  }

  private static DataSinkEntityType entityType() {
    DataSinkEntityType entityType = new DataSinkEntityType();
    entityType.setId(ENTITY_TYPE_ID);
    return entityType;
  }

  private static Dashboard dashboard() {
    Dashboard dashboard = new Dashboard();
    dashboard.setId(DASHBOARD_ID);
    return dashboard;
  }

  private static Style style(UUID id) {
    Style style = new Style();
    style.setId(id);
    return style;
  }

  private static NamedApi namedApi(UUID id) {
    NamedApi namedApi = new NamedApi();
    namedApi.setId(id);
    return namedApi;
  }

  private static DataSink dataSink(UUID id) {
    DataSink dataSink = new DataSink();
    dataSink.setId(id);
    return dataSink;
  }

  private static MappingSummary mapping(UUID id, String logicalUrn) {
    return new MappingSummary(id, logicalUrn, "Row to tree");
  }

  /**
   * The lines of a tree map use case, with the URNs that the install recorded. The Dataset has one
   * Pipeline and one layer of the install.
   */
  private static List<UseCaseArtifact> treeMap() {
    UseCaseArtifact structure =
        line(
            UseCaseArtifactType.DATA_STRUCTURE,
            STRUCTURE_ID,
            STRUCTURE_URN,
            VERSIONED_STRUCTURE_URN);
    structure.setVersionId(VERSION_ID);
    return List.of(
        structure,
        line(UseCaseArtifactType.DATA_SOURCE, SOURCE_ID, SOURCE_URN, null),
        line(UseCaseArtifactType.DATA_SET, DATASET_ID, MANIFEST_URN, null),
        line(UseCaseArtifactType.MAPPING, null, MAPPING_URN, MAPPING_URN + VERSION),
        line(UseCaseArtifactType.DATA_SINK, SINK_ID, null, null),
        line(UseCaseArtifactType.DATA_SINK_TABLE, TABLE_ID, null, null),
        line(UseCaseArtifactType.PIPELINE, PIPELINE_ID, PIPELINE_URN, null),
        line(UseCaseArtifactType.LAYER, LAYER_ID, null, null));
  }

  private static UseCaseArtifact line(
      UseCaseArtifactType type, UUID shellId, String urn, String versionedUrn) {
    UseCaseArtifact line = new UseCaseArtifact();
    line.setArtifactType(type);
    line.setShellId(shellId);
    line.setUrn(urn);
    line.setVersionedUrn(versionedUrn);
    return line;
  }
}
