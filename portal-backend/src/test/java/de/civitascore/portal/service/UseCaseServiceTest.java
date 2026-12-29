package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.connector.ConnectorConfiguration;
import de.civitascore.portal.model.connector.ConnectorJson;
import de.civitascore.portal.model.connector.HttpConnectorConfiguration;
import de.civitascore.portal.model.connector.SqlConnectorConfiguration;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.ConnectorType;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DatapoolScopeType;
import de.civitascore.portal.model.embedded.UseCaseArtifactType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.entity.Style;
import de.civitascore.portal.model.entity.UseCase;
import de.civitascore.portal.model.entity.UseCaseArtifact;
import de.civitascore.portal.model.input.DataSetInputDTO;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.model.input.DataSinkTableInputDTO;
import de.civitascore.portal.model.input.DataSourceInputDTO;
import de.civitascore.portal.model.input.DataStructureInputDTO;
import de.civitascore.portal.model.input.DataStructureVersionInputDTO;
import de.civitascore.portal.model.input.LayerInputDTO;
import de.civitascore.portal.model.input.MappingInputDTO;
import de.civitascore.portal.model.input.NamedApiInputDTO;
import de.civitascore.portal.model.input.PackageManifestInputDTO;
import de.civitascore.portal.model.input.PackageMemberInputDTO;
import de.civitascore.portal.model.input.PackageMemberKind;
import de.civitascore.portal.model.input.PipelineInputDTO;
import de.civitascore.portal.model.input.StyleInputDTO;
import de.civitascore.portal.model.input.UseCaseInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataPoolRepository;
import de.civitascore.portal.repository.UseCaseRepository;
import de.civitascore.portal.security.RequestFactPointers;
import de.civitascore.portal.security.RequestFactsVerifier;
import de.civitascore.portal.service.connector.ConnectorValidator;
import de.civitascore.portal.service.connector.DataSourceConnectorStore;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.ObjectMapper;

/**
 * Unit tests for {@link UseCaseService}. The services of the platform and the registry are mocks,
 * so these tests do not show the rules of the platform. {@code UseCaseControllerIntegrationTest}
 * shows them.
 */
@ExtendWith(MockitoExtension.class)
class UseCaseServiceTest {

  private static final String PACKAGE_ID = "tree-cadastre";
  private static final String TITLE = "title";

  /** A Data structure URN of another instance, as a package from that instance carries it. */
  private static final String FOREIGN_URN =
      "urn:core:platform:civitas:datastructure:common:0b9e5b0e-6a3f-4c1e-9d2a-7f3c2e1a5b4d";

  /** Identities as the package gives them. They are not CORE URNs of an instance. */
  private static final String SOURCE_URN =
      "urn:core:standard:test:datasource:environment:treedb:a1b2c3d4e5";

  private static final String DATASET_URN =
      "urn:core:standard:test:dataset:environment:trees:f6g7h8i9j0";
  private static final String API_URN = "urn:core:standard:test:api:environment:map:k1l2m3n4o5";

  private static final UUID DATAPOOL_ID = UUID.fromString("11111111-1111-4000-8000-000000000001");
  private static final UUID STRUCTURE_ID = UUID.fromString("44444444-4444-4000-8000-000000000004");
  private static final UUID VERSION_ID = UUID.fromString("55555555-5555-4000-8000-000000000005");
  private static final UUID SOURCE_ID = UUID.fromString("66666666-6666-4000-8000-000000000006");
  private static final UUID DATASET_ID = UUID.fromString("77777777-7777-4000-8000-000000000007");
  private static final UUID API_ID = UUID.fromString("88888888-8888-4000-8000-000000000008");
  private static final String LOGICAL_URN =
      "urn:core:platform:civitas:datastructure:common:44444444-4444-4000-8000-000000000004";
  private static final String VERSIONED_URN = LOGICAL_URN + ":1.0.0";
  private static final String SOURCE_LOGICAL_URN =
      "urn:core:platform:civitas:datasource:common:66666666-6666-4000-8000-000000000006";

  private static final String MAPPING_URN =
      "urn:core:standard:test:mapping:environment:rowtotree:p1q2r3s4t5";
  private static final String SINK_URN =
      "urn:core:standard:test:datasink:environment:treetable:u6v7w8x9y0";
  private static final String PIPELINE_URN =
      "urn:core:standard:test:pipeline:environment:treeimport:a9b8c7d6e5";
  private static final String GREEN_STYLE_URN =
      "urn:core:standard:test:style:environment:treesgreen:f4g3h2i1j0";
  private static final String ORANGE_STYLE_URN =
      "urn:core:standard:test:style:environment:treesorange:k9l8m7n6o5";
  private static final String LAYER_URN =
      "urn:core:standard:test:layer:environment:trees:p4q3r2s1t0";

  /** The identity of the member {@code Tree} in the Data structure of the package. */
  private static final String TREE_ELEMENT_URN =
      "urn:core:standard:test:element:environment:tree:b7c6d5e4f3";

  /** A second Data structure of the package. */
  private static final String AVENUE_URN =
      "urn:core:standard:test:datastructure:environment:avenue:c8d7e6f5g4";

  private static final UUID AVENUE_VERSION_ID =
      UUID.fromString("55555555-5555-4000-8000-000000000015");

  /** The ids that the platform gives to the two API calls of an HTTP Data source. */
  private static final UUID TREES_CALL_ID = UUID.fromString("66666666-6666-4000-8000-000000000016");

  private static final UUID AVENUES_CALL_ID =
      UUID.fromString("66666666-6666-4000-8000-000000000026");

  /** A second Dataset of the package, with a Data sink and an API of its own. */
  private static final String PARKS_URN =
      "urn:core:standard:test:dataset:environment:parks:z1y2x3w4v5";

  private static final UUID PARKS_ID = UUID.fromString("77777777-7777-4000-8000-000000000017");
  private static final String PARKS_SINK_URN =
      "urn:core:standard:test:datasink:environment:parktable:q1w2e3r4t5";
  private static final String PARKS_API_URN =
      "urn:core:standard:test:api:environment:parks:t5r4e3w2q1";
  private static final UUID PARKS_API_ID = UUID.fromString("88888888-8888-4000-8000-000000000018");

  /** The kinds whose members belong to a Dataset. */
  private static final Set<PackageMemberKind> PART_OF_DATASET =
      EnumSet.of(
          PackageMemberKind.API,
          PackageMemberKind.MAPPING,
          PackageMemberKind.DATASINK,
          PackageMemberKind.PIPELINE,
          PackageMemberKind.STYLE,
          PackageMemberKind.LAYER);

  private static final UUID SINK_ID = UUID.fromString("99999999-9999-4000-8000-00000000000a");
  private static final UUID PIPELINE_ID = UUID.fromString("99999999-9999-4000-8000-00000000000b");
  private static final UUID GREEN_ID = UUID.fromString("99999999-9999-4000-8000-00000000000c");
  private static final UUID ORANGE_ID = UUID.fromString("99999999-9999-4000-8000-00000000000d");
  private static final UUID LAYER_ID = UUID.fromString("99999999-9999-4000-8000-00000000000e");
  private static final UUID TABLE_ID = UUID.fromString("99999999-9999-4000-8000-00000000000f");
  private static final String MAPPING_LOGICAL_URN =
      "urn:core:platform:civitas:mapping:common:99999999-9999-4000-8000-00000000000f";
  private static final String MAPPING_VERSIONED_URN = MAPPING_LOGICAL_URN + ":1.0.0";
  private static final String SINK_LOGICAL_URN =
      "urn:core:platform:civitas:datasink:common:99999999-9999-4000-8000-00000000000a";
  private static final String SINK_VERSIONED_URN = SINK_LOGICAL_URN + ":1.0.0";

  @Mock private UseCaseRepository useCaseRepository;
  @Mock private DataPoolRepository dataPoolRepository;
  @Mock private DataStructureService dataStructureService;
  @Mock private DataStructureVersionService dataStructureVersionService;
  @Mock private DataSourceService dataSourceService;
  @Mock private DataSourceConnectorStore dataSourceConnectorStore;
  @Mock private DataSetService dataSetService;
  @Mock private MappingService mappingService;
  @Mock private DataSinkService dataSinkService;
  @Mock private PipelineService pipelineService;
  @Mock private StyleService styleService;
  @Mock private LayerService layerService;
  @Mock private ModelRegistryGateway modelRegistryGateway;
  @Mock private RequestFactsVerifier requestFactsVerifier;
  private final ConnectorValidator connectorValidator = new ConnectorValidator(List.of());
  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
  private final ObjectMapper objectMapper = new ObjectMapper();

  private UseCaseService useCaseService;

