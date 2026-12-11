package de.civitascore.portal.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.model.output.DataSinkOutputDTO;
import de.civitascore.portal.model.output.DataSinkStatus;
import de.civitascore.portal.model.output.DataSinkTableOutputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.repository.PipelineRepository;
import de.civitascore.portal.util.RestPage;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

@DisplayName("DataSink Controller Integration Tests")
class DataSinkControllerIntegrationTest
    extends DataSetSubEntityControllerIntegrationTest<DataSinkInputDTO, DataSinkOutputDTO> {

  private static final String UNIQUE_CONSTRAINT_URN =
      "urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION";
  private static final String RESOURCE_IN_USE_URN = "urn:civitas:error:RESOURCE_IN_USE";

  /** The types a test can create; NGSI_LD needs the NGSI-LD feature, which is off here. */
  private static final List<DataSinkType> CREATABLE_TYPES =
      List.of(DataSinkType.FROST, DataSinkType.POSTGIS);

  @Override
  protected String getSubEntityPathSegment() {
    return "datasinks";
  }

  @Override
  protected UUID createEntityIn(DataSet dataSet) {
    return portalData.dataSink(dataSet).getId();
  }

  @Override
  protected Set<HttpMethod> unservedItemMethods() {
    return Set.of(HttpMethod.PATCH);
  }

  @Autowired private DataSetRepository dataSetRepository;
  @Autowired private DataSinkRepository dataSinkRepository;
  @Autowired private DataSinkTableRepository dataSinkTableRepository;
  @Autowired private LayerRepository layerRepository;
  @Autowired private ModelRegistryGateway modelRegistryGateway;
  @Autowired private PipelineRepository pipelineRepository;

  private UUID testDataSetId;
  private UUID testPipelineId;

  private void ensureTestData() {
    if (testDataSetId == null || dataSetRepository.findById(testDataSetId).isEmpty()) {
      DataSet ds = portalData.dataSet(b -> b.dataSetStatus(DataSetStatus.DRAFT));
      testDataSetId = ds.getId();
      testPipelineId = portalData.pipeline(ds).getId();
    }
  }

  private DataSet testDataSet() {
    ensureTestData();
    return dataSetRepository.findById(testDataSetId).orElseThrow();
  }

  private DataSink storage(DataSinkType type, Consumer<DataSink> customizer) {
    return portalData.dataSink(
        testDataSet(),
        null,
        sink -> {
          sink.setDataSinkType(type);
          customizer.accept(sink);
        });
  }

  private String element(String title) {
    DataStructureVersion version =
        portalData.dataStructureVersion(
            portalData.dataStructure(),
            b -> b.dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE));
    return portalData
        .attachModel(version, portalData.dataStructureVersionModel(title))
        .getModelUrn();
  }

  private static DataSinkInputDTO inputOf(DataSinkType type) {
    DataSinkInputDTO input = new DataSinkInputDTO();
    input.setName(type + " storage");
    input.setDataSinkType(type);
    return input;
  }

  private Map<String, Object> definitionOf(UUID dataSinkId) {
    String urn = dataSinkRepository.findById(dataSinkId).orElseThrow().getConfigurationUrn();
    return modelRegistryGateway
        .fetchPayload(urn)
        .map(ModelRegistryGateway.RegistryDocument::content)
        .orElseThrow();
  }

  @Override
  protected String getEndpointPath() {
    ensureTestData();
    return "/datasets/" + testDataSetId + "/datasinks";
  }

  /** A Dataset holds one storage per type, so each call creates a type the Dataset lacks. */
  @Override
  protected UUID createTestEntity() {
    ensureTestData();
    Set<DataSinkType> present =
        dataSinkRepository.findByDataSetId(testDataSetId).stream()
            .map(DataSink::getDataSinkType)
            .collect(Collectors.toSet());
    DataSinkType type =
        CREATABLE_TYPES.stream()
            .filter(candidate -> !present.contains(candidate))
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("No storage type left in the dataset"));
    ResponseEntity<DataSinkOutputDTO> response = performCreate(inputOf(type));
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    return response.getBody().getId();
  }

  @Override
  protected DataSinkInputDTO createValidInput() {
    ensureTestData();
    return inputOf(DataSinkType.FROST);
  }

  @Override
  protected DataSinkInputDTO createInvalidInput() {
    ensureTestData();
    return new DataSinkInputDTO();
  }

  @Override
  protected DataSinkInputDTO createUpdateInput() {
    return createValidInput();
  }

  @Override
  protected ParameterizedTypeReference<DataSinkOutputDTO> getOutputTypeReference() {
    return new ParameterizedTypeReference<>() {};
  }

  @Override
  protected ParameterizedTypeReference<RestPage<DataSinkOutputDTO>> getPageTypeReference() {
    return new ParameterizedTypeReference<>() {};
  }

  @Override
  protected UUID getIdFromOutput(DataSinkOutputDTO output) {
    return output.getId();
  }

  @Override
  protected void performAdditionalCleanup() {
    portalData.cleanAll();
    testDataSetId = null;
    testPipelineId = null;
  }

  // ── Read tests ────────────────────────────────────────────────────────────

  @Nested
  @DisplayName("Read DataSink Tests")
  class ReadDataSinkTests {

    @Test
    @DisplayName("GET returns a new storage as configured, without tables or Pipelines")
    void getReturnsNewStorage() {
      UUID id = createTestEntity();

      ResponseEntity<DataSinkOutputDTO> response = performGetById(id);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      DataSinkOutputDTO body = response.getBody();
      assertThat(body).isNotNull();
      assertThat(body.getId()).isEqualTo(id);
      assertThat(body.getDataSinkType()).isEqualTo(DataSinkType.FROST);
      assertThat(body.getDataSetId()).isEqualTo(testDataSetId);
      assertThat(body.getStatus()).isEqualTo(DataSinkStatus.CONFIGURED);
      assertThat(body.getConfiguration().getTables()).isEmpty();
      assertThat(body.getPipelineIds()).isEmpty();
      assertThat(body.isInUseByPipeline()).isFalse();
      assertThat(body.isInUseByLayer()).isFalse();
      assertThat(body.getConfigurationUrn())
          .startsWith("urn:core:platform:civitas:datasink:common:" + id + ":");
    }

    @Test
    @DisplayName("GET reports a provisioned storage as PROVISIONED")
    void getReportsProvisionedStorage() {
      DataSink sink = storage(DataSinkType.FROST, s -> s.setProvisioned(true));

      ResponseEntity<DataSinkOutputDTO> response = performGetById(sink.getId());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().getStatus()).isEqualTo(DataSinkStatus.PROVISIONED);
    }

    @Test
    @DisplayName("GET lists the tables of a POSTGIS storage by name with status and version")
    void getListsPostgisTables() {
      DataSink sink = storage(DataSinkType.POSTGIS, s -> {});
      String roadElement = element("Road");
      DataSinkTable roads = portalData.table(sink, "roads", roadElement);
      DataSinkTable bridges = portalData.table(sink, "bridges", element("Bridge"));
      bridges.setProvisioned(true);
      dataSinkTableRepository.save(bridges);
      portalData.layer(testDataSet(), roads);

      ResponseEntity<DataSinkOutputDTO> response = performGetById(sink.getId());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      DataSinkOutputDTO body = response.getBody();
      assertThat(body.isInUseByLayer()).isTrue();
      assertThat(body.getConfiguration().getTables())
          .extracting(DataSinkTableOutputDTO::getName)
          .containsExactly("bridges", "roads");
      assertThat(body.getConfiguration().getTables())
          .extracting(DataSinkTableOutputDTO::getStatus)
          .containsExactly(DataSinkStatus.PROVISIONED, DataSinkStatus.CONFIGURED);
      DataSinkTableOutputDTO roadsOutput = body.getConfiguration().getTables().get(1);
      assertThat(roadsOutput.getId()).isEqualTo(roads.getId());
      assertThat(roadsOutput.getDataSinkId()).isEqualTo(sink.getId());
      assertThat(roadsOutput.getElement()).isEqualTo(roadElement);
      assertThat(roadsOutput.getDataStructureVersion()).isNotNull();
      assertThat(roadsOutput.isInUseByLayer()).isTrue();
      assertThat(body.getConfiguration().getTables().getFirst().isInUseByLayer()).isFalse();
    }

    @Test
    @DisplayName("GET reports the Pipelines that write into the storage")
    void getReportsLinkingPipelines() {
      Pipeline pipeline = pipelineRepository.findById(testPipeline()).orElseThrow();
      DataSink sink = portalData.dataSink(testDataSet(), pipeline);

      ResponseEntity<DataSinkOutputDTO> response = performGetById(sink.getId());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().isInUseByPipeline()).isTrue();
      assertThat(response.getBody().getPipelineIds()).containsExactly(testPipelineId);
    }

    @Test
    @DisplayName("The list holds a storage scheduled for deletion with its status")
    void listHoldsPendingStorage() {
      DataSink active = storage(DataSinkType.FROST, s -> {});
      DataSink pending =
          storage(
              DataSinkType.POSTGIS,
              s -> {
                s.setProvisioned(true);
                s.markPendingUnprovision();
              });

      ResponseEntity<RestPage<DataSinkOutputDTO>> response = performGetAll();

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().getContent())
          .extracting(DataSinkOutputDTO::getId, DataSinkOutputDTO::getStatus)
          .containsExactlyInAnyOrder(
              tuple(active.getId(), DataSinkStatus.CONFIGURED),
              tuple(pending.getId(), DataSinkStatus.SCHEDULED_FOR_DELETION));
      assertThat(performGetById(pending.getId()).getBody().getStatus())
          .isEqualTo(DataSinkStatus.SCHEDULED_FOR_DELETION);
    }

    @Test
    @DisplayName("A table scheduled for deletion is listed with its status")
    void pendingTableIsListedWithStatus() {
      DataSink sink = storage(DataSinkType.POSTGIS, s -> s.setProvisioned(true));
      DataSinkTable table = portalData.table(sink, "roads", element("Road"));
      table.setProvisioned(true);
      table.markPendingUnprovision();
      dataSinkTableRepository.save(table);

      ResponseEntity<DataSinkOutputDTO> response = performGetById(sink.getId());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().getConfiguration().getTables())
          .singleElement()
          .satisfies(output ->
              assertThat(output.getStatus()).isEqualTo(DataSinkStatus.SCHEDULED_FOR_DELETION));
    }
  }

  private UUID testPipeline() {
    ensureTestData();
    return testPipelineId;
  }

  // ── Write tests ───────────────────────────────────────────────────────────

  @Nested
  @DisplayName("Create DataSink Tests")
  class CreateDataSinkTests {

    @ParameterizedTest
    @EnumSource(
        value = DataSinkType.class,
        names = {"FROST", "POSTGIS"})
    @DisplayName("POST creates a storage of the type with its definition")
    void postCreatesStorage(DataSinkType type) {
      ResponseEntity<DataSinkOutputDTO> response = performCreate(inputOf(type));

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      DataSinkOutputDTO body = response.getBody();
      assertThat(body).isNotNull();
      assertThat(body.getName()).isEqualTo(type + " storage");
      assertThat(body.getDescription()).isNull();
      assertThat(body.getDataSinkType()).isEqualTo(type);
      assertThat(body.getDataSetId()).isEqualTo(testDataSetId);
      assertThat(body.getStatus()).isEqualTo(DataSinkStatus.CONFIGURED);
      assertThat(body.getConfiguration().getTables()).isEmpty();
      assertThat(body.getPipelineIds()).isEmpty();
      DataSink stored = dataSinkRepository.findById(body.getId()).orElseThrow();
      assertThat(stored.getDataSet().getId()).isEqualTo(testDataSetId);
      assertThat(stored.getConfigurationLogicalUrn())
          .isEqualTo("urn:core:platform:civitas:datasink:common:" + body.getId());
      assertThat(body.getConfigurationUrn()).isEqualTo(stored.getConfigurationUrn());
      assertThat(definitionOf(body.getId()))
          .containsEntry("connectionType", type.name().toLowerCase(Locale.ROOT));
    }

    @Test
    @DisplayName("POST with a blank name answers 400 and creates nothing")
    void postRejectsBlankName() {
      DataSinkInputDTO input = inputOf(DataSinkType.FROST);
      input.setName(" ");

      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(getEndpointPath(), HttpMethod.POST, createAuthHeaders(), input);

      assertRejected(response, HttpStatus.BAD_REQUEST, "urn:civitas:error:VALIDATION_FAILED");
      assertThat(dataSinkRepository.findByDataSetId(testDataSetId)).isEmpty();
    }

    @Test
    @DisplayName("PUT replaces the name and the description")
    void putReplacesNameAndDescription() {
      UUID id = createTestEntity();
      DataSinkInputDTO input = createValidInput();
      input.setName("Messstationen");
      input.setDescription("Messwerte der Pegel");

      ResponseEntity<DataSinkOutputDTO> response = performUpdate(id, input);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(response.getBody().getName()).isEqualTo("Messstationen");
      assertThat(response.getBody().getDescription()).isEqualTo("Messwerte der Pegel");
      DataSink stored = dataSinkRepository.findById(id).orElseThrow();
      assertThat(stored.getName()).isEqualTo("Messstationen");
      assertThat(stored.getDescription()).isEqualTo("Messwerte der Pegel");
    }

    @Test
    @DisplayName("POST stores a POSTGIS definition with an empty table list")
    void postStoresEmptyPostgisTables() {
      ResponseEntity<DataSinkOutputDTO> response = performCreate(inputOf(DataSinkType.POSTGIS));

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
      assertThat(definitionOf(response.getBody().getId())).containsEntry("tables", List.of());
    }

    @Test
    @DisplayName("POST of an NGSI_LD storage answers 400 while NGSI-LD is disabled")
    void postRejectsNgsiLdWhileDisabled() {
      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(
              getEndpointPath(),
              HttpMethod.POST,
              createAuthHeaders(),
              inputOf(DataSinkType.NGSI_LD));

      assertRejected(response, HttpStatus.BAD_REQUEST, "urn:civitas:error:INVALID_INPUT");
      assertThat(dataSinkRepository.findByDataSetId(testDataSetId)).isEmpty();
    }

    @Test
    @DisplayName("POST accepts storages of different types in one dataset")
    void postAcceptsDifferentTypes() {
      assertThat(performCreate(inputOf(DataSinkType.FROST)).getStatusCode())
          .isEqualTo(HttpStatus.CREATED);
      assertThat(performCreate(inputOf(DataSinkType.POSTGIS)).getStatusCode())
          .isEqualTo(HttpStatus.CREATED);

      assertThat(dataSinkRepository.findByDataSetId(testDataSetId))
          .extracting(DataSink::getDataSinkType)
          .containsExactlyInAnyOrder(DataSinkType.FROST, DataSinkType.POSTGIS);
    }

    @ParameterizedTest
    @EnumSource(
        value = DataSinkType.class,
        names = {"FROST", "POSTGIS"})
    @DisplayName("POST of a second storage of a type answers 409")
    void postRejectsSecondOfType(DataSinkType type) {
      DataSink existing = storage(type, s -> {});

      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(
              getEndpointPath(), HttpMethod.POST, createAuthHeaders(), inputOf(type));

      assertRejected(response, HttpStatus.CONFLICT, UNIQUE_CONSTRAINT_URN);
      assertThat(dataSinkRepository.findByDataSetId(testDataSetId))
          .extracting(DataSink::getId)
          .containsExactly(existing.getId());
    }

    @Test
    @DisplayName("POST of a type whose storage is scheduled for deletion answers 409")
    void postRejectsTypeOfPendingStorage() {
      DataSink pending =
          storage(
              DataSinkType.FROST,
              s -> {
                s.setProvisioned(true);
                s.markPendingUnprovision();
              });

      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(
              getEndpointPath(), HttpMethod.POST, createAuthHeaders(), inputOf(DataSinkType.FROST));

      assertRejected(response, HttpStatus.CONFLICT, UNIQUE_CONSTRAINT_URN);
      assertThat(response.getBody().getDetail()).contains("scheduled for deletion");
      assertThat(dataSinkRepository.findByDataSetId(testDataSetId))
          .extracting(DataSink::getId)
          .containsExactly(pending.getId());
    }
  }

  @Nested
  @DisplayName("Delete DataSink Tests")
  class DeleteDataSinkTests {

    @Test
    @DisplayName("DELETE removes an unlinked unprovisioned storage and its definition")
    void deleteRemovesUnprovisionedStorage() {
      UUID id = createTestEntity();
      String configurationUrn = dataSinkRepository.findById(id).orElseThrow().getConfigurationUrn();

      ResponseEntity<Void> response = performDelete(id);

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
      assertThat(dataSinkRepository.findById(id)).isEmpty();
      assertThat(modelRegistryGateway.fetchPayload(configurationUrn)).isEmpty();
      assertThat(performGetById(id).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("DELETE removes an unprovisioned POSTGIS storage with its tables and Layers")
    void deleteRemovesPostgisStorageWithTablesAndLayers() {
      DataSink sink = storage(DataSinkType.POSTGIS, s -> {});
      DataSinkTable table = portalData.table(sink, "roads", element("Road"));
      UUID layerId = portalData.layer(testDataSet(), table).getId();

      ResponseEntity<Void> response = performDelete(sink.getId());

      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
      assertThat(dataSinkRepository.findById(sink.getId())).isEmpty();
      assertThat(dataSinkTableRepository.findById(table.getId())).isEmpty();
      assertThat(layerRepository.findById(layerId)).isEmpty();
    }

    @Test
    @DisplayName("DELETE of a storage a Pipeline links answers 409 and keeps it")
    void deleteRejectsLinkedStorage() {
      Pipeline pipeline = pipelineRepository.findById(testPipeline()).orElseThrow();
      DataSink sink = portalData.dataSink(testDataSet(), pipeline);

      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(
              getEndpointPath() + "/" + sink.getId() + "?confirmDataLoss=true",
              HttpMethod.DELETE,
              createAuthHeaders(),
              null);

      assertRejected(response, HttpStatus.CONFLICT, RESOURCE_IN_USE_URN);
      assertThat(dataSinkRepository.findById(sink.getId()))
          .get()
          .satisfies(stored -> assertThat(stored.getState()).isEqualTo(DataSinkState.ACTIVE));
    }

    /** A draft dataset holds a provisioned storage after an unrelease. */
    @Test
    @DisplayName("DELETE of a provisioned storage needs confirmation and schedules it for deletion")
    void deleteOfProvisionedStorageSchedulesIt() {
      UUID id = createTestEntity();
      DataSink sink = dataSinkRepository.findById(id).orElseThrow();
      sink.setProvisioned(true);
      dataSinkRepository.save(sink);

      ResponseEntity<ProblemDetail> unconfirmed =
          exchangeForProblem(
              getEndpointPath() + "/" + id, HttpMethod.DELETE, createAuthHeaders(), null);
      assertRejected(unconfirmed, HttpStatus.CONFLICT, "urn:civitas:error:REMOVAL_NOT_CONFIRMED");
      assertThat(dataSinkRepository.findById(id).orElseThrow().getState())
          .isEqualTo(DataSinkState.ACTIVE);

      ResponseEntity<Void> confirmed =
          send(
              getEndpointPath() + "/" + id + "?confirmDataLoss=true",
              HttpMethod.DELETE,
              new HttpEntity<>(createAuthHeaders()),
              Void.class);

      assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
      assertThat(dataSinkRepository.findById(id).orElseThrow().getState())
          .isEqualTo(DataSinkState.PENDING_UNPROVISION);
      assertThat(modelRegistryGateway.fetchPayload(sink.getConfigurationUrn())).isEmpty();
      ResponseEntity<DataSinkOutputDTO> read = performGetById(id);
      assertThat(read.getStatusCode()).isEqualTo(HttpStatus.OK);
      assertThat(read.getBody().getStatus()).isEqualTo(DataSinkStatus.SCHEDULED_FOR_DELETION);
    }

    @Test
    @DisplayName("DELETE of a storage scheduled for deletion answers 409")
    void deleteRejectsPendingStorage() {
      DataSink pending =
          storage(
              DataSinkType.FROST,
              s -> {
                s.setProvisioned(true);
                s.markPendingUnprovision();
              });

      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(
              getEndpointPath() + "/" + pending.getId() + "?confirmDataLoss=true",
              HttpMethod.DELETE,
              createAuthHeaders(),
              null);

      assertRejected(response, HttpStatus.CONFLICT, RESOURCE_IN_USE_URN);
      assertThat(dataSinkRepository.findById(pending.getId())).isPresent();
    }
  }

  @Nested
  @DisplayName("Parent DataSet Mutation Guard")
  class MutationGuardTests {

    private static final String NOT_EDITABLE_URN = "urn:civitas:error:DATASET_NOT_EDITABLE";
    private static final String SAGA_IN_FLIGHT_URN = "urn:civitas:error:SAGA_IN_FLIGHT";

    private void setParentStatus(DataSetStatus status) {
      DataSet dataSet = testDataSet();
      dataSet.setDataSetStatus(status);
      dataSetRepository.save(dataSet);
    }

    private void setParentPendingSaga(PendingSagaType pendingSagaType) {
      DataSet dataSet = testDataSet();
      dataSet.setPendingSagaType(pendingSagaType);
      dataSetRepository.save(dataSet);
    }

    @ParameterizedTest
    @EnumSource(value = DataSetStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "DRAFT")
    @DisplayName("POST is rejected when the parent dataset is not DRAFT")
    void createRejectedWhenParentNotDraft(DataSetStatus status) {
      DataSinkInputDTO input = createValidInput();
      setParentStatus(status);

      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(getEndpointPath(), HttpMethod.POST, createAuthHeaders(), input);

      assertRejected(response, HttpStatus.BAD_REQUEST, NOT_EDITABLE_URN);
      assertThat(dataSinkRepository.findByDataSetId(testDataSetId)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = DataSetStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "DRAFT")
    @DisplayName("DELETE is rejected when the parent dataset is not DRAFT")
    void deleteRejectedWhenParentNotDraft(DataSetStatus status) {
      UUID sinkId = createTestEntity();
      setParentStatus(status);

      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(
              getEndpointPath() + "/" + sinkId, HttpMethod.DELETE, createAuthHeaders(), null);

      assertRejected(response, HttpStatus.BAD_REQUEST, NOT_EDITABLE_URN);
      assertThat(dataSinkRepository.findById(sinkId)).isPresent();
    }

    @Test
    @DisplayName("POST is rejected with 409 while a saga is in flight on a DRAFT dataset")
    void createRejectedWhileSagaInFlight() {
      DataSinkInputDTO input = createValidInput();
      setParentPendingSaga(PendingSagaType.UNRELEASE);

      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(getEndpointPath(), HttpMethod.POST, createAuthHeaders(), input);

      assertSagaRejected(response);
      assertThat(dataSinkRepository.findByDataSetId(testDataSetId)).isEmpty();
    }

    @Test
    @DisplayName("DELETE is rejected with 409 while a saga is in flight on a DRAFT dataset")
    void deleteRejectedWhileSagaInFlight() {
      UUID sinkId = createTestEntity();
      setParentPendingSaga(PendingSagaType.UNRELEASE);

      ResponseEntity<ProblemDetail> response =
          exchangeForProblem(
              getEndpointPath() + "/" + sinkId, HttpMethod.DELETE, createAuthHeaders(), null);

      assertSagaRejected(response);
      assertThat(dataSinkRepository.findById(sinkId))
          .as("Entity survives the rejected delete")
          .isPresent();
    }

    private void assertSagaRejected(ResponseEntity<ProblemDetail> response) {
      assertRejected(response, HttpStatus.CONFLICT, SAGA_IN_FLIGHT_URN);
      assertThat(response.getBody().getProperties())
          .containsEntry("pendingSagaType", PendingSagaType.UNRELEASE.name());
    }
  }
}
