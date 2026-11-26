package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.portal.configuration.NgsiLdProperties;
import de.civitascore.portal.mapper.DataSinkMapper;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.PayloadKind;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.security.ScopeAccessAuthorizer;
import de.civitascore.portal.service.removal.DataSinkRemovalService;
import de.civitascore.portal.service.removal.RemovalNotConfirmedException;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

@ExtendWith(MockitoExtension.class)
class DataSinkServiceTest {

  @Mock private DataSinkRepository dataSinkRepository;
  @Mock private DataSinkMapper dataSinkMapper;
  @Mock private DataSetRepository dataSetRepository;
  @Mock private DataStructureVersionRepository dataStructureVersionRepository;
  @Mock private DataSinkRemovalService dataSinkRemovalService;
  @Mock private ModelRegistryGateway modelRegistryGateway;
  @Mock private ScopeAccessAuthorizer scopeAccessAuthorizer;

  @Mock private DataSetMutationGuard dataSetMutationGuard;

  @Mock private NgsiLdProperties ngsiLdProperties;

  private DataSinkService dataSinkService;

  private static final String STORED_LOGICAL_URN =
      "urn:core:platform:civitas:datasink:common:00000000-0000-4000-8000-000000000013";
  private static final String STORED_VERSIONED_URN = STORED_LOGICAL_URN + ":1.0.0";
  private static final UUID STRUCTURE_ID = UUID.fromString("5cf6e9e7-fa0d-877a-bda7-df0cc339e439");
  private static final String ELEMENT_URN =
      "urn:core:platform:civitas:element:common:" + STRUCTURE_ID + ":1.0.0";
  private static final String OTHER_VERSION_URN =
      "urn:core:platform:civitas:element:common:" + STRUCTURE_ID + ":1.1.0";

  @BeforeEach
  void createService() {
    dataSinkService =
        new DataSinkService(
            dataSinkRepository,
            dataSinkMapper,
            dataSetRepository,
            dataStructureVersionRepository,
            modelRegistryGateway,
            scopeAccessAuthorizer,
            dataSetMutationGuard,
            ngsiLdProperties,
            dataSinkRemovalService,
            new DataSinkTableNames(modelRegistryGateway));
  }

  @BeforeEach
  void stubPayloadStore() {
    // Storing a configuration returns the registry-assigned pin. Lenient so tests that never
    // store one (validation-failure paths, FROST) don't trip strict stubbing.
    lenient()
        .when(modelRegistryGateway.storePayload(any(), any(), any(), any(), any(), any()))
        .thenReturn(
            new ModelRegistryGateway.ModelPin(STORED_LOGICAL_URN, STORED_VERSIONED_URN, "1.0.0"));
    // The element soft reference resolves to an existing model by default; individual "not
    // found" tests override this with an empty Optional. Lenient so tests that never reference
    // an element (unknown-key / missing-element failure paths) don't trip strict stubbing.
    lenient()
        .when(modelRegistryGateway.fetchModel(ELEMENT_URN))
        .thenReturn(Optional.of(new ModelRegistryGateway.RegistryDocument(Map.of(), null)));
    // The element's owning DataStructure resolves (and the caller is authorized) by default;
    // authorization-failure tests override this. Lenient so element-free paths (FROST empty,
    // validation failures) don't trip strict stubbing. authorizeReferences is a void no-op on the
    // mock, which is the authorized outcome.
    lenient()
        .when(modelRegistryGateway.modelIdOf(ELEMENT_URN))
        .thenReturn(Optional.of(STRUCTURE_ID));
    lenient()
        .when(dataStructureVersionRepository.existsByDataStructure_Id(STRUCTURE_ID))
        .thenReturn(true);
  }

  private DataSet dataSet(UUID id) {
    DataSet ds = new DataSet();
    ds.setId(id);
    ds.setName("ds");
    return ds;
  }

  @Nested
  @DisplayName("postConvertToEntity()")
  class PostConvertToEntity {

    @Test
    @DisplayName("Should resolve dataSet from input and set it on the entity")
    void shouldResolveDataSet() {
      UUID dataSetId = UUID.randomUUID();
      DataSet dataSet = dataSet(dataSetId);

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.FROST);
      input.setConfiguration(Map.of());

      DataSink entity = new DataSink();

      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSink result = dataSinkService.create(input);

      assertThat(result.getDataSet()).isSameAs(dataSet);
      assertThat(result.getPipelines()).isEmpty();
    }