  @Captor private ArgumentCaptor<DataStructureInputDTO> structureCaptor;
  @Captor private ArgumentCaptor<DataStructureVersionInputDTO> versionCaptor;
  @Captor private ArgumentCaptor<DataSourceInputDTO> sourceCaptor;
  @Captor private ArgumentCaptor<DataSetInputDTO> dataSetCaptor;
  @Captor private ArgumentCaptor<MappingInputDTO> mappingCaptor;
  @Captor private ArgumentCaptor<DataSinkInputDTO> sinkCaptor;
  @Captor private ArgumentCaptor<PipelineInputDTO> pipelineCaptor;
  @Captor private ArgumentCaptor<LayerInputDTO> layerCaptor;

  /** The identities in these tests have no version, so the registry gives them back unchanged. */
  @BeforeEach
  void setUp() {
    PackagePreparer packagePreparer =
        new PackagePreparer(
            dataPoolRepository, modelRegistryGateway, connectorValidator, validator, objectMapper);
    useCaseService =
        new UseCaseService(
            useCaseRepository,
            dataStructureService,
            dataStructureVersionService,
            dataSourceService,
            dataSourceConnectorStore,
            dataSetService,
            mappingService,
            dataSinkService,
            pipelineService,
            styleService,
            layerService,
            modelRegistryGateway,
            packagePreparer,
            requestFactsVerifier,
            objectMapper);
    lenient()
        .when(modelRegistryGateway.logicalUrn(anyString()))
        .thenAnswer(invocation -> invocation.getArgument(0));
    lenient()
        .when(requestFactsVerifier.withVouchedIds(any(), any()))
        .thenAnswer(invocation -> invocation.<Supplier<?>>getArgument(1).get());
  }

  @Test
  void install_whenPackageHasADataSource_vouchesForTheCopiesAndTheCheckedDatapool() {
    stubCreate();
    stubDatapool();
    stubDataSource();

    useCaseService.install(request(DATAPOOL_ID, tree(), sqlSource(FOREIGN_URN)));

    InOrder order = inOrder(requestFactsVerifier, dataStructureService);
    order.verify(requestFactsVerifier).requireUuid(RequestFactPointers.DATAPOOL_ID, DATAPOOL_ID);
    order.verify(dataStructureService).create(any());
    verify(requestFactsVerifier).withVouchedIds(eq(Set.of(VERSION_ID, DATAPOOL_ID)), any());
  }

  @Test
  void install_whenPackageIsInstalled_throwsUniqueConstraintViolation() {
    when(useCaseRepository.existsActive(PACKAGE_ID, null)).thenReturn(true);

    assertThatThrownBy(() -> useCaseService.install(request(tree())))
        .isInstanceOf(UniqueConstraintViolationException.class)
        .hasMessageContaining("is already installed");

    verifyNoChange();
  }

  @Test
  void install_whenPackageIsInstalledInTheDatapool_throwsUniqueConstraintViolationWithThePool() {
    when(useCaseRepository.existsActive(PACKAGE_ID, DATAPOOL_ID)).thenReturn(true);

    assertThatThrownBy(
            () -> useCaseService.install(request(DATAPOOL_ID, tree(), sqlSource(FOREIGN_URN))))
        .isInstanceOf(UniqueConstraintViolationException.class)
        .hasMessageContaining(DATAPOOL_ID.toString());

    verifyNoChange();
  }

  @Test
  void install_whenPackageHasOnlyDataStructures_recordsNoDatapool() {
    stubCreate();

    // The request names a Data pool, but no member of the package goes into it.
    UseCase useCase = useCaseService.install(request(DATAPOOL_ID, tree()));

    assertThat(useCase.getDatapoolId()).isNull();
    verify(useCaseRepository).existsActive(PACKAGE_ID, null);
  }

  @Test
  void install_whenUniqueIndexRefusesTheRecord_createsNothing() {
    // The check passes, because the other install has not committed yet. The index refuses the row.
    when(useCaseRepository.saveAndFlush(any()))
        .thenThrow(new DataIntegrityViolationException("uq_use_cases_active_package_datapool"));

    assertThatThrownBy(() -> useCaseService.install(request(tree())))
        .isInstanceOf(DataIntegrityViolationException.class);

    verifyNoArtifactCreated();
  }

  @Test
  void install_whenSecondMemberHasNoDescription_changesNothing() {
    PackageMemberInputDTO park = member("park", "Park", null, Map.of(TITLE, "Park"));

    assertThatThrownBy(() -> useCaseService.install(request(tree(), park)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("needs a description");

    verifyNoChange();
  }

  @Test
  void install_whenTitleIsLongerThanTheNameLimit_changesNothing() {
    String title = "T".repeat(UseCaseArtifact.NAME_LENGTH + 1);
    PackageMemberInputDTO member = member(FOREIGN_URN, null, "Trees", Map.of(TITLE, title));

    assertThatThrownBy(() -> useCaseService.install(request(member)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("must not exceed");

    verifyNoChange();
  }

  @Test
  void install_whenModelHasRootId_storesTheModelWithoutIt() {
    stubCreate();
    Map<String, Object> model = model();

    useCaseService.install(request(member(FOREIGN_URN, "Tree", "Trees", model)));

    verify(dataStructureVersionService).update(eq(VERSION_ID), versionCaptor.capture());
    Map<String, Object> expected = new LinkedHashMap<>(model);
    expected.remove("$id");
    assertThat(versionCaptor.getValue().getModel()).isEqualTo(expected).doesNotContainKey("$id");
    assertThat(model).containsEntry("$id", FOREIGN_URN);
  }

  @Test
  void install_whenLibraryHasADescription_storesItOnTheDataStructureAndNotInTheModel() {
    stubCreate();
    Map<String, Object> library = new LinkedHashMap<>(model());
    library.put("description", "The trees of the city");

    useCaseService.install(request(member(FOREIGN_URN, "Tree", null, library)));

    verify(dataStructureService).create(structureCaptor.capture());
    assertThat(structureCaptor.getValue().getDescription()).isEqualTo("The trees of the city");
    verify(dataStructureVersionService).update(eq(VERSION_ID), versionCaptor.capture());
    assertThat(versionCaptor.getValue().getDescription()).isEqualTo("The trees of the city");
    assertThat(versionCaptor.getValue().getModel()).containsOnlyKeys("$schema", TITLE, "$defs");
  }

  @Test
  void install_whenLibraryHasAnUnknownKey_leavesItForTheRegistryToRefuse() {
    stubCreate();
    Map<String, Object> library = new LinkedHashMap<>(model());
    library.put("$comment", "Checked by the parks department");

    useCaseService.install(request(member(FOREIGN_URN, "Tree", "Trees", library)));

    // The registry is a mock here. If the install removed the key, its content would get lost
    // without a message.
    verify(dataStructureVersionService).update(eq(VERSION_ID), versionCaptor.capture());
    assertThat(versionCaptor.getValue().getModel()).containsKey("$comment");
  }

  @Test
  @SuppressWarnings("unchecked")
  void install_whenModelHasAShape_storesItAsADefsLibrary() {
    stubCreate();
    Map<String, Object> model = new LinkedHashMap<>();
    model.put("$schema", "https://json-schema.org/draft/2020-12/schema");
    model.put("$id", FOREIGN_URN);
    model.put(TITLE, "Tree cadastre");
    model.put("type", "object");
    model.put("properties", Map.of("tree", Map.of("$ref", "#/$defs/Tree")));
    model.put("$defs", Map.of("Tree", Map.of("type", "object")));

    useCaseService.install(request(member(FOREIGN_URN, "Tree", "Trees", model)));

    verify(dataStructureVersionService).update(eq(VERSION_ID), versionCaptor.capture());
    Map<String, Object> library = versionCaptor.getValue().getModel();
    assertThat(library)
        .containsOnlyKeys("$schema", TITLE, "$defs", "$ref")
        .containsEntry("$ref", "#/$defs/Tree_1");
    assertThat((Map<String, Object>) library.get("$defs"))
        .containsEntry("Tree", Map.of("type", "object"))
        .containsEntry(
            "Tree_1",
            Map.of("type", "object", "properties", Map.of("tree", Map.of("$ref", "#/$defs/Tree"))));
  }

  @Test
  void install_whenMemberIsInstalled_recordsTheCopyAndItsOrigin() {
    stubCreate();

    UseCase useCase = useCaseService.install(request(tree()));

    assertThat(useCase.getPackageId()).isEqualTo(PACKAGE_ID);
    assertThat(useCase.getPackageVersion()).isEqualTo("1.0.0");
    assertThat(useCase.getArtifacts())
        .singleElement()
        .satisfies(line -> {
          assertThat(line.getArtifactType()).isEqualTo(UseCaseArtifactType.DATA_STRUCTURE);
          assertThat(line.getName()).isEqualTo("Tree");
          assertThat(line.getShellId()).isEqualTo(STRUCTURE_ID);
          assertThat(line.getUrn()).isEqualTo(LOGICAL_URN);
          assertThat(line.getVersionedUrn()).isEqualTo(VERSIONED_URN);
          assertThat(line.getOrigin()).isEqualTo(FOREIGN_URN);
        });
  }

  @Test
  void install_whenNameIsBlank_usesTheDocumentTitle() {
    stubCreate();

    useCaseService.install(request(member(FOREIGN_URN, " ", "Trees", model())));

    verify(dataStructureService).create(structureCaptor.capture());
    assertThat(structureCaptor.getValue().getName()).isEqualTo("Tree cadastre");
  }

  @Test
  void install_whenMembersComeInAnotherOrder_installsThemInTheOrderOfTheKinds() {
    stubCreate();
    stubDatapool();
    stubDataSource();
    stubDataSet();

    UseCase useCase =
        useCaseService.install(request(DATAPOOL_ID, dataSet(), sqlSource(FOREIGN_URN), tree()));

    InOrder order = inOrder(dataStructureService, dataSourceService, dataSetService);
    order.verify(dataStructureService).create(any());
    order.verify(dataSourceService).create(any());
    order.verify(dataSetService).create(any());
    assertThat(useCase.getArtifacts())
        .extracting(UseCaseArtifact::getArtifactType)
        .containsExactly(
            UseCaseArtifactType.DATA_STRUCTURE,
            UseCaseArtifactType.DATA_SOURCE,
            UseCaseArtifactType.DATA_SET);
  }

  @Test
  void install_whenTwoMembersHaveTheSameIdentity_changesNothing() {
    PackageMemberInputDTO again = member(FOREIGN_URN, "Tree again", "Trees again", model());

    assertThatThrownBy(() -> useCaseService.install(request(tree(), again)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("Two members of the package have the identity");

    verifyNoChange();
  }

  @Test
  void install_whenPackageHasADataSourceAndNoDatapool_changesNothing() {
    assertThatThrownBy(() -> useCaseService.install(request(tree(), sqlSource(FOREIGN_URN))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("datapoolId");

    verifyNoChange();
  }

  @Test
  void install_whenDatapoolDoesNotExist_changesNothing() {
    when(dataPoolRepository.existsById(DATAPOOL_ID)).thenReturn(false);

    assertThatThrownBy(
            () -> useCaseService.install(request(DATAPOOL_ID, tree(), sqlSource(FOREIGN_URN))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(DATAPOOL_ID.toString());

    verifyNoChange();
  }

  @Test
  void install_whenDataSourceReferencesNoMemberOfThePackage_changesNothing() {
    stubDatapool();
    String unknown = "urn:core:standard:test:datastructure:environment:other:z9y8x7w6v5";

    assertThatThrownBy(
            () -> useCaseService.install(request(DATAPOOL_ID, tree(), sqlSource(unknown))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("the package has no member with this identity");

    verifyNoChange();
  }

  @Test
  void install_whenDataSourceReferencesAMemberOfAnotherKind_changesNothing() {
    stubDatapool();

    assertThatThrownBy(
            () -> useCaseService.install(request(DATAPOOL_ID, tree(), sqlSource(SOURCE_URN))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("is not of the kind datastructure");

    verifyNoChange();
  }

  @Test
  void install_whenConnectorHasAnUnknownKey_changesNothingAndNamesTheKey() {
    stubDatapool();
    PackageMemberInputDTO feed = mqttSource(1, Map.of("client_id", "air-quality"));

    assertThatThrownBy(() -> useCaseService.install(request(DATAPOOL_ID, tree(), feed)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(SOURCE_URN)
        .hasMessageContaining("Unknown key: connector.client_id");

    verifyNoChange();
  }

  @Test
  void install_whenConnectorBreaksARuleOfADraft_changesNothingAndNamesTheKey() {
    stubDatapool();
    PackageMemberInputDTO feed = mqttSource(5, Map.of());

    assertThatThrownBy(() -> useCaseService.install(request(DATAPOOL_ID, tree(), feed)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("connector.qos");

    verifyNoChange();
  }

  @Test
  void install_whenPackageHasADataSource_linksItToTheVersionOfTheStructureCopy() {
    stubCreate();
    stubDatapool();
    stubDataSource();

    UseCase useCase = useCaseService.install(request(DATAPOOL_ID, tree(), sqlSource(FOREIGN_URN)));

    verify(dataSourceService).create(sourceCaptor.capture());
    DataSourceInputDTO input = sourceCaptor.getValue();
    assertThat(input.getName()).isEqualTo("Tree database");
    assertThat(input.getDescription()).isEqualTo("Reads the trees from the database of the city");
    assertThat(input.getDataStructureVersionId()).isEqualTo(VERSION_ID);
    assertThat(input.getDatapoolScope().getType()).isEqualTo(DatapoolScopeType.SPECIFIC);
    assertThat(input.getDatapoolScope().getDatapoolIds()).containsExactly(DATAPOOL_ID);
    assertThat(input.getConnector())
        .isInstanceOfSatisfying(
            SqlConnectorConfiguration.class,
            connector -> {
              assertThat(connector.dsn()).isEqualTo("postgres://trees-db:5432/city");
              assertThat(connector.table()).isEqualTo("trees");
            });
    assertThat(useCase.getDatapoolId()).isEqualTo(DATAPOOL_ID);
    assertThat(useCase.getArtifacts())
        .filteredOn(line -> line.getArtifactType() == UseCaseArtifactType.DATA_SOURCE)
        .singleElement()
        .satisfies(line -> {
          assertThat(line.getShellId()).isEqualTo(SOURCE_ID);
          assertThat(line.getUrn()).isEqualTo(SOURCE_LOGICAL_URN);
          assertThat(line.getOrigin()).isEqualTo(SOURCE_URN);
        });
  }

  @Test
  void install_whenPackageHasTwoDataSets_createsBothAndBindsEachMemberToItsOwn() {
    stubDatapool();
    stubTwoDataSets();
    stubDataSink();
    stubSave();

    UseCase useCase =
        useCaseService.install(
            request(DATAPOOL_ID, in(PARKS_URN, parkSink()), frostSink(), parks(), dataSet()));

    verify(dataSetService, times(2)).create(dataSetCaptor.capture());
    assertThat(dataSetCaptor.getAllValues())
        .extracting(DataSetInputDTO::getName, DataSetInputDTO::getDatapoolId)
        .containsExactly(tuple("Parks", DATAPOOL_ID), tuple("Trees", DATAPOOL_ID));
    verify(dataSinkService, times(2)).create(sinkCaptor.capture());
    assertThat(sinkCaptor.getAllValues())
        .extracting(DataSinkInputDTO::getDataSetId)
        .containsExactly(PARKS_ID, DATASET_ID);
    assertThat(useCase.getArtifacts())
        .extracting(UseCaseArtifact::getArtifactType, UseCaseArtifact::getShellId)
        .containsExactly(
            tuple(UseCaseArtifactType.DATA_SET, PARKS_ID),
            tuple(UseCaseArtifactType.DATA_SET, DATASET_ID),
            tuple(UseCaseArtifactType.DATA_SINK, SINK_ID),
            tuple(UseCaseArtifactType.DATA_SINK_TABLE, TABLE_ID),
            tuple(UseCaseArtifactType.DATA_SINK, SINK_ID),
            tuple(UseCaseArtifactType.DATA_SINK_TABLE, TABLE_ID));
  }

  @Test
  void install_whenTwoDataSetsHaveApis_updatesEachDataSetOnceWithItsOwnApis() {
    stubDatapool();
    stubTwoDataSets();
    stubSave();
    when(dataSetService.update(eq(DATASET_ID), any()))
        .thenReturn(dataSetWithApi(DATASET_ID, "map", API_ID));
    when(dataSetService.update(eq(PARKS_ID), any()))
        .thenReturn(dataSetWithApi(PARKS_ID, "parks", PARKS_API_ID));

    UseCase useCase =
        useCaseService.install(
            request(DATAPOOL_ID, api("map"), in(PARKS_URN, parkApi()), dataSet(), parks()));

    verify(dataSetService).update(eq(DATASET_ID), dataSetCaptor.capture());
    assertThat(dataSetCaptor.getValue().getNamedApis())
        .extracting(NamedApiInputDTO::getSlug)
        .containsExactly("map");
    verify(dataSetService).update(eq(PARKS_ID), dataSetCaptor.capture());
    assertThat(dataSetCaptor.getValue().getNamedApis())
        .extracting(NamedApiInputDTO::getSlug)
        .containsExactly("parks");
    assertThat(useCase.getArtifacts())
        .filteredOn(line -> line.getArtifactType() == UseCaseArtifactType.NAMED_API)
        .extracting(UseCaseArtifact::getShellId, UseCaseArtifact::getOrigin)
        .containsExactly(tuple(API_ID, API_URN), tuple(PARKS_API_ID, PARKS_API_URN));
  }

  @Test
  void install_whenMemberOfADataSetNamesNoDataSet_changesNothing() {
    assertThatThrownBy(
            () -> useCaseService.install(request(tree(), dataSet(), in(null, mapping()))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(MAPPING_URN)
        .hasMessageContaining("must name the Dataset in 'dataSetRef'");

    verifyNoChange();
  }

  @Test
  void install_whenDataStructureNamesADataSet_changesNothing() {
    assertThatThrownBy(() -> useCaseService.install(request(in(DATASET_URN, tree()), dataSet())))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("belongs to no Dataset, so it must not name one");

    verifyNoChange();
  }

  @Test
  void install_whenDataSetRefNamesAMemberOfAnotherKind_changesNothing() {
    assertThatThrownBy(
            () -> useCaseService.install(request(tree(), dataSet(), in(FOREIGN_URN, mapping()))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("'dataSetRef'")
        .hasMessageContaining("is not of the kind dataset");

    verifyNoChange();
  }

  @Test
  void install_whenPipelineUsesADataSinkOfAnotherDataSet_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(
                    DATAPOOL_ID,
                    tree(),
                    sqlSource(FOREIGN_URN),
                    dataSet(),
                    parks(),
                    mapping(),
                    in(PARKS_URN, postgisSink()),
                    pipeline(SINK_URN))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("nodes[3].sinkRef")
        .hasMessageContaining("belongs to another Dataset");

    verifyNoChange();
  }

  @Test
  void install_whenLayerUsesAStyleOfAnotherDataSet_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(
                    DATAPOOL_ID,
                    dataSet(),
                    parks(),
                    frostSink(),
                    in(PARKS_URN, style(GREEN_STYLE_URN, "trees-green")),
                    layer("trees", GREEN_STYLE_URN, null))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("defaultStyleRef")
        .hasMessageContaining("belongs to another Dataset");

    verifyNoChange();
  }

  @Test
  void install_whenApiNamesADataSetThatThePackageDoesNotHave_changesNothing() {
    assertThatThrownBy(() -> useCaseService.install(request(api("map"))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("'dataSetRef'")
        .hasMessageContaining("the package has no member with this identity");

    verifyNoChange();
  }

  @Test
  void install_whenApiHasAnInvalidSlug_changesNothingAndNamesTheField() {
    stubDatapool();

    assertThatThrownBy(
            () -> useCaseService.install(request(DATAPOOL_ID, dataSet(), api("Not a slug"))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(API_URN)
        .hasMessageContaining("field 'slug'");

    verifyNoChange();
  }

  @Test
  void install_whenDataSetHasApis_addsThemInOneUpdateAndRecordsOneLineEach() {
    stubDatapool();
    stubDataSet();
    stubSave();
    PackageMemberInputDTO openDataSet =
        member(
            PackageMemberKind.DATASET,
            DATASET_URN,
            "Trees",
            "Trees of the city",
            Map.of("openDataAccess", true));

    UseCase useCase = useCaseService.install(request(DATAPOOL_ID, api("map"), openDataSet));

    verify(dataSetService).create(dataSetCaptor.capture());
    DataSetInputDTO created = dataSetCaptor.getValue();
    assertThat(created.getName()).isEqualTo("Trees");
    assertThat(created.getDatapoolId()).isEqualTo(DATAPOOL_ID);
    assertThat(created.getOpenDataAccess()).isFalse();
    assertThat(created.getNamedApis()).isNull();

    // An API of a standard that Data sinks back needs such a Data sink, so the APIs come later.
    verify(dataSetService).update(eq(DATASET_ID), dataSetCaptor.capture());
    DataSetInputDTO input = dataSetCaptor.getValue();
    assertThat(input.getName()).isEqualTo("Trees");
    assertThat(input.getDatapoolId()).isEqualTo(DATAPOOL_ID);
    assertThat(input.getNamedApis())
        .singleElement()
        .satisfies(api -> {
          assertThat(api.getName()).isEqualTo("Tree map");
          assertThat(api.getSlug()).isEqualTo("map");
          assertThat(api.getStandard()).isEqualTo(ApiStandard.OWS);
        });
    assertThat(useCase.getArtifacts())
        .extracting(
            UseCaseArtifact::getArtifactType,
            UseCaseArtifact::getShellId,
            UseCaseArtifact::getOrigin)
        .containsExactly(
            tuple(UseCaseArtifactType.DATA_SET, DATASET_ID, DATASET_URN),
            tuple(UseCaseArtifactType.NAMED_API, API_ID, API_URN));
  }

  @Test
  void install_whenPackageHasADataFlow_bindsEachReferenceToItsCopy() {
    stubCreate();
    stubDatapool();
    stubDataSource();
    stubDataSet();
    stubMapping();
    stubDataSink();
    stubPipeline();

    UseCase useCase =
        useCaseService.install(
            request(
                DATAPOOL_ID,
                pipeline(SINK_URN),
                postgisSink(),
                mapping(),
                dataSet(),
                sqlSource(FOREIGN_URN),
                tree()));

    verify(mappingService).create(eq(DATASET_ID), mappingCaptor.capture());
    assertThat(mappingCaptor.getValue().getSource()).isEqualTo(VERSIONED_URN);
    assertThat(mappingCaptor.getValue().getTarget()).isEqualTo(VERSIONED_URN);
    verify(dataSinkService).create(sinkCaptor.capture());
    assertThat(sinkCaptor.getValue().getDataSetId()).isEqualTo(DATASET_ID);
    assertThat(sinkCaptor.getValue().getDataSinkType()).isEqualTo(DataSinkType.POSTGIS);
    assertThat(sinkCaptor.getValue().getName()).isEqualTo("Tree table");
    assertThat(sinkCaptor.getValue().getDescription()).isEqualTo("Writes the trees into a table");
    assertThat(sinkCaptor.getValue().getConfiguration().getTables())
        .extracting(
            DataSinkTableInputDTO::getId,
            DataSinkTableInputDTO::getName,
            DataSinkTableInputDTO::getElement)
        .containsExactly(tuple(null, "trees", VERSIONED_URN));
    verify(pipelineService).create(pipelineCaptor.capture());
    PipelineInputDTO pipeline = pipelineCaptor.getValue();
    assertThat(pipeline.getDataSetId()).isEqualTo(DATASET_ID);
    assertThat(pipeline.getName()).isEqualTo("Tree import");
    assertThat(pipeline.getDataSourceIds()).containsExactly(SOURCE_ID);
    assertThat(pipeline.getDataSinkIds()).containsExactly(SINK_ID);
    assertThat(pipeline.getModel()).doesNotContainKey("x-ui-styles").containsKey("edges");
    List<Map<String, Object>> nodes = nodesOf(pipeline);
    assertThat(nodes.get(1))
        .containsEntry("sourceRef", SOURCE_LOGICAL_URN + ":latest")
        .containsKey("x-ui-position");
    assertThat(nodes.get(2)).containsEntry("mappingRef", MAPPING_VERSIONED_URN);
    assertThat(nodes.get(3))
        .containsEntry("sinkRef", SINK_LOGICAL_URN + ":latest")
        .containsEntry("tableId", TABLE_ID.toString());
    assertThat(useCase.getArtifacts())
        .extracting(UseCaseArtifact::getArtifactType)
        .containsExactly(
            UseCaseArtifactType.DATA_STRUCTURE,
            UseCaseArtifactType.DATA_SOURCE,
            UseCaseArtifactType.DATA_SET,
            UseCaseArtifactType.MAPPING,
            UseCaseArtifactType.DATA_SINK,
            UseCaseArtifactType.DATA_SINK_TABLE,
            UseCaseArtifactType.PIPELINE);
  }

  @Test
  void install_whenPipelineWritesToFrost_bindsTheElementOfTheNodeAndKeepsThePort() {
    stubCreate();
    stubDatapool();
    stubDataSource();
    stubDataSet();
    stubMapping();
    stubDataSink();
    stubPipeline();

    useCaseService.install(
        request(
            DATAPOOL_ID,
            tree(),
            sqlSource(FOREIGN_URN),
            dataSet(),
            mapping(),
            frostSink(),
            pipeline(Map.of("sinkRef", SINK_URN, "port", "ThingTree", "element", FOREIGN_URN))));

    verify(dataSinkService).create(sinkCaptor.capture());
    assertThat(sinkCaptor.getValue().getDataSinkType()).isEqualTo(DataSinkType.FROST);
    assertThat(sinkCaptor.getValue().getConfiguration().getTables()).isEmpty();
    verify(pipelineService).create(pipelineCaptor.capture());
    assertThat(nodesOf(pipelineCaptor.getValue()).get(3))
        .containsEntry("sinkRef", SINK_LOGICAL_URN + ":latest")
        .containsEntry("port", "ThingTree")
        .containsEntry("element", VERSIONED_URN)
        .doesNotContainKey("tableId");
  }

  @Test
  void install_whenANodeNamesATableThatTheDataSinkDoesNotHave_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(
                    DATAPOOL_ID,
                    tree(),
                    sqlSource(FOREIGN_URN),
                    dataSet(),
                    mapping(),
                    postgisSink(),
                    pipeline(Map.of("sinkRef", SINK_URN, "tableId", "parks")))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("the table 'parks' in 'nodes[3].tableId'")
        .hasMessageContaining("its Data sink has no such table");

    verifyNoChange();
  }

  @Test
  void install_whenALayerNamesATableThatTheDataSinkDoesNotHave_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(DATAPOOL_ID, dataSet(), frostSink(), layer("trees", null, null))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("the table 'tree-table' in 'tableId'")
        .hasMessageContaining("its Data sink has no such table");

    verifyNoChange();
  }

  @Test
  void install_whenADataSetHasTwoDataSinksOfOneType_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(DATAPOOL_ID, dataSet(), frostSink(), in(DATASET_URN, parkSink()))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("is a second Data sink of the type FROST");

    verifyNoChange();
  }

  @ParameterizedTest
  @ValueSource(strings = {"tableName", "port", "element", "entityTypes"})
  void install_whenADataSinkHasAKeyThatTheInstallDoesNotRead_changesNothing(String key) {
    stubDatapool();
    Map<String, Object> document = new LinkedHashMap<>(postgisSink().getContent());
    document.put(key, "value");

    assertThatThrownBy(() ->
            useCaseService.install(
                request(
                    DATAPOOL_ID,
                    tree(),
                    dataSet(),
                    member(PackageMemberKind.DATASINK, SINK_URN, null, null, document))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("field '" + key + "'")
        .hasMessageContaining("a Data sink of a package cannot have this field");

    verifyNoChange();
  }

  @Test
  void install_whenTwoTablesHaveTheSameId_changesNothing() {
    stubDatapool();
    Map<String, Object> document = new LinkedHashMap<>(postgisSink().getContent());
    document.put(
        "tables",
        List.of(
            Map.of("id", "tree-table", "name", "trees", "element", FOREIGN_URN),
            Map.of("id", "tree-table", "name", "parks", "element", FOREIGN_URN)));

    assertThatThrownBy(() ->
            useCaseService.install(
                request(
                    DATAPOOL_ID,
                    tree(),
                    dataSet(),
                    member(PackageMemberKind.DATASINK, SINK_URN, null, null, document))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("tables[1].id")
        .hasMessageContaining("two tables have the id 'tree-table'");

    verifyNoChange();
  }

  @Test
  void install_whenPackageHasAMap_createsTheLayerWithTheIdsOfTheCopies() {
    stubCreate();
    stubDatapool();
    stubDataSet();
    stubDataSink();
    stubStyles();
    stubLayer();
    stubSave();

    UseCase useCase =
        useCaseService.install(
            request(
                DATAPOOL_ID,
                layer("trees", GREEN_STYLE_URN, List.of(ORANGE_STYLE_URN)),
                style(ORANGE_STYLE_URN, "trees-orange"),
                style(GREEN_STYLE_URN, "trees-green"),
                postgisSink(),
                tree(),
                dataSet()));

    verify(layerService).create(layerCaptor.capture());
    LayerInputDTO layer = layerCaptor.getValue();
    assertThat(layer.getDataSetId()).isEqualTo(DATASET_ID);
    assertThat(layer.getTableId()).isEqualTo(TABLE_ID);
    assertThat(layer.getDefaultStyleId()).isEqualTo(GREEN_ID);
    assertThat(layer.getAlternativeStyleIds()).containsExactly(ORANGE_ID);
    assertThat(layer.getLayerName()).isEqualTo("trees");
    assertThat(layer.getTitle()).isEqualTo("Street trees");
    assertThat(layer.getAttribute()).containsExactly("treeId", "position");
    assertThat(layer.getNativeBoundingBox()).containsEntry("minX", 7.625);
    assertThat(useCase.getArtifacts())
        .extracting(UseCaseArtifact::getArtifactType, UseCaseArtifact::getName)
        .containsExactly(
            tuple(UseCaseArtifactType.DATA_STRUCTURE, "Tree"),
            tuple(UseCaseArtifactType.DATA_SET, "Trees"),
            tuple(UseCaseArtifactType.DATA_SINK, "Tree table"),
            tuple(UseCaseArtifactType.DATA_SINK_TABLE, "trees"),
            tuple(UseCaseArtifactType.STYLE, "trees-orange"),
            tuple(UseCaseArtifactType.STYLE, "trees-green"),
            tuple(UseCaseArtifactType.LAYER, "trees"));
  }

  @Test
  void install_whenMappingNamesADataSetThatThePackageDoesNotHave_changesNothing() {
    assertThatThrownBy(() -> useCaseService.install(request(tree(), mapping())))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("'dataSetRef'")
        .hasMessageContaining("the package has no member with this identity");

    verifyNoChange();
  }

  @Test
  void install_whenPipelineReferencesAMemberOfAnotherKind_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(
                    DATAPOOL_ID,
                    tree(),
                    sqlSource(FOREIGN_URN),
                    dataSet(),
                    mapping(),
                    pipeline(MAPPING_URN))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("nodes[3].sinkRef")
        .hasMessageContaining("is not of the kind datasink");

    verifyNoChange();
  }

  @Test
  void install_whenLayerReferencesAStyleThatThePackageDoesNotHave_changesNothing() {
    stubDatapool();
    String unknown = "urn:core:standard:test:style:environment:other:z9y8x7w6v5";

    assertThatThrownBy(() ->
            useCaseService.install(
                request(DATAPOOL_ID, dataSet(), frostSink(), layer("trees", unknown, null))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("defaultStyleRef")
        .hasMessageContaining("the package has no member with this identity");

    verifyNoChange();
  }

  @Test
  void install_whenSinkTypeIsUnknown_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() -> useCaseService.install(request(DATAPOOL_ID, dataSet(), sink("kafka"))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("unknown sink type 'kafka'");

    verifyNoChange();
  }

  @Test
  void install_whenLayerNameIsInvalid_changesNothingAndNamesTheField() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(DATAPOOL_ID, dataSet(), frostSink(), layer("1trees", null, null))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(LAYER_URN)
        .hasMessageContaining("field 'layerName'");

    verifyNoChange();
  }

  @Test
  void install_whenLayerHasAnIncompleteCqlFilter_changesNothingAndNamesTheField() {
    stubDatapool();
    PackageMemberInputDTO layer = layer("trees", null, null);
    layer.getContent().put("cqlFilter", "status =");

    assertThatThrownBy(
            () -> useCaseService.install(request(DATAPOOL_ID, dataSet(), frostSink(), layer)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(LAYER_URN)
        .hasMessageContaining("field 'cqlFilter'");

    verifyNoChange();
  }

  @Test
  void install_whenMappingHasNoFields_changesNothingAndNamesTheField() {
    stubDatapool();
    PackageMemberInputDTO withoutFields = mapping();
    withoutFields.getContent().remove("fields");

    assertThatThrownBy(
            () -> useCaseService.install(request(DATAPOOL_ID, tree(), dataSet(), withoutFields)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(MAPPING_URN)
        .hasMessageContaining("field 'fields'");

    verifyNoChange();
  }

  @Test
  void install_whenMappingFieldsIsNotAnObject_changesNothingAndNamesTheField() {
    stubDatapool();
    PackageMemberInputDTO textFields = mapping();
    textFields.getContent().put("fields", "$.treeId");

    // The message goes to the caller, so it must not show the classes of the platform.
    assertThatThrownBy(
            () -> useCaseService.install(request(DATAPOOL_ID, tree(), dataSet(), textFields)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(MAPPING_URN)
        .hasMessageContaining("field '")
        .hasMessageNotContaining("java.")
        .hasMessageNotContaining("MappingInputDTO");

    verifyNoChange();
  }

  @Test
  void install_whenDataStructureHasOnlyItsId_changesNothingAndNamesTheField() {
    PackageMemberInputDTO withoutModel =
        member(FOREIGN_URN, "Tree", "Trees of the city", Map.of("$id", FOREIGN_URN));

    assertThatThrownBy(() -> useCaseService.install(request(withoutModel)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(FOREIGN_URN)
        .hasMessageContaining("needs a model in 'content'");

    verifyNoChange();
  }

  @Test
  void install_whenDataStructureHasOnlyATitleAndADescription_changesNothingAndNamesTheField() {
    PackageMemberInputDTO withoutModel =
        member(
            FOREIGN_URN, null, null, Map.of(TITLE, "Tree", "description", "The trees of the city"));

    assertThatThrownBy(() -> useCaseService.install(request(withoutModel)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(FOREIGN_URN)
        .hasMessageContaining("needs a model in 'content'");

    verifyNoChange();
  }

  @Test
  void install_whenApiCallNamesItsOwnDataStructure_bindsItToTheCopy() {
    stubTwoStructures();
    stubDatapool();
    stubDataSource();

    useCaseService.install(
        request(DATAPOOL_ID, tree(), avenue(), httpSource(treesCall(), avenuesCall())));

    verify(dataSourceService).create(sourceCaptor.capture());
    DataSourceInputDTO source = sourceCaptor.getValue();
    assertThat(source.getDataStructureVersionId()).isEqualTo(VERSION_ID);
    assertThat(apiCallsOf(source.getConnector()))
        .extracting(
            HttpConnectorConfiguration.ApiCall::id,
            HttpConnectorConfiguration.ApiCall::name,
            HttpConnectorConfiguration.ApiCall::dataStructureVersionId)
        .containsExactly(tuple(null, "Trees", null), tuple(null, "Avenues", AVENUE_VERSION_ID));
  }

  @Test
  void install_whenANodeNamesAnApiCall_bindsItToTheNewIdOfTheApiCall() {
    stubTwoStructures();
    stubDatapool();
    stubDataSource();
    stubDataSet();
    stubPipeline();
    when(dataSourceConnectorStore.read(any())).thenReturn(storedHttpConnector());

    useCaseService.install(
        request(
            DATAPOOL_ID,
            tree(),
            avenue(),
            httpSource(treesCall(), avenuesCall()),
            dataSet(),
            pipelineOf(sourceNode(Map.of("sourceRef", SOURCE_URN, "apiCallId", "avenues")))));

    verify(pipelineService).create(pipelineCaptor.capture());
    assertThat(nodesOf(pipelineCaptor.getValue()))
        .singleElement()
        .satisfies(node ->
            assertThat(node)
                .containsEntry("sourceRef", SOURCE_LOGICAL_URN + ":latest")
                .containsEntry("apiCallId", AVENUES_CALL_ID.toString()));
  }

  @Test
  void install_whenHttpDataSourceAndPipelineAreUnfinished_installsThemAsTheyAre() {
    stubCreate();
    stubDatapool();
    stubDataSource();
    stubDataSet();
    stubPipeline();
    PackageMemberInputDTO withoutApiCalls = httpSource();
    withoutApiCalls.getContent().remove("apiCalls");

    useCaseService.install(
        request(
            DATAPOOL_ID,
            tree(),
            withoutApiCalls,
            dataSet(),
            pipelineOf(sourceNode(Map.of("sourceRef", SOURCE_URN)))));

    verify(dataSourceService).create(sourceCaptor.capture());
    assertThat(apiCallsOf(sourceCaptor.getValue().getConnector())).isNull();
    verify(pipelineService).create(pipelineCaptor.capture());
    assertThat(nodesOf(pipelineCaptor.getValue()))
        .singleElement()
        .satisfies(node -> assertThat(node).doesNotContainKey("apiCallId"));
  }

  @Test
  void install_whenTwoApiCallsHaveTheSameId_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(DATAPOOL_ID, tree(), httpSource(treesCall(), treesCall()))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("field 'apiCalls[1].id': two API calls have the id 'trees'");

    verifyNoChange();
  }

  @Test
  void install_whenTheIdOfAnApiCallIsNoString_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(DATAPOOL_ID, tree(), httpSource(Map.of("id", 5, "name", "Trees")))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("'apiCalls[0].id' must be a string");

    verifyNoChange();
  }

  @Test
  void install_whenAnApiCallNamesADataStructureOutsideThePackage_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(DATAPOOL_ID, tree(), httpSource(treesCall(), avenuesCall()))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("references '" + AVENUE_URN + "' in 'apiCalls[1].element'")
        .hasMessageContaining("the package has no member with this identity");

    verifyNoChange();
  }

  @Test
  void install_whenANodeNamesAnApiCallThatItsDataSourceDoesNotHave_changesNothing() {
    stubDatapool();

    assertThatThrownBy(() ->
            useCaseService.install(
                request(
                    DATAPOOL_ID,
                    tree(),
                    httpSource(treesCall()),
                    dataSet(),
                    pipelineOf(
                        sourceNode(Map.of("sourceRef", SOURCE_URN, "apiCallId", "avenues"))))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining("the API call 'avenues' in 'nodes[0].apiCallId'")
        .hasMessageContaining("its Data source has no such API call");

    verifyNoChange();
  }

  @Test
  void install_whenApiCallNamesADataStructureVersion_changesNothingAndNamesTheField() {
    stubDatapool();
    Map<String, Object> apiCall =
        Map.of("name", "Trees", "path", "/trees", "dataStructureVersionId", VERSION_ID.toString());

    assertThatThrownBy(
            () -> useCaseService.install(request(DATAPOOL_ID, tree(), httpSource(apiCall))))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(SOURCE_URN)
        .hasMessageContaining("field 'connector.apiCalls[0].dataStructureVersionId'");

    verifyNoChange();
  }

  @ParameterizedTest
  @ValueSource(strings = {"cqlFilter", "crs", TITLE, "geometryColumnRef", "defaultStyleRef"})
  void install_whenALayerHasANumberWhereAStringBelongs_changesNothingAndNamesTheField(
      String field) {
    stubDatapool();
    PackageMemberInputDTO layer = layer("trees", null, null);
    layer.getContent().put(field, 4326);

    assertThatThrownBy(() ->
            useCaseService.install(request(DATAPOOL_ID, tree(), dataSet(), postgisSink(), layer)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(LAYER_URN)
        .hasMessageContaining("'%s' must be a string".formatted(field));

    verifyNoChange();
  }

  @Test
  void install_whenADescriptionIsNotAString_changesNothingAndNamesTheField() {
    stubDatapool();
    PackageMemberInputDTO sink = postgisSink();
    sink.getContent().put("description", List.of("Writes the trees into a table"));

    assertThatThrownBy(() -> useCaseService.install(request(DATAPOOL_ID, tree(), dataSet(), sink)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(SINK_URN)
        .hasMessageContaining("'description' must be a string");

    verifyNoChange();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        FOREIGN_URN,
        FOREIGN_URN + "#/$defs/Tree",
        TREE_ELEMENT_URN,
        TREE_ELEMENT_URN + "#/properties/species"
      })
  void install_whenADataStructureReferencesAnotherOneOfThePackage_changesNothing(String reference) {
    PackageMemberInputDTO avenue =
        member(AVENUE_URN, "Avenue", "Avenues of the city", avenueWith(Map.of("$ref", reference)));

    assertThatThrownBy(() -> useCaseService.install(request(treeWithElement(), avenue)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(AVENUE_URN)
        .hasMessageContaining(reference)
        .hasMessageContaining("'$defs.Avenue.properties.trees.$ref'");

    verifyNoChange();
  }

  @Test
  void install_whenAFieldThatTheInstallDoesNotBindNamesADataStructure_changesNothing() {
    stubDatapool();
    PackageMemberInputDTO pipeline =
        pipeline(
            Map.of(
                "sinkRef",
                SINK_URN,
                "tableId",
                "tree-table",
                "lookups",
                List.of(Map.of("element", FOREIGN_URN))));

    assertThatThrownBy(() ->
            useCaseService.install(
                request(
                    DATAPOOL_ID,
                    tree(),
                    sqlSource(FOREIGN_URN),
                    dataSet(),
                    mapping(),
                    postgisSink(),
                    pipeline)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(PIPELINE_URN)
        .hasMessageContaining("'nodes[3].lookups[0].element'");

    verifyNoChange();
  }

  @Test
  void install_whenADataStructureReferencesItsRootElement_changesNothing() {
    String rootElement = FOREIGN_URN.replace(":datastructure:", ":element:");
    when(modelRegistryGateway.hostModelUrnsOf(FOREIGN_URN))
        .thenReturn(Set.of(FOREIGN_URN, rootElement));
    PackageMemberInputDTO tree =
        member(FOREIGN_URN, "Tree", "Trees of the city", avenueWith(Map.of("$ref", rootElement)));

    assertThatThrownBy(() -> useCaseService.install(request(tree)))
        .isInstanceOf(InvalidInputException.class)
        .hasMessageContaining(rootElement);

    verifyNoChange();
  }

  @Test
  void install_whenADataStructureReferencesOneOutsideThePackage_installsIt() {
    stubCreate();
    Map<String, Object> model =
        avenueWith(
            Map.of(
                "anyOf",
                List.of(
                    Map.of("$ref", "#/$defs/Avenue"),
                    Map.of("$ref", "https://geojson.org/schema/Point.json"),
                    Map.of("$ref", FOREIGN_URN))));

    // The package does not have the Data structure of FOREIGN_URN, so the reference names a Data
    // structure of this instance. The Data structure service decides on it.
    useCaseService.install(request(member(AVENUE_URN, "Avenue", "Avenues of the city", model)));

    verify(dataStructureService).create(any());
  }

  @Test
  void findByIdOrThrow_whenUseCaseDoesNotExist_throwsResourceNotFound() {
    UUID unknownId = UUID.fromString("99999999-9999-4000-8000-000000000009");
    when(useCaseRepository.findById(unknownId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> useCaseService.findByIdOrThrow(unknownId))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  /** The install failed before its first change: no record and no artifact. */
  private void verifyNoChange() {
    verify(useCaseRepository, never()).saveAndFlush(any());
    verifyNoArtifactCreated();
  }

  private void verifyNoArtifactCreated() {
    verifyNoInteractions(
        dataStructureService,
        dataStructureVersionService,
        dataSourceService,
        dataSetService,
        mappingService,
        dataSinkService,
        pipelineService,
        styleService,
        layerService);
  }

  /** The platform gives a new Data structure an empty version 1.0.0, and the install fills it. */
  private void stubCreate() {
    DataStructureVersion version = new DataStructureVersion();
    version.setId(VERSION_ID);
    version.setModelUrn(VERSIONED_URN);
    DataStructure structure = new DataStructure();
    structure.setId(STRUCTURE_ID);
    structure.getDataStructureVersions().add(version);
    when(dataStructureService.create(any())).thenReturn(structure);
    when(dataStructureVersionService.update(eq(VERSION_ID), any())).thenReturn(version);
    when(modelRegistryGateway.logicalUrn(VERSIONED_URN)).thenReturn(LOGICAL_URN);
    stubSave();
  }

  /** The platform gives each of the two Data structures the version that belongs to its name. */
  private void stubTwoStructures() {
    Map<UUID, DataStructureVersion> versions = new LinkedHashMap<>();
    for (UUID id : List.of(VERSION_ID, AVENUE_VERSION_ID)) {
      DataStructureVersion version = new DataStructureVersion();
      version.setId(id);
      version.setModelUrn("urn:core:platform:civitas:datastructure:common:" + id + ":1.0.0");
      versions.put(id, version);
    }
    when(dataStructureService.create(any()))
        .thenAnswer(invocation -> {
          DataStructureInputDTO input = invocation.getArgument(0);
          DataStructure structure = new DataStructure();
          structure.setId(UUID.randomUUID());
          structure
              .getDataStructureVersions()
              .add(versions.get("Avenue".equals(input.getName()) ? AVENUE_VERSION_ID : VERSION_ID));
          return structure;
        });
    when(dataStructureVersionService.update(any(), any()))
        .thenAnswer(invocation -> versions.get(invocation.<UUID>getArgument(0)));
    stubSave();
  }

  private void stubSave() {
    when(useCaseRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
  }

  private void stubDatapool() {
    when(dataPoolRepository.existsById(DATAPOOL_ID)).thenReturn(true);
  }

  private void stubDataSource() {
    DataSource source =
        DataSource.builder()
            .configurationLogicalUrn(SOURCE_LOGICAL_URN)
            .configurationUrn(SOURCE_LOGICAL_URN + ":1.0.0")
            .build();
    source.setId(SOURCE_ID);
    when(dataSourceService.create(any())).thenReturn(source);
  }

  private void stubDataSet() {
    NamedApi api = NamedApi.builder().slug("map").build();
    api.setId(API_ID);
    DataSet dataSet =
        DataSet.builder()
            .name("Trees")
            .manifestLogicalUrn("urn:core:platform:civitas:dataset:common:" + DATASET_ID)
            .build();
    dataSet.setId(DATASET_ID);
    dataSet.getNamedApis().add(api);
    when(dataSetService.create(any())).thenReturn(dataSet);
    // Only a package with named APIs updates its Dataset.
    lenient().when(dataSetService.update(eq(DATASET_ID), any())).thenReturn(dataSet);
  }

  /** The Dataset service gives each of the two Datasets the id that belongs to its name. */
  private void stubTwoDataSets() {
    when(dataSetService.create(any()))
        .thenAnswer(invocation -> {
          DataSetInputDTO input = invocation.getArgument(0);
          UUID id = "Parks".equals(input.getName()) ? PARKS_ID : DATASET_ID;
          DataSet dataSet =
              DataSet.builder()
                  .name(input.getName())
                  .manifestLogicalUrn("urn:core:platform:civitas:dataset:common:" + id)
                  .build();
          dataSet.setId(id);
          return dataSet;
        });
  }

  private static DataSet dataSetWithApi(UUID dataSetId, String slug, UUID apiId) {
    NamedApi api = NamedApi.builder().slug(slug).build();
    api.setId(apiId);
    DataSet dataSet = DataSet.builder().build();
    dataSet.setId(dataSetId);
    dataSet.getNamedApis().add(api);
    return dataSet;
  }

  private void stubMapping() {
    when(mappingService.create(any(), any()))
        .thenReturn(
            new MappingService.StoredMapping(
                new ModelRegistryGateway.ModelPin(
                    MAPPING_LOGICAL_URN, MAPPING_VERSIONED_URN, "1.0.0"),
                new MappingInputDTO()));
  }

  private void stubDataSink() {
    DataSink sink = new DataSink();
    sink.setId(SINK_ID);
    sink.setConfigurationLogicalUrn(SINK_LOGICAL_URN);
    sink.setConfigurationUrn(SINK_VERSIONED_URN);
    DataSinkTable table = new DataSinkTable();
    table.setId(TABLE_ID);
    table.setName("trees");
    sink.getTables().add(table);
    when(dataSinkService.create(any())).thenReturn(sink);
  }

  private void stubPipeline() {
    Pipeline pipeline = Pipeline.builder().name("Tree import").build();
    pipeline.setId(PIPELINE_ID);
    when(pipelineService.create(any())).thenReturn(pipeline);
  }

  /** The style service gives each style the id that belongs to its name. */
  private void stubStyles() {
    when(styleService.create(any()))
        .thenAnswer(invocation -> {
          StyleInputDTO input = invocation.getArgument(0);
          Style style = new Style();
          style.setId("trees-green".equals(input.getName()) ? GREEN_ID : ORANGE_ID);
          style.setName(input.getName());
          return style;
        });
  }

  private void stubLayer() {
    Layer layer = new Layer();
    layer.setId(LAYER_ID);
    layer.setLayerName("trees");
    when(layerService.create(any())).thenReturn(layer);
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> nodesOf(PipelineInputDTO pipeline) {
    return (List<Map<String, Object>>) pipeline.getModel().get("nodes");
  }

  /** A Mapping document as a package carries it, with its Data structures by their identity. */
  private static PackageMemberInputDTO mapping() {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("$schema", "https://civitasconnect.digital/core/mapping/v1");
    document.put("id", MAPPING_URN);
    document.put(TITLE, "Row to tree");
    document.put("source", FOREIGN_URN);
    document.put("target", FOREIGN_URN);
    document.put("fields", Map.of("$.treeId", "$.tree_id"));
    return member(PackageMemberKind.MAPPING, MAPPING_URN, null, null, document);
  }

  private static PackageMemberInputDTO postgisSink() {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("$schema", "https://civitasconnect.digital/core/datasink/v1");
    document.put("id", SINK_URN);
    document.put(TITLE, "Tree table");
    document.put("description", "Writes the trees into a table");
    document.put("connectionType", "postgis");
    document.put(
        "tables", List.of(Map.of("id", "tree-table", "name", "trees", "element", FOREIGN_URN)));
    return member(PackageMemberKind.DATASINK, SINK_URN, null, null, document);
  }

  private static PackageMemberInputDTO frostSink() {
    return member(
        PackageMemberKind.DATASINK,
        SINK_URN,
        null,
        null,
        Map.of(TITLE, "Sensor store", "connectionType", "frost"));
  }

  private static PackageMemberInputDTO sink(String connectionType) {
    return member(
        PackageMemberKind.DATASINK,
        SINK_URN,
        null,
        null,
        Map.of(TITLE, "Sensor store", "connectionType", connectionType));
  }

  /** A Pipeline document whose sink node writes into the tree table of the referenced member. */
  private static PackageMemberInputDTO pipeline(String sinkReference) {
    return pipeline(Map.of("sinkRef", sinkReference, "tableId", "tree-table"));
  }

  /** A Pipeline document whose sink node has the fields. */
  private static PackageMemberInputDTO pipeline(Map<String, Object> sinkFields) {
    Map<String, Object> sinkNode = new LinkedHashMap<>(sinkFields);
    sinkNode.putAll(Map.of("id", "n-sink", "kind", "sink", "label", "Tree table"));
    Map<String, Object> position = Map.of("x", 0, "y", 120);
    List<Map<String, Object>> nodes =
        List.of(
            Map.of("id", "n-start", "kind", "start", "label", "Start"),
            Map.of(
                "id",
                "n-source",
                "kind",
                "source",
                "label",
                "Tree database",
                "sourceRef",
                SOURCE_URN,
                "x-ui-position",
                position),
            Map.of(
                "id",
                "n-mapping",
                "kind",
                "mapping",
                "label",
                "Row to tree",
                "mappingRef",
                MAPPING_URN),
            sinkNode,
            Map.of("id", "n-end", "kind", "end", "label", "End"));
    List<Map<String, Object>> edges =
        List.of(
            Map.of("id", "e-1", "source", "n-start", "target", "n-source"),
            Map.of("id", "e-2", "source", "n-source", "target", "n-mapping"),
            Map.of("id", "e-3", "source", "n-mapping", "target", "n-sink"),
            Map.of("id", "e-4", "source", "n-sink", "target", "n-end"));
    return member(
        PackageMemberKind.PIPELINE,
        PIPELINE_URN,
        "Tree import",
        null,
        Map.of("nodes", nodes, "edges", edges, "x-ui-styles", Map.of("nodes", List.of())));
  }

  /** A Pipeline document with only the node. */
  private static PackageMemberInputDTO pipelineOf(Map<String, Object> node) {
    return member(
        PackageMemberKind.PIPELINE,
        PIPELINE_URN,
        "Tree import",
        null,
        Map.of("nodes", List.of(node), "edges", List.of()));
  }

  private static Map<String, Object> sourceNode(Map<String, Object> fields) {
    Map<String, Object> node = new LinkedHashMap<>(fields);
    node.putAll(Map.of("id", "n-source", "kind", "source", "label", "Tree service"));
    return node;
  }

  private static PackageMemberInputDTO style(String urn, String name) {
    return member(
        PackageMemberKind.STYLE,
        urn,
        null,
        null,
        Map.of("name", name, "sldContent", "<StyledLayerDescriptor/>"));
  }

  /** A layer document with its references by the identities in the package. */
  private static PackageMemberInputDTO layer(
      String layerName, String defaultStyle, List<String> alternativeStyles) {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("layerName", layerName);
    document.put(TITLE, "Street trees");
    document.put("keywords", List.of("tree"));
    document.put("sinkRef", SINK_URN);
    document.put("tableId", "tree-table");
    if (defaultStyle != null) {
      document.put("defaultStyleRef", defaultStyle);
    }
    if (alternativeStyles != null) {
      document.put("alternativeStyleRefs", alternativeStyles);
    }
    document.put("attribute", List.of("treeId", "position"));
    document.put("geometryColumnRef", "position");
    document.put("crs", "EPSG:4326");
    Map<String, Object> box = Map.of("minX", 7.625, "minY", 51.95, "maxX", 7.645, "maxY", 51.972);
    document.put("nativeBoundingBox", box);
    document.put("latLonBoundingBox", box);
    return member(PackageMemberKind.LAYER, LAYER_URN, null, null, document);
  }

  /** A Data structure document as a package from another instance carries it. */
  private static Map<String, Object> model() {
    return Map.of(
        "$schema",
        "https://json-schema.org/draft/2020-12/schema",
        "$id",
        FOREIGN_URN,
        TITLE,
        "Tree cadastre",
        "$defs",
        Map.of("Tree", Map.of("type", "object")));
  }

  /** The Data structure of {@link #tree()}, whose member has an identity of its own. */
  private static PackageMemberInputDTO treeWithElement() {
    Map<String, Object> model = new LinkedHashMap<>(model());
    model.put("$defs", Map.of("Tree", Map.of("$id", TREE_ELEMENT_URN, "type", "object")));
    return member(FOREIGN_URN, "Tree", "Trees of the city", model);
  }

  /** A second Data structure, whose property {@code trees} has the schema. */
  private static Map<String, Object> avenueWith(Map<String, Object> trees) {
    return Map.of(
        "$id",
        AVENUE_URN,
        "$ref",
        "#/$defs/Avenue",
        "$defs",
        Map.of("Avenue", Map.of("type", "object", "properties", Map.of("trees", trees))));
  }

  private static PackageMemberInputDTO tree() {
    return member(FOREIGN_URN, "Tree", "Trees of the city", model());
  }

  /** A Data source document as a package carries it, with its Data structure by its identity. */
  private static PackageMemberInputDTO sqlSource(String element) {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("$schema", "https://civitasconnect.digital/core/datasource/v1");
    document.put("id", SOURCE_URN);
    document.put(TITLE, "Tree database");
    document.put("description", "Reads the trees from the database of the city");
    document.put("connectionType", "sql");
    document.put("element", element);
    document.put("driver", "postgres");
    document.put("dsn", "postgres://trees-db:5432/city");
    document.put("table", "trees");
    document.put("columns", List.of("tree_id", "species"));
    document.put("user", "trees");
    document.put("password", "secret");
    return member(PackageMemberKind.DATASOURCE, SOURCE_URN, null, null, document);
  }

  private static PackageMemberInputDTO avenue() {
    return member(
        AVENUE_URN, "Avenue", "Avenues of the city", avenueWith(Map.of("type", "integer")));
  }

  /** An API call that reads the Data structure of its Data source. */
  private static Map<String, Object> treesCall() {
    return Map.of("id", "trees", "name", "Trees", "path", "/trees");
  }

  /** An API call that names a Data structure of its own. */
  private static Map<String, Object> avenuesCall() {
    return Map.of("id", "avenues", "name", "Avenues", "path", "/avenues", "element", AVENUE_URN);
  }

  /** The connector of the two API calls as the platform stores it: in the same order, with ids. */
  private static ConnectorConfiguration storedHttpConnector() {
    return ConnectorJson.readStored(
        ConnectorType.HTTP,
        Map.of(
            "apiCalls",
            List.of(
                Map.of("id", TREES_CALL_ID.toString(), "name", "Trees"),
                Map.of("id", AVENUES_CALL_ID.toString(), "name", "Avenues"))));
  }

  private static List<HttpConnectorConfiguration.ApiCall> apiCallsOf(
      ConnectorConfiguration connector) {
    return ((HttpConnectorConfiguration) connector).apiCalls();
  }

  /** An HTTP Data source document with the API calls, as a package carries it. */
  @SafeVarargs
  private static PackageMemberInputDTO httpSource(Map<String, Object>... apiCalls) {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("id", SOURCE_URN);
    document.put(TITLE, "Tree service");
    document.put("description", "Reads the trees from the service of the city");
    document.put("connectionType", "http");
    document.put("element", FOREIGN_URN);
    document.put("baseUrl", "https://trees.example.org/v1");
    document.put("apiCalls", List.of(apiCalls));
    return member(PackageMemberKind.DATASOURCE, SOURCE_URN, null, null, document);
  }

  private static PackageMemberInputDTO mqttSource(int qos, Map<String, Object> otherKeys) {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("id", SOURCE_URN);
    document.put(TITLE, "Air quality feed");
    document.put("description", "Receives the measurements of the stations");
    document.put("connectionType", "mqtt");
    document.put("element", FOREIGN_URN);
    document.put("urls", List.of("tcp://broker:1883"));
    document.put("topics", List.of("air-quality/+"));
    document.put("qos", qos);
    document.putAll(otherKeys);
    return member(PackageMemberKind.DATASOURCE, SOURCE_URN, null, null, document);
  }

  private static PackageMemberInputDTO dataSet() {
    return member(
        PackageMemberKind.DATASET,
        DATASET_URN,
        "Trees",
        "Trees of the city",
        Map.of("openDataAccess", false));
  }

  private static PackageMemberInputDTO api(String slug) {
    return member(
        PackageMemberKind.API,
        API_URN,
        null,
        null,
        Map.of("name", "Tree map", "slug", slug, "standard", "OWS"));
  }

  private static PackageMemberInputDTO parks() {
    return member(
        PackageMemberKind.DATASET,
        PARKS_URN,
        "Parks",
        "Parks of the city",
        Map.of("openDataAccess", false));
  }

  private static PackageMemberInputDTO parkSink() {
    return member(
        PackageMemberKind.DATASINK,
        PARKS_SINK_URN,
        null,
        null,
        Map.of(TITLE, "Park store", "connectionType", "frost"));
  }

  private static PackageMemberInputDTO parkApi() {
    return member(
        PackageMemberKind.API,
        PARKS_API_URN,
        null,
        null,
        Map.of("name", "Park map", "slug", "parks", "standard", "STA"));
  }

  /** The member in the Dataset with the identity, or in none for null. */
  private static PackageMemberInputDTO in(String dataSetUrn, PackageMemberInputDTO member) {
    member.setDataSetRef(dataSetUrn);
    return member;
  }

  private static PackageMemberInputDTO member(
      String urn, String name, String description, Map<String, Object> content) {
    return member(PackageMemberKind.DATASTRUCTURE, urn, name, description, content);
  }

  private static PackageMemberInputDTO member(
      PackageMemberKind kind,
      String urn,
      String name,
      String description,
      Map<String, Object> content) {
    PackageMemberInputDTO member = new PackageMemberInputDTO();
    member.setKind(kind);
    member.setUrn(urn);
    member.setName(name);
    member.setDescription(description);
    member.setContent(content);
    // A member of a Dataset belongs to the Dataset of dataSet() unless a test says otherwise.
    if (PART_OF_DATASET.contains(kind)) {
      member.setDataSetRef(DATASET_URN);
    }
    return member;
  }

  private static UseCaseInputDTO request(PackageMemberInputDTO... members) {
    return request((UUID) null, members);
  }

  private static UseCaseInputDTO request(UUID datapoolId, PackageMemberInputDTO... members) {
    PackageManifestInputDTO manifest = new PackageManifestInputDTO();
    manifest.setId(PACKAGE_ID);
    manifest.setVersion("1.0.0");
    manifest.setMembers(List.of(members));
    UseCaseInputDTO input = new UseCaseInputDTO();
    input.setDatapoolId(datapoolId);
    input.setPackageManifest(manifest);
    return input;
  }
}