    @Test
    @DisplayName("Should throw ResourceNotFoundException when dataSet is not found")
    void shouldThrowWhenDataSetNotFound() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.FROST);
      input.setConfiguration(Map.of());

      DataSink entity = new DataSink();
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(ResourceNotFoundException.class);
    }
  }

  @Nested
  @DisplayName("Configuration storage in the model registry (stage 4)")
  class ConfigurationStorage {

    @Test
    @DisplayName("POSTGIS create stores the configuration under the sink's id and mirrors the pin")
    void postgisCreateStoresConfigurationAndMirrorsPin() {
      UUID dataSetId = UUID.randomUUID();
      UUID sinkId = UUID.randomUUID();
      Map<String, Object> configuration =
          Map.of("tableName", "sensor_readings", "element", ELEMENT_URN);

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.POSTGIS);
      input.setConfiguration(configuration);

      DataSink entity = new DataSink();
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.save(any()))
          .thenAnswer(inv -> {
            DataSink saved = inv.getArgument(0);
            saved.setId(sinkId);
            return saved;
          });

      DataSink result = dataSinkService.create(input);

      // The element URN soft reference is preserved verbatim, and the host enriches the payload
      // with
      // connectionType (from the sink type). Model Forge owns self-description — it stamps $schema
      // +
      // id on write (EmbeddedModelForgeOperations.saveArtifact), so the host does NOT add them
      // here.
      // Map equality is order-independent.
      verify(modelRegistryGateway)
          .storePayload(
              eq(PayloadKind.DATA_SINK),
              eq(Optional.empty()),
              eq(sinkId),
              eq("sensor_readings"),
              eq(
                  Map.of(
                      "tableName", "sensor_readings",
                      "element", ELEMENT_URN,
                      "connectionType", "postgis")),
              isNull());
      assertThat(result.getConfigurationLogicalUrn()).isEqualTo(STORED_LOGICAL_URN);
      assertThat(result.getConfigurationUrn()).isEqualTo(STORED_VERSIONED_URN);
    }

    @Test
    @DisplayName("FROST create stores {connectionType:frost} and pins its configurationUrn")
    void frostCreatePinsConnectionType() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.FROST);
      input.setConfiguration(Map.of());

      DataSink entity = new DataSink();
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSink result = dataSinkService.create(input);

      // A FROST sink is a first-class CORE DataSink artifact whose only content is its stamped
      // connectionType (all a passthrough FROST sink needs), so it obtains a configurationUrn a
      // pipeline can reference by sinkRef. Model Forge stamps $schema + id on write.
      verify(modelRegistryGateway)
          .storePayload(
              eq(PayloadKind.DATA_SINK),
              eq(Optional.empty()),
              any(),
              any(),
              eq(Map.of("connectionType", "frost")),
              isNull());
      assertThat(result.getConfigurationLogicalUrn()).isEqualTo(STORED_LOGICAL_URN);
      assertThat(result.getConfigurationUrn()).isEqualTo(STORED_VERSIONED_URN);
    }

    @Test
    @DisplayName("A sink pending unprovision is not found")
    void pendingSinkIsNotFound() {
      UUID sinkId = UUID.randomUUID();
      DataSink sink = new DataSink();
      sink.setId(sinkId);
      sink.setDataSet(dataSet(UUID.randomUUID()));
      sink.markPendingUnprovision(null);
      when(dataSinkRepository.findByIdWithRelations(sinkId)).thenReturn(Optional.of(sink));

      assertThatThrownBy(() -> dataSinkService.deleteById(sinkId))
          .isInstanceOf(ResourceNotFoundException.class);
      assertThat(dataSinkService.findById(sinkId)).isEmpty();
      verify(dataSinkRemovalService, never()).apply(any());
    }
  }

  @Nested
  @DisplayName("Referenced DataStructure authorization")
  class ReferenceAuthorization {

    private DataSinkInputDTO postgisInput(UUID dataSetId) {
      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.POSTGIS);
      input.setConfiguration(Map.of("tableName", "sensor_readings", "element", ELEMENT_URN));
      return input;
    }

    @Test
    @DisplayName("POSTGIS create authorizes the structure whose id the element URN carries")
    void postgisCreateAuthorizesTheStructureTheElementNames() {
      UUID dataSetId = UUID.randomUUID();
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      dataSinkService.create(postgisInput(dataSetId));

      verify(scopeAccessAuthorizer)
          .authorizeReferences(ScopeType.DATASTRUCTURE, Set.of(STRUCTURE_ID));
    }

    @Test
    @DisplayName("POSTGIS create is denied when the caller is not authorized for the structure")
    void postgisCreateDeniedWhenUnauthorized() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = postgisInput(dataSetId);

      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      doThrow(new AccessDeniedException("denied"))
          .when(scopeAccessAuthorizer)
          .authorizeReferences(eq(ScopeType.DATASTRUCTURE), any());

      // The denial is masked as the same "not available" 400 that a missing structure yields, so
      // the 400-vs-403 difference cannot be used as an existence oracle over structure URNs.
      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Referenced DataStructure is not available");
      verify(dataSinkRepository, never()).save(any());
    }

    @Test
    @DisplayName("POSTGIS create is denied when the element resolves to no known DataStructure")
    void postgisCreateDeniedWhenStructureUnresolvable() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = postgisInput(dataSetId);

      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataStructureVersionRepository.existsByDataStructure_Id(STRUCTURE_ID)).thenReturn(false);

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Referenced DataStructure is not available");
      verify(dataSinkRepository, never()).save(any());
    }

    @Test
    @DisplayName("An unauthorized structure and an unknown one fail identically, field for field")
    void unauthorizedAndUnknownStructureAreIndistinguishable() {
      // Substring checks on each path separately would still pass if the two responses differed.
      // The property is that a caller cannot tell them apart, so the two are compared to each
      // other across every outward-visible field.
      InvalidInputException whenUnauthorized =
          captureFailure(() ->
              doThrow(new AccessDeniedException("denied"))
                  .when(scopeAccessAuthorizer)
                  .authorizeReferences(eq(ScopeType.DATASTRUCTURE), any()));

      InvalidInputException whenUnknown =
          captureFailure(() ->
              when(dataStructureVersionRepository.existsByDataStructure_Id(STRUCTURE_ID))
                  .thenReturn(false));

      assertThat(whenUnauthorized.getClass()).isEqualTo(whenUnknown.getClass());
      assertThat(whenUnauthorized.getMessage()).isEqualTo(whenUnknown.getMessage());
      assertThat(whenUnauthorized.getResourceType()).isEqualTo(whenUnknown.getResourceType());
      assertThat(whenUnauthorized.getResourceId()).isEqualTo(whenUnknown.getResourceId());
      assertThat(whenUnauthorized.getResourceInfo()).isEqualTo(whenUnknown.getResourceInfo());
      // The URN is what a probing caller would vary, so it must not be echoed back.
      assertThat(whenUnauthorized.getMessage()).doesNotContain(ELEMENT_URN);
    }

    @Test
    @DisplayName("An element missing from the registry fails like an unauthorized structure")
    void missingElementIsIndistinguishableFromUnauthorizedStructure() {
      InvalidInputException whenUnauthorized =
          captureFailure(() ->
              doThrow(new AccessDeniedException("denied"))
                  .when(scopeAccessAuthorizer)
                  .authorizeReferences(eq(ScopeType.DATASTRUCTURE), any()));

      InvalidInputException whenMissing =
          captureFailure(() ->
              when(modelRegistryGateway.fetchModel(ELEMENT_URN)).thenReturn(Optional.empty()));

      assertThat(whenMissing.getMessage()).isEqualTo(whenUnauthorized.getMessage());
      assertThat(whenMissing.getResourceId()).isEqualTo(whenUnauthorized.getResourceId());
      assertThat(whenMissing.getMessage()).doesNotContain(ELEMENT_URN);
    }

    // The config-adapter refuses an unpinned element only at deploy time, after the release.
    @ParameterizedTest
    @ValueSource(
        strings = {
          "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439",
          "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:latest"
        })
    @DisplayName("POSTGIS create is refused when the element is not pinned to a SemVer version")
    void postgisCreateRefusedWhenElementNotPinned(String unpinned) {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = postgisInput(dataSetId);
      input.setConfiguration(Map.of("tableName", "sensor_readings", "element", unpinned));
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("pinned to a version");
      verify(modelRegistryGateway, never()).fetchModel(any());
    }

    /** Runs a create whose only difference is {@code arrangeFailure}, and returns what it threw. */
    private InvalidInputException captureFailure(Runnable arrangeFailure) {
      reset(
          dataSinkMapper, dataSetRepository, dataStructureVersionRepository, scopeAccessAuthorizer);
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = postgisInput(dataSetId);
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      arrangeFailure.run();

      return catchThrowableOfType(InvalidInputException.class, () -> dataSinkService.create(input));
    }
  }

  @Nested
  @DisplayName("validateConfiguration() — FROST")
  class FrostValidation {

    @Test
    @DisplayName("Should throw InvalidInputException when FROST config carries an unknown key")
    void shouldThrowWhenFrostConfigHasUnknownKey() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.FROST);
      input.setConfiguration(Map.of("unexpected", "value"));

      DataSink entity = new DataSink();
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("Should accept a FROST config carrying a port")
    void shouldAcceptFrostConfigWithPort() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.FROST);
      // The port is what a modeller selects on the sink node, and the only way it reaches the
      // configuration is this endpoint.
      input.setConfiguration(Map.of("port", "Things"));

      DataSink entity = new DataSink();
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.save(any())).thenReturn(entity);

      assertThat(dataSinkService.create(input)).isSameAs(entity);
    }

    @Test
    @DisplayName("Should accept a FROST config carrying a port and an element")
    void shouldAcceptFrostConfigWithPortAndElement() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.FROST);
      input.setConfiguration(Map.of("port", "ThingTree", "element", ELEMENT_URN));

      DataSink entity = new DataSink();
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.save(any())).thenReturn(entity);

      assertThat(dataSinkService.create(input)).isSameAs(entity);
    }

    @Test
    @DisplayName("Should throw InvalidInputException for a port outside the closed set")
    void shouldThrowWhenFrostPortUnknown() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.FROST);
      input.setConfiguration(Map.of("port", "Everything"));

      DataSink entity = new DataSink();
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));

      // An unknown port must not pass through: the deploy engine writes it into a processor
      // property, where it would fail far from where it was entered.
      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("Everything");
    }

    @Test
    @DisplayName("Should accept a FROST config referencing an existing element")
    void shouldAcceptFrostConfigWithExistingElement() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.FROST);
      input.setConfiguration(Map.of("element", ELEMENT_URN));

      DataSink entity = new DataSink();
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.save(any())).thenReturn(entity);

      assertThat(dataSinkService.create(input)).isSameAs(entity);
    }

    @Test
    @DisplayName("Should throw InvalidInputException when the referenced element does not exist")
    void shouldThrowWhenFrostElementMissing() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.FROST);
      input.setConfiguration(Map.of("element", ELEMENT_URN));

      DataSink entity = new DataSink();
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(modelRegistryGateway.fetchModel(ELEMENT_URN)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class);
    }
  }

  @Nested
  @DisplayName("validateConfiguration() — POSTGIS")
  class PostgisValidation {

    private DataSinkInputDTO basePostgisInput(UUID dataSetId) {
      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.POSTGIS);
      return input;
    }

    private void stubDataSet(UUID dataSetId) {
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
    }

    @Test
    @DisplayName("Should throw InvalidInputException when tableName is not a String")
    void shouldThrowWhenTableNameIsNotAString() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = basePostgisInput(dataSetId);
      input.setConfiguration(Map.of("tableName", 42, "element", ELEMENT_URN));

      stubDataSet(dataSetId);

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("Should throw InvalidInputException when tableName is blank")
    void shouldThrowWhenTableNameBlank() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = basePostgisInput(dataSetId);
      input.setConfiguration(Map.of("tableName", "  ", "element", ELEMENT_URN));

      stubDataSet(dataSetId);

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("Should throw InvalidInputException when element is missing")
    void shouldThrowWhenElementMissing() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = basePostgisInput(dataSetId);
      input.setConfiguration(Map.of("tableName", "sensor_readings"));

      stubDataSet(dataSetId);

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("Should throw InvalidInputException when the referenced element is not found")
    void shouldThrowWhenElementNotFound() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = basePostgisInput(dataSetId);
      input.setConfiguration(Map.of("tableName", "sensor_readings", "element", ELEMENT_URN));

      stubDataSet(dataSetId);
      when(modelRegistryGateway.fetchModel(ELEMENT_URN)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class);
    }
  }

  @Nested
  @DisplayName("POSTGIS tableName uniqueness within the dataset")
  class PostgisTableNameUniqueness {

    /** Registry documents by pin, so a sink factory can be used inside a stubbed return value. */
    private final Map<String, Map<String, Object>> storedDocuments = new HashMap<>();

    @BeforeEach
    void stubRegistryReads() {
      lenient().when(ngsiLdProperties.enabled()).thenReturn(true);
      lenient()
          .when(modelRegistryGateway.fetchPayload(any()))
          .thenAnswer(inv ->
              Optional.ofNullable(storedDocuments.get(inv.<String>getArgument(0)))
                  .map(doc -> new ModelRegistryGateway.RegistryDocument(doc, null)));
    }

    /**
     * A stored sink as the guard sees it: the table name is reachable only through the sink's
     * configuration pin, so each sibling gets its own pin and stored document.
     */
    private DataSink storedSink(UUID id, UUID dataSetId, DataSinkType type, String tableName) {
      DataSink sink = new DataSink();
      sink.setId(id);
      sink.setDataSet(dataSet(dataSetId));
      sink.setDataSinkType(type);
      String urn = "urn:core:platform:civitas:datasink:common:" + id + ":1.0.0";
      sink.setConfigurationUrn(urn);
      storedDocuments.put(urn, Map.of("tableName", tableName));
      return sink;
    }

    private DataSink postgisSink(UUID id, UUID dataSetId, String tableName) {
      return storedSink(id, dataSetId, DataSinkType.POSTGIS, tableName);
    }

    /** The document the guard reads back for the sink currently being created or updated. */
    private void stubStoredConfiguration(Map<String, Object> configuration) {
      storedDocuments.put(STORED_VERSIONED_URN, configuration);
    }

    private DataSinkInputDTO postgisInput(UUID dataSetId, String tableName) {
      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(DataSinkType.POSTGIS);
      input.setConfiguration(new HashMap<>(Map.of("tableName", tableName, "element", ELEMENT_URN)));
      return input;
    }

    private void stubCreate(UUID dataSetId, DataSinkInputDTO input) {
      DataSink entity = new DataSink();
      entity.setDataSinkType(DataSinkType.POSTGIS);
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      lenient()
          .when(dataSinkRepository.save(entity))
          .thenAnswer(call -> {
            entity.setId(UUID.randomUUID());
            return entity;
          });
      stubStoredConfiguration(input.getConfiguration());
    }

    @Test
    @DisplayName("Should reject a tableName already used by a sibling sink of the same dataset")
    void shouldRejectDuplicateTableName() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = postgisInput(dataSetId, "messwerte");
      stubCreate(dataSetId, input);
      when(dataSinkRepository.findByDataSetId(dataSetId))
          .thenReturn(List.of(postgisSink(UUID.randomUUID(), dataSetId, "messwerte")));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("messwerte")
          .hasMessageContaining("Another POSTGIS DataSink");
    }

    @Test
    @DisplayName("Should name the next release when a removed sibling still holds the tableName")
    void shouldExplainATableNameHeldByARemovedSink() {
      UUID dataSetId = UUID.randomUUID();
      DataSink removed = postgisSink(UUID.randomUUID(), dataSetId, "messwerte");
      removed.markPendingUnprovision("messwerte");

      DataSinkInputDTO input = postgisInput(dataSetId, "messwerte");
      stubCreate(dataSetId, input);
      when(dataSinkRepository.findByDataSetId(dataSetId)).thenReturn(List.of(removed));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("A removed POSTGIS DataSink")
          .hasMessageContaining("until the next release");
    }

    @Test
    @DisplayName("Should reject a tableName differing from a sibling only in case")
    void shouldRejectCaseOnlyDifference() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = postgisInput(dataSetId, "MESSWERTE");
      stubCreate(dataSetId, input);
      when(dataSinkRepository.findByDataSetId(dataSetId))
          .thenReturn(List.of(postgisSink(UUID.randomUUID(), dataSetId, "messwerte")));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(UniqueConstraintViolationException.class);
    }

    @Test
    @DisplayName("Should accept a tableName only used by a FROST sibling's unrelated configuration")
    void shouldIgnoreFrostSiblings() {
      UUID dataSetId = UUID.randomUUID();

      DataSink frostSibling =
          storedSink(UUID.randomUUID(), dataSetId, DataSinkType.FROST, "messwerte");

      DataSinkInputDTO input = postgisInput(dataSetId, "messwerte");
      stubCreate(dataSetId, input);
      when(dataSinkRepository.findByDataSetId(dataSetId)).thenReturn(List.of(frostSibling));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      assertThat(dataSinkService.create(input)).isNotNull();
    }

    @Test
    @DisplayName("Should accept a distinct tableName alongside a sibling sink")
    void shouldAcceptDistinctTableName() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = postgisInput(dataSetId, "andere_tabelle");
      stubCreate(dataSetId, input);
      when(dataSinkRepository.findByDataSetId(dataSetId))
          .thenReturn(List.of(postgisSink(UUID.randomUUID(), dataSetId, "messwerte")));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      assertThat(dataSinkService.create(input)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "  messwerte  ",
          "mess werte",
          "1messwerte",
          "mess-werte",
          "messwerte;",
          "Meßwerte",
          "mess\"werte",
          "mess.werte",
          "1"
        })
    @DisplayName("Should reject a tableName that is not a plain unquoted identifier")
    void shouldRejectNonIdentifierTableName(String tableName) {
      assertThatThrownBy(() -> createWithTableName(tableName))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("letters, digits and underscores");
    }

    @Test
    @DisplayName("Should reject a tableName longer than a PostgreSQL identifier")
    void shouldRejectOverlongTableName() {
      assertThatThrownBy(() -> createWithTableName("t".repeat(64)))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("at most 63");
    }

    @Test
    @DisplayName("Should accept a tableName at the maximum identifier length")
    void shouldAcceptTableNameAtMaximumLength() {
      UUID dataSetId = UUID.randomUUID();

      DataSinkInputDTO input = postgisInput(dataSetId, "t".repeat(63));
      stubCreate(dataSetId, input);
      when(dataSinkRepository.findByDataSetId(dataSetId)).thenReturn(List.of());
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      assertThat(dataSinkService.create(input)).isNotNull();
    }

    private void createWithTableName(String tableName) {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = postgisInput(dataSetId, tableName);
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      dataSinkService.create(input);
    }

    /** Without the id comparison every PATCH of a POSTGIS sink would collide with itself. */
    @Test
    @DisplayName("Should not treat the updated sink itself as a conflicting sibling")
    void shouldExcludeItselfOnUpdate() {
      UUID dataSetId = UUID.randomUUID();
      UUID sinkId = UUID.randomUUID();

      DataSink existing = postgisSink(sinkId, dataSetId, "messwerte");
      DataSinkInputDTO input = postgisInput(dataSetId, "messwerte");
      stubStoredConfiguration(input.getConfiguration());

      when(dataSinkRepository.findByIdWithRelations(sinkId)).thenReturn(Optional.of(existing));
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.findByDataSetId(dataSetId))
          .thenReturn(List.of(postgisSink(sinkId, dataSetId, "messwerte")));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      assertThat(dataSinkService.update(sinkId, input)).isNotNull();
    }

    /**
     * Self-exclusion and duplicate detection share one stream, so broadening the identity check
     * would disable uniqueness for every update while the self-exclusion test stays green.
     */
    @Test
    @DisplayName("Should reject renaming a sink onto a sibling's tableName")
    void shouldRejectDuplicateTableNameOnUpdate() {
      UUID dataSetId = UUID.randomUUID();
      UUID sinkId = UUID.randomUUID();
      UUID siblingId = UUID.randomUUID();

      DataSink existing = postgisSink(sinkId, dataSetId, "andere_tabelle");
      DataSinkInputDTO input = postgisInput(dataSetId, "messwerte");
      stubStoredConfiguration(input.getConfiguration());

      when(dataSinkRepository.findByIdWithRelations(sinkId)).thenReturn(Optional.of(existing));
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.findByDataSetId(dataSetId))
          .thenReturn(
              List.of(
                  postgisSink(sinkId, dataSetId, "andere_tabelle"),
                  postgisSink(siblingId, dataSetId, "messwerte")));

      assertThatThrownBy(() -> dataSinkService.update(sinkId, input))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("messwerte");
    }

    /**
     * An update carries the stored tableName forward, so a sink that already collides is rejected
     * by a request that never mentioned the name. A create-shaped message would send the caller
     * looking for the fault in their request body.
     */
    @Test
    @DisplayName("Should name the stored tableName as the conflict when an update changed nothing")
    void shouldAttributeTheConflictToTheStoredNameOnUpdate() {
      UUID dataSetId = UUID.randomUUID();
      UUID sinkId = UUID.randomUUID();
      UUID siblingId = UUID.randomUUID();

      DataSink existing = postgisSink(sinkId, dataSetId, "messwerte");
      DataSinkInputDTO input = postgisInput(dataSetId, "messwerte");
      stubStoredConfiguration(input.getConfiguration());

      when(dataSinkRepository.findByIdWithRelations(sinkId)).thenReturn(Optional.of(existing));
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.findByDataSetId(dataSetId))
          .thenReturn(
              List.of(
                  postgisSink(sinkId, dataSetId, "messwerte"),
                  postgisSink(siblingId, dataSetId, "messwerte")));

      assertThatThrownBy(() -> dataSinkService.update(sinkId, input))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("rename it");
    }
  }

  @Nested
  @DisplayName("storage change of a provisioned sink on update")
  class DataLossConfirmation {

    private DataSink existingPostgisSink(boolean provisioned) {
      DataSet ds = dataSet(UUID.randomUUID());
      ds.setProvisioned(true);
      DataSink sink = new DataSink();
      sink.setId(UUID.randomUUID());
      sink.setDataSet(ds);
      sink.setDataSinkType(DataSinkType.POSTGIS);
      sink.setProvisioned(provisioned);
      sink.setConfigurationUrn(STORED_VERSIONED_URN);
      lenient()
          .when(modelRegistryGateway.fetchPayload(STORED_VERSIONED_URN))
          .thenReturn(
              Optional.of(
                  new ModelRegistryGateway.RegistryDocument(
                      Map.of("tableName", "old_table", "element", "v1"), null)));
      return sink;
    }

    private DataSinkInputDTO updateInput(
        String tableName, String element, boolean confirmDataLoss) {
      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSinkType(DataSinkType.POSTGIS);
      input.setConfiguration(Map.of("tableName", tableName, "element", element));
      input.setConfirmDataLoss(confirmDataLoss);
      return input;
    }

    private DataSink existingFrostSink(boolean provisioned, String element) {
      DataSet ds = dataSet(UUID.randomUUID());
      ds.setProvisioned(true);
      DataSink sink = new DataSink();
      sink.setId(UUID.randomUUID());
      sink.setDataSet(ds);
      sink.setDataSinkType(DataSinkType.FROST);
      sink.setProvisioned(provisioned);
      sink.setConfigurationUrn(STORED_VERSIONED_URN);
      lenient()
          .when(modelRegistryGateway.fetchPayload(STORED_VERSIONED_URN))
          .thenReturn(
              Optional.of(
                  new ModelRegistryGateway.RegistryDocument(Map.of("element", element), null)));
      return sink;
    }

    @Test
    @DisplayName("rejects a FROST element change on a provisioned sink")
    void rejectsFrostVersionChangeWithoutConfirmation() {
      DataSink sink = existingFrostSink(true, "v1");
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSinkType(DataSinkType.FROST);
      input.setConfiguration(Map.of("element", "v2"));
      input.setConfirmDataLoss(false);

      assertThatThrownBy(() -> dataSinkService.update(sink.getId(), input))
          .isInstanceOfSatisfying(
              RemovalNotConfirmedException.class,
              e ->
                  assertThat(e.getRemoval().dataSinks())
                      .singleElement()
                      .satisfies(removed -> assertThat(removed.id()).isEqualTo(sink.getId())));
    }

    @ParameterizedTest(name = "confirmDataLoss={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("refuses a table change on a provisioned POSTGIS sink, confirmed or not")
    void refusesPostgisTableChange(boolean confirmDataLoss) {
      DataSink sink = existingPostgisSink(true);
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));

      DataSinkInputDTO input = updateInput("new_table", "v1", confirmDataLoss);

      assertThatThrownBy(() -> dataSinkService.update(sink.getId(), input))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("provisioned")
          .hasMessageNotContaining("confirmDataLoss");
    }

    @Test
    @DisplayName("refuses a data structure change on a provisioned POSTGIS sink")
    void refusesPostgisElementChange() {
      DataSink sink = existingPostgisSink(true);
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));

      DataSinkInputDTO input = updateInput("old_table", "v2", true);

      assertThatThrownBy(() -> dataSinkService.update(sink.getId(), input))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("provisioned");
    }

    // The "allows" cases assert only that the data-loss GUARD does not reject: update() continues
    // past preProcessUpdateInput into the mapper/postConvertToEntity stage, which fails on the
    // mocked collaborators for unrelated reasons — that later failure must never be the
    // confirmDataLoss 409.

    /** The FROST adapter keeps no per-sink table, so the confirmed change stays possible. */
    @Test
    @DisplayName("does not raise the guard for a confirmed FROST element change")
    void allowsFrostElementChangeWhenConfirmed() {
      DataSink sink = existingFrostSink(true, "v1");
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));

      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSinkType(DataSinkType.FROST);
      input.setConfiguration(Map.of("element", "v2"));
      input.setConfirmDataLoss(true);

      assertThatThrownBy(() -> dataSinkService.update(sink.getId(), input))
          .isNotInstanceOfAny(ResourceInUseException.class, RemovalNotConfirmedException.class);
    }

    /**
     * The dataset-level flag is set, so a guard that still read it would ask for a sink added in
     * DRAFT after the release, which has no table yet.
     */
    @Test
    @DisplayName("does not raise the data-loss guard on a never-provisioned sink")
    void allowsDestructiveChangeWhenNotProvisioned() {
      DataSink sink = existingPostgisSink(false);
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));

      DataSinkInputDTO input = updateInput("new_table", "v1", false);

      assertThatThrownBy(() -> dataSinkService.update(sink.getId(), input))
          .isNotInstanceOfAny(ResourceInUseException.class, RemovalNotConfirmedException.class);
    }

    @Test
    @DisplayName("does not raise the data-loss guard for a non-destructive change")
    void allowsNonDestructiveChange() {
      DataSink sink = existingPostgisSink(true);
      when(dataSinkRepository.findByIdWithRelations(sink.getId())).thenReturn(Optional.of(sink));

      // Same tableName and version → no data loss.
      DataSinkInputDTO input = updateInput("old_table", "v1", false);

      assertThatThrownBy(() -> dataSinkService.update(sink.getId(), input))
          .isNotInstanceOfAny(ResourceInUseException.class, RemovalNotConfirmedException.class);
    }
  }

  @Nested
  @DisplayName("validateConfiguration() — NGSI_LD")
  class NgsiLdValidation {

    private final Map<String, Map<String, Object>> storedDocuments = new HashMap<>();

    @BeforeEach
    void stubRegistryReads() {
      lenient().when(ngsiLdProperties.enabled()).thenReturn(true);
      lenient()
          .when(modelRegistryGateway.fetchPayload(any()))
          .thenAnswer(inv ->
              Optional.ofNullable(storedDocuments.get(inv.<String>getArgument(0)))
                  .map(doc -> new ModelRegistryGateway.RegistryDocument(doc, null)));
    }

    private DataSinkInputDTO input(
        UUID dataSetId, DataSinkType type, Map<String, Object> configuration) {
      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSetId(dataSetId);
      input.setDataSinkType(type);
      input.setConfiguration(new HashMap<>(configuration));
      return input;
    }

    private DataSinkInputDTO ngsiLdInput(UUID dataSetId, String entityType) {
      return input(
          dataSetId,
          DataSinkType.NGSI_LD,
          Map.of("element", ELEMENT_URN, "entityType", entityType));
    }

    /** Stubs a create of the given input; the stored document is the input's configuration. */
    private void stubCreate(UUID dataSetId, DataSinkInputDTO input) {
      DataSink entity = new DataSink();
      entity.setDataSinkType(input.getDataSinkType());
      when(dataSinkMapper.toEntity(any())).thenReturn(entity);
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      lenient()
          .when(dataSinkRepository.save(entity))
          .thenAnswer(call -> {
            entity.setId(UUID.randomUUID());
            return entity;
          });
      storedDocuments.put(STORED_VERSIONED_URN, input.getConfiguration());
    }

    private DataSink storedSink(UUID dataSetId, DataSinkType type, String entityType) {
      return storedSink(dataSetId, type, entityType, ELEMENT_URN);
    }

    /** A stored sink whose configuration names the entity type and the Data structure version. */
    private DataSink storedSink(
        UUID dataSetId, DataSinkType type, String entityType, String element) {
      DataSink sink = new DataSink();
      sink.setId(UUID.randomUUID());
      sink.setDataSet(dataSet(dataSetId));
      sink.setDataSinkType(type);
      String urn = "urn:core:platform:civitas:datasink:common:" + sink.getId() + ":1.0.0";
      sink.setConfigurationUrn(urn);
      storedDocuments.put(urn, Map.of("entityType", entityType, "element", element));
      return sink;
    }

    @Test
    @DisplayName("Should reject a new NGSI_LD sink when NGSI-LD is off")
    void shouldRejectNgsiLdSinkWhenDisabled() {
      when(ngsiLdProperties.enabled()).thenReturn(false);
      DataSinkInputDTO input = ngsiLdInput(UUID.randomUUID(), "WeatherObserved");

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("NGSI-LD is not enabled");
      verify(dataSinkRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should create a new NGSI_LD sink when NGSI-LD is on")
    void shouldCreateNgsiLdSinkWhenEnabled() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");
      stubCreate(dataSetId, input);

      assertThat(dataSinkService.create(input)).isNotNull();
    }

    @Test
    @DisplayName("Should create a POSTGIS sink also when NGSI-LD is off")
    void shouldNotGateOtherSinkTypes() {
      lenient().when(ngsiLdProperties.enabled()).thenReturn(false);
      DataSinkInputDTO input = new DataSinkInputDTO();
      input.setDataSinkType(DataSinkType.POSTGIS);

      assertThat(dataSinkService.preProcessCreateInput(input)).isSameAs(input);
    }

    @Test
    @DisplayName("Should store a valid NGSI_LD configuration with its connectionType")
    void shouldStoreValidConfiguration() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input =
          input(
              dataSetId,
              DataSinkType.NGSI_LD,
              Map.of("element", ELEMENT_URN, "entityType", "WeatherObserved"));
      stubCreate(dataSetId, input);
      when(dataSinkRepository.findByDataSetIdAndState(dataSetId, DataSinkState.ACTIVE))
          .thenReturn(List.of());

      dataSinkService.create(input);

      verify(modelRegistryGateway)
          .storePayload(
              eq(PayloadKind.DATA_SINK),
              any(),
              any(),
              any(),
              eq(
                  Map.of(
                      "element",
                      ELEMENT_URN,
                      "entityType",
                      "WeatherObserved",
                      "connectionType",
                      "ngsi_ld")),
              isNull());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1Weather", "Weather-Observed", "Weather Observed", "Wetterä"})
    @DisplayName("Should reject an entityType outside the NGSI-LD term pattern")
    void shouldRejectInvalidEntityType(String entityType) {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = ngsiLdInput(dataSetId, entityType);
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("entityType");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Feature", "Property", "Subscription", "Point"})
    @DisplayName("Should reject an entityType that is a term of the NGSI-LD core context (W-4)")
    void shouldRejectCoreTermAsEntityType(String entityType) {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = ngsiLdInput(dataSetId, entityType);
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("core context");
    }

    @Test
    @DisplayName("Should reject an entityType longer than 63 characters")
    void shouldRejectOverlongEntityType() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = ngsiLdInput(dataSetId, "T" + "t".repeat(63));
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("entityType");
    }

    @Test
    @DisplayName("Should reject an NGSI_LD configuration without element")
    void shouldRejectMissingElement() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input =
          input(dataSetId, DataSinkType.NGSI_LD, Map.of("entityType", "WeatherObserved"));
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("element");
    }

    @Test
    @DisplayName("Should reject an element the caller may not use, like other sinks")
    void shouldRejectUnauthorizedElement() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      doThrow(new AccessDeniedException("denied"))
          .when(scopeAccessAuthorizer)
          .authorizeReferences(ScopeType.DATASTRUCTURE, Set.of(STRUCTURE_ID));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("not available");
    }

    @ParameterizedTest
    @MethodSource("allowlistValues")
    @DisplayName(
        "Should reject a notificationAllowlist in an NGSI_LD configuration: the named API has it"
            + " (R-49)")
    void shouldRejectNotificationAllowlistInConfiguration(Object allowlist) {
      UUID dataSetId = UUID.randomUUID();
      Map<String, Object> configuration = new HashMap<>();
      configuration.put("element", ELEMENT_URN);
      configuration.put("entityType", "WeatherObserved");
      configuration.put("notificationAllowlist", allowlist);
      DataSinkInputDTO input = input(dataSetId, DataSinkType.NGSI_LD, configuration);
      when(dataSinkMapper.toEntity(any())).thenReturn(new DataSink());
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("accept only the keys");
      verify(modelRegistryGateway, never()).storePayload(any(), any(), any(), any(), any(), any());
    }

    static java.util.stream.Stream<Object> allowlistValues() {
      return java.util.stream.Stream.of(List.of("https://partner.example.org/"), List.of());
    }

    @Test
    @DisplayName(
        "Should accept an entityType that another NGSI_LD sink of the dataset uses with the same"
            + " version (D5)")
    void shouldAcceptSameEntityTypeWithSameVersion() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");
      stubCreate(dataSetId, input);
      lenient()
          .when(dataSinkRepository.findByDataSetId(dataSetId))
          .thenReturn(List.of(storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved")));

      assertThat(dataSinkService.create(input)).isNotNull();
    }

    @Test
    @DisplayName(
        "Should reject an entityType that another NGSI_LD sink of the dataset uses with another"
            + " version (D6)")
    void shouldRejectSameEntityTypeWithOtherVersion() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");
      stubCreate(dataSetId, input);
      when(dataSinkRepository.findByDataSetIdAndState(dataSetId, DataSinkState.ACTIVE))
          .thenReturn(
              List.of(
                  storedSink(
                      dataSetId, DataSinkType.NGSI_LD, "WeatherObserved", OTHER_VERSION_URN)));

      assertThatThrownBy(() -> dataSinkService.create(input))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("WeatherObserved")
          .hasMessageContaining("same data structure version");
    }

    @Test
    @DisplayName(
        "Should reject a version change of one of two NGSI_LD sinks of one entityType (D6)")
    void shouldRejectVersionChangeOfOneOfTwoSinksOfOneType() {
      UUID dataSetId = UUID.randomUUID();
      DataSink existing = storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved");
      DataSink sibling = storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved");
      DataSinkInputDTO input =
          input(
              dataSetId,
              DataSinkType.NGSI_LD,
              Map.of("element", OTHER_VERSION_URN, "entityType", "WeatherObserved"));
      storedDocuments.put(STORED_VERSIONED_URN, input.getConfiguration());
      when(modelRegistryGateway.fetchModel(OTHER_VERSION_URN))
          .thenReturn(Optional.of(new ModelRegistryGateway.RegistryDocument(Map.of(), null)));
      when(modelRegistryGateway.modelIdOf(OTHER_VERSION_URN)).thenReturn(Optional.of(STRUCTURE_ID));
      when(dataSinkRepository.findByIdWithRelations(existing.getId()))
          .thenReturn(Optional.of(existing));
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.findByDataSetIdAndState(dataSetId, DataSinkState.ACTIVE))
          .thenReturn(List.of(existing, sibling));

      assertThatThrownBy(() -> dataSinkService.update(existing.getId(), input))
          .isInstanceOf(UniqueConstraintViolationException.class)
          .hasMessageContaining("same data structure version");
    }

    @Test
    @DisplayName("Should not compare an NGSI_LD sink with a POSTGIS sink of the same element (D6)")
    void shouldIgnoreOtherSinkTypesForTheVersionRule() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");
      stubCreate(dataSetId, input);
      lenient()
          .when(dataSinkRepository.findByDataSetId(dataSetId))
          .thenReturn(
              List.of(
                  storedSink(
                      dataSetId, DataSinkType.POSTGIS, "WeatherObserved", OTHER_VERSION_URN)));

      assertThat(dataSinkService.create(input)).isNotNull();
    }

    @Test
    @DisplayName("Should accept an entityType that no other NGSI_LD sink of the dataset uses")
    void shouldAcceptDistinctEntityType() {
      UUID dataSetId = UUID.randomUUID();
      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");
      stubCreate(dataSetId, input);
      when(dataSinkRepository.findByDataSetIdAndState(dataSetId, DataSinkState.ACTIVE))
          .thenReturn(List.of(storedSink(dataSetId, DataSinkType.NGSI_LD, "EVChargingStation")));

      assertThat(dataSinkService.create(input)).isNotNull();
    }

    @Test
    @DisplayName("Should not treat the updated NGSI_LD sink itself as a conflicting sibling")
    void shouldExcludeItselfOnUpdate() {
      UUID dataSetId = UUID.randomUUID();
      DataSink existing = storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved");
      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");
      storedDocuments.put(STORED_VERSIONED_URN, input.getConfiguration());

      when(dataSinkRepository.findByIdWithRelations(existing.getId()))
          .thenReturn(Optional.of(existing));
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.findByDataSetIdAndState(dataSetId, DataSinkState.ACTIVE))
          .thenReturn(List.of(existing));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      assertThat(dataSinkService.update(existing.getId(), input)).isNotNull();
    }

    @Test
    @DisplayName("Should require confirmDataLoss for an entityType change on a provisioned sink")
    void shouldRequireConfirmationForEntityTypeChange() {
      UUID dataSetId = UUID.randomUUID();
      DataSink existing = storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved");
      existing.setProvisioned(true);
      storedDocuments.put(
          existing.getConfigurationUrn(),
          Map.of("element", ELEMENT_URN, "entityType", "WeatherObserved"));
      when(dataSinkRepository.findByIdWithRelations(existing.getId()))
          .thenReturn(Optional.of(existing));

      DataSinkInputDTO input = ngsiLdInput(dataSetId, "TrafficFlowObserved");

      assertThatThrownBy(() -> dataSinkService.update(existing.getId(), input))
          .isInstanceOf(RemovalNotConfirmedException.class)
          .hasMessageContaining("confirmDataLoss");
    }

    @Test
    @DisplayName("Should accept an entityType change on a provisioned sink with confirmDataLoss")
    void shouldAcceptEntityTypeChangeWithConfirmation() {
      UUID dataSetId = UUID.randomUUID();
      DataSink existing = storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved");
      existing.setProvisioned(true);
      storedDocuments.put(
          existing.getConfigurationUrn(),
          Map.of("element", ELEMENT_URN, "entityType", "WeatherObserved"));
      when(dataSinkRepository.findByIdWithRelations(existing.getId()))
          .thenReturn(Optional.of(existing));
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.findByDataSetIdAndState(dataSetId, DataSinkState.ACTIVE))
          .thenReturn(List.of(existing));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSinkInputDTO input = ngsiLdInput(dataSetId, "TrafficFlowObserved");
      input.setConfirmDataLoss(true);
      storedDocuments.put(STORED_VERSIONED_URN, input.getConfiguration());

      assertThat(dataSinkService.update(existing.getId(), input)).isNotNull();
    }

    @Test
    @DisplayName(
        "Should say that the entities and subscriptions of the old type are deleted at the next"
            + " release")
    void shouldNameDeletedEntitiesForEntityTypeChange() {
      UUID dataSetId = UUID.randomUUID();
      DataSink existing = storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved");
      existing.setProvisioned(true);
      storedDocuments.put(
          existing.getConfigurationUrn(),
          Map.of("element", ELEMENT_URN, "entityType", "WeatherObserved"));
      when(dataSinkRepository.findByIdWithRelations(existing.getId()))
          .thenReturn(Optional.of(existing));

      DataSinkInputDTO input = ngsiLdInput(dataSetId, "TrafficFlowObserved");

      assertThatThrownBy(() -> dataSinkService.update(existing.getId(), input))
          .isInstanceOfSatisfying(
              RemovalNotConfirmedException.class,
              e ->
                  assertThat(e.getRemoval().dataSinks())
                      .singleElement()
                      .satisfies(removed -> assertThat(removed.id()).isEqualTo(existing.getId())))
          .hasMessageContaining(
              "entities and subscriptions of the old type are deleted at the next release")
          .hasMessageNotContaining("table");
    }

    @Test
    @DisplayName(
        "Should require confirmDataLoss when the element of a provisioned NGSI_LD sink changes")
    void shouldRequireConfirmationForElementChange() {
      UUID dataSetId = UUID.randomUUID();
      DataSink existing = storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved");
      existing.setProvisioned(true);
      storedDocuments.put(
          existing.getConfigurationUrn(),
          Map.of("element", ELEMENT_URN + "-old", "entityType", "WeatherObserved"));
      when(dataSinkRepository.findByIdWithRelations(existing.getId()))
          .thenReturn(Optional.of(existing));

      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");

      assertThatThrownBy(() -> dataSinkService.update(existing.getId(), input))
          .isInstanceOfSatisfying(
              RemovalNotConfirmedException.class,
              e -> assertThat(e.getRemoval().dataSinks()).isEmpty())
          .hasMessageContaining("subscriptions of the entity type are deleted at the next release")
          .hasMessageNotContaining("entities of the old type");
    }

    @Test
    @DisplayName(
        "Should accept an element change on a provisioned NGSI_LD sink with confirmDataLoss")
    void shouldAcceptElementChangeWithConfirmation() {
      UUID dataSetId = UUID.randomUUID();
      DataSink existing = storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved");
      existing.setProvisioned(true);
      storedDocuments.put(
          existing.getConfigurationUrn(),
          Map.of("element", ELEMENT_URN + "-old", "entityType", "WeatherObserved"));
      when(dataSinkRepository.findByIdWithRelations(existing.getId()))
          .thenReturn(Optional.of(existing));
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.findByDataSetIdAndState(dataSetId, DataSinkState.ACTIVE))
          .thenReturn(List.of(existing));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");
      input.setConfirmDataLoss(true);
      storedDocuments.put(STORED_VERSIONED_URN, input.getConfiguration());

      assertThat(dataSinkService.update(existing.getId(), input)).isNotNull();
    }

    @Test
    @DisplayName(
        "Should not require confirmDataLoss for an element change before the first release")
    void shouldAllowElementChangeOfUnprovisionedSink() {
      UUID dataSetId = UUID.randomUUID();
      DataSink existing = storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved");
      storedDocuments.put(
          existing.getConfigurationUrn(),
          Map.of("element", ELEMENT_URN + "-old", "entityType", "WeatherObserved"));
      when(dataSinkRepository.findByIdWithRelations(existing.getId()))
          .thenReturn(Optional.of(existing));
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.findByDataSetIdAndState(dataSetId, DataSinkState.ACTIVE))
          .thenReturn(List.of(existing));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");
      storedDocuments.put(STORED_VERSIONED_URN, input.getConfiguration());

      assertThat(dataSinkService.update(existing.getId(), input)).isNotNull();
    }

    @Test
    @DisplayName(
        "Should update a sink whose stored configuration still has the old allowlist (R-49)")
    void shouldUpdateSinkWithOldStoredAllowlist() {
      UUID dataSetId = UUID.randomUUID();
      DataSink existing = storedSink(dataSetId, DataSinkType.NGSI_LD, "WeatherObserved");
      existing.setProvisioned(true);
      storedDocuments.put(
          existing.getConfigurationUrn(),
          Map.of(
              "element",
              ELEMENT_URN,
              "entityType",
              "WeatherObserved",
              "notificationAllowlist",
              List.of("https://partner.example.org/")));
      when(dataSinkRepository.findByIdWithRelations(existing.getId()))
          .thenReturn(Optional.of(existing));
      when(dataSetRepository.findById(dataSetId)).thenReturn(Optional.of(dataSet(dataSetId)));
      when(dataSinkRepository.findByDataSetIdAndState(dataSetId, DataSinkState.ACTIVE))
          .thenReturn(List.of(existing));
      when(dataSinkRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataSinkInputDTO input = ngsiLdInput(dataSetId, "WeatherObserved");
      storedDocuments.put(STORED_VERSIONED_URN, input.getConfiguration());

      assertThat(dataSinkService.update(existing.getId(), input)).isNotNull();
    }
  }
}
