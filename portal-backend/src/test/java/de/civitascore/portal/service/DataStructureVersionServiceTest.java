package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import de.civitascore.portal.mapper.DataStructureVersionMapper;
import de.civitascore.portal.mapper.DataStructureVersionMapperImpl;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.input.DataStructureVersionCreateInputDTO;
import de.civitascore.portal.model.input.DataStructureVersionInputDTO;
import de.civitascore.portal.model.input.DataStructureVersionMetaInputDTO;
import de.civitascore.portal.model.input.DataStructureVersionNumberInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.VersionBump;
import de.civitascore.portal.repository.DataStructureRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.security.ModelReferenceAuthorizer;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ModelReferenceNotAvailableException;
import de.civitascore.portal.util.ModelRootMissingException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("DataStructureVersionService Unit Tests")
class DataStructureVersionServiceTest {

  private static final String MODEL_URN =
      "urn:core:platform:civitas:element:common:36b5df47-c3f5-86fd-9428-4597d8cd4d36:1.0.0";
  private static final String BLOCKER_URN =
      "urn:core:platform:civitas:datasink:common:762a05c3-4783-8446-b3cb-8240eee1227a";

  @Mock private DataStructureVersionRepository dataStructureVersionRepository;

  @Spy
  private DataStructureVersionMapper dataStructureVersionMapper =
      new DataStructureVersionMapperImpl();

  @Mock private DataStructureRepository dataStructureRepository;
  @Mock private ModelRegistryGateway modelRegistryGateway;
  @Mock private ArtifactUsageLookup artifactUsageLookup;
  @Mock private ModelReferenceAuthorizer modelReferenceAuthorizer;

  private static final ArtifactUsageLookup.ArtifactUsage IN_USE_BY_RELEASED =
      new ArtifactUsageLookup.ArtifactUsage(
          true,
          List.of(),
          List.of(
              new ArtifactUsageLookup.ReleasedReferrer(
                  ArtifactUsageLookup.ReferrerKind.MAPPING,
                  "urn:core:platform:civitas:mapping:common:b2ecab01-2f5a-8963-ac6a-2f86b3c8205a")));
  private static final ArtifactUsageLookup.ArtifactUsage IN_USE_BY_DRAFTS =
      new ArtifactUsageLookup.ArtifactUsage(true, List.of(), List.of());

  @InjectMocks private DataStructureVersionService dataStructureVersionService;

  @BeforeEach
  void stubModelStore() {
    // Model Forge is the version authority: storing a model returns the assigned pin. Lenient so
    // tests that never store a model (early-throw / no-model paths) don't trip strict stubbing.
    lenient()
        .when(modelRegistryGateway.storeModel(any(), any(), any(), any(), any(), any(), any()))
        .thenReturn(
            new ModelRegistryGateway.ModelPin(
                "urn:core:platform:civitas:element:common:00000000-0000-4000-8000-000000000016",
                "urn:core:platform:civitas:element:common:7c96ac2d-1fad-817a-a9b0-c7374bba1952:1.0.0",
                "1.0.0"));
    lenient()
        .when(artifactUsageLookup.of(any(DataStructureVersion.class)))
        .thenReturn(new ArtifactUsageLookup.ArtifactUsage(false, List.of(), List.of()));
  }

  @Nested
  @DisplayName("Unrelease inUse guard")
  class UnreleaseInUseTests {

    @Test
    @DisplayName("Should block unrelease when a released entity references the version")
    void shouldBlockUnreleaseWhenInUseByReleased() {
      UUID versionId = UUID.randomUUID();
      DataStructure ds = new DataStructure();

      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      version.setDataStructure(ds);

      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));
      when(artifactUsageLookup.of(version)).thenReturn(IN_USE_BY_RELEASED);

      assertThatThrownBy(() -> dataStructureVersionService.unrelease(versionId))
          .isInstanceOf(ResourceInUseException.class)
          .hasMessageContaining("a Mapping used by a released Dataset");
    }

    @Test
    @DisplayName("Should allow unrelease when only drafts reference the version")
    void shouldAllowUnreleaseWhenInUseByDraftsOnly() {
      UUID versionId = UUID.randomUUID();
      DataStructure ds = new DataStructure();

      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      version.setDataStructure(ds);

      DataStructureVersion otherVersion = new DataStructureVersion();
      otherVersion.setId(UUID.randomUUID());
      otherVersion.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      otherVersion.setDataStructure(ds);
      ds.setDataStructureVersions(Set.of(version, otherVersion));

      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));
      when(artifactUsageLookup.of(version)).thenReturn(IN_USE_BY_DRAFTS);
      when(dataStructureVersionRepository.save(version)).thenReturn(version);

      dataStructureVersionService.unrelease(versionId);

      verify(dataStructureVersionRepository).save(version);
    }

    @Test
    @DisplayName("Should unrelease the only released version when it is not in use")
    void shouldUnreleaseOnlyReleasedVersionWhenNotInUse() {
      UUID versionId = UUID.randomUUID();

      DataStructure ds = new DataStructure();

      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      version.setDataStructure(ds);

      ds.setDataStructureVersions(Set.of(version));

      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));
      when(dataStructureVersionRepository.save(version)).thenReturn(version);

      dataStructureVersionService.unrelease(versionId);

      verify(dataStructureVersionRepository).save(version);
    }
  }

  @Nested
  @DisplayName("Delete")
  class DeleteTests {

    private static final String LOGICAL_URN =
        "urn:core:platform:civitas:element:common:36b5df47-c3f5-86fd-9428-4597d8cd4d36";

    private final UUID versionId = UUID.randomUUID();
    private final DataStructure parent = new DataStructure();
    private final DataStructureVersion version = new DataStructureVersion();

    @BeforeEach
    void storedVersion() {
      parent.setModelLogicalUrn(LOGICAL_URN);
      version.setId(versionId);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      version.setDataStructure(parent);
      version.setModelUrn(MODEL_URN);
      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));
      when(dataStructureVersionRepository.existsById(versionId)).thenReturn(true);
    }

    @Test
    @DisplayName("Should block delete and leave the model when the version is in use")
    void deleteById_whenInUse_shouldThrowAndDeleteNothing() {
      doThrow(new ResourceInUseException("DataStructureVersion", versionId, "in use"))
          .when(artifactUsageLookup)
          .requireNotInUse(version, "DataStructureVersion");

      assertThatThrownBy(() -> dataStructureVersionService.deleteById(versionId))
          .isInstanceOf(ResourceInUseException.class);
      verify(dataStructureVersionRepository, never()).deleteById(any());
      verify(modelRegistryGateway, never()).deleteModelVersion(any());
    }

    @Test
    @DisplayName("Should delete the row and the model's version")
    void deleteById_whenNotInUse_shouldDeleteTheModelVersion() {
      when(modelRegistryGateway.holds(LOGICAL_URN)).thenReturn(true);

      dataStructureVersionService.deleteById(versionId);

      verify(dataStructureVersionRepository).deleteById(versionId);
      verify(modelRegistryGateway).deleteModelVersion(MODEL_URN);
      assertThat(parent.getModelLogicalUrn()).isEqualTo(LOGICAL_URN);
    }

    @Test
    @DisplayName("Should forget the logical URN once the registry holds no version of the model")
    void deleteById_ofTheLastModelVersion_shouldClearTheLogicalUrn() {
      when(modelRegistryGateway.holds(LOGICAL_URN)).thenReturn(false);

      dataStructureVersionService.deleteById(versionId);

      assertThat(parent.getModelLogicalUrn()).isNull();
    }
  }

  @Nested
  @DisplayName("updateReleasedMeta()")
  class UpdateReleasedMetaTests {

    @Test
    @DisplayName("Should change description and keep the model pin")
    void updateReleasedMeta_whenNotInUse_keepsModelPin() {
      // A released version that no released entity uses is the case that could replace its model;
      // without this test a meta path routed through the full update would replace it.
      UUID versionId = UUID.randomUUID();
      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setVersion("1.0.0");
      version.setModelName("OldModel");
      version.setModelUrn(
          "urn:core:platform:civitas:element:common:7c96ac2d-1fad-817a-a9b0-c7374bba1952:1.0.0");
      version.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);

      DataStructureVersionMetaInputDTO meta = new DataStructureVersionMetaInputDTO();
      meta.setDescription("New description");

      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));
      when(dataStructureVersionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataStructureVersion result = dataStructureVersionService.updateReleasedMeta(versionId, meta);

      assertThat(result.getDescription()).isEqualTo("New description");
      assertThat(result.getModelName()).isEqualTo("OldModel");
      assertThat(result.getModelUrn())
          .isEqualTo(
              "urn:core:platform:civitas:element:common:7c96ac2d-1fad-817a-a9b0-c7374bba1952:1.0.0");
      assertThat(result.getVersion()).isEqualTo("1.0.0");
      verifyNoInteractions(modelRegistryGateway);
    }

    @Test
    @DisplayName("Should reject updateReleasedMeta for DRAFT version")
    void shouldRejectUpdateReleasedMetaForDraftVersion() {
      UUID versionId = UUID.randomUUID();
      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);

      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

      DataStructureVersionMetaInputDTO meta = new DataStructureVersionMetaInputDTO();

      assertThatThrownBy(() -> dataStructureVersionService.updateReleasedMeta(versionId, meta))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("DRAFT");
    }
  }

  @Nested
  @DisplayName("Release model guard")
  class ReleaseModelGuardTests {

    @Test
    @DisplayName("Should allow release when the stored model has a single root Element")
    void shouldAllowReleaseWhenModelHasSingleRoot() {
      UUID versionId = UUID.randomUUID();
      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      version.setModelUrn(
          "urn:core:platform:civitas:element:common:5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0");
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      version.setDataStructure(dataStructure);

      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));
      when(dataStructureVersionRepository.save(version)).thenReturn(version);

      DataStructureVersion result = dataStructureVersionService.release(versionId);

      assertThat(result.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.AVAILABLE);
      verify(dataStructureVersionRepository).save(version);

      // Releasing only reads the root from the registry. Asserted rather than assumed, so adding a
      // registry write here fails the test instead of silently changing what a release does.
      verify(modelRegistryGateway).requireSingleRoot(version.getModelUrn());
      verifyNoMoreInteractions(modelRegistryGateway);
      verify(modelReferenceAuthorizer)
          .authorizeStored(dataStructure.getId(), version.getModelUrn());
    }

    @Test
    @DisplayName("Should block release when the model references a model the caller may not use")
    void shouldBlockReleaseWhenAReferenceIsNotAvailable() {
      UUID versionId = UUID.randomUUID();
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      version.setModelUrn(
          "urn:core:platform:civitas:datastructure:common:6f1c2a3e-8d4b-4c5a-9e7f-1a2b3c4d5e6f:1.0.0");
      version.setDataStructure(dataStructure);

      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));
      doThrow(new ModelReferenceNotAvailableException())
          .when(modelReferenceAuthorizer)
          .authorizeStored(dataStructure.getId(), version.getModelUrn());

      assertThatThrownBy(() -> dataStructureVersionService.release(versionId))
          .isInstanceOf(ModelReferenceNotAvailableException.class);
      assertThat(version.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
      verify(dataStructureVersionRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should block release when the stored model has no single root Element")
    void shouldBlockReleaseWhenModelHasNoSingleRoot() {
      UUID versionId = UUID.randomUUID();
      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      version.setModelUrn(
          "urn:core:platform:civitas:datastructure:common:6f1c2a3e-8d4b-4c5a-9e7f-1a2b3c4d5e6f:1.0.0");

      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));
      doThrow(new ModelRootMissingException())
          .when(modelRegistryGateway)
          .requireSingleRoot(version.getModelUrn());

      assertThatThrownBy(() -> dataStructureVersionService.release(versionId))
          .isInstanceOf(ModelRootMissingException.class);
      assertThat(version.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
      verify(dataStructureVersionRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should block release when version is already released")
    void shouldBlockReleaseWhenAlreadyReleased() {
      UUID versionId = UUID.randomUUID();
      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);

      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));

      assertThatThrownBy(() -> dataStructureVersionService.release(versionId))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("already released");
    }
  }

  @Nested
  @DisplayName("Model store on create/update (Model Forge is the version authority)")
  class ModelStoreTests {

    private static final String EXISTING_LOGICAL_URN =
        "urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000016";

    @Test
    @DisplayName("The first version is 1.0.0 with an empty model and mints the logical URN")
    void theFirstVersionIsAnEmptyMajor() {
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      when(dataStructureVersionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataStructureVersion result = dataStructureVersionService.addFirstVersion(dataStructure);

      verify(modelRegistryGateway)
          .storeModel(
              eq(Optional.empty()),
              eq(dataStructure.getId()),
              any(),
              eq(Map.of()),
              isNull(),
              eq(VersionBump.MAJOR),
              isNull());
      assertThat(result.getVersion()).isEqualTo("1.0.0");
      assertThat(result.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
      assertThat(dataStructure.getModelLogicalUrn())
          .isEqualTo(
              "urn:core:platform:civitas:element:common:00000000-0000-4000-8000-000000000016");
      assertThat(dataStructure.getDataStructureVersions()).containsExactly(result);
    }

    @Test
    @DisplayName("Create adds an empty model numbered by the chosen increment in the base's major")
    void createAddsAnEmptyModelWithTheChosenIncrementAndBase() {
      DataStructure dataStructure = existingStructure();
      DataStructureVersion base = new DataStructureVersion();
      base.setId(UUID.randomUUID());
      base.setVersion("2.0.0");
      base.setDataStructure(dataStructure);
      when(dataStructureVersionRepository.findById(base.getId())).thenReturn(Optional.of(base));

      DataStructureVersion result =
          dataStructureVersionService.create(
              dataStructure.getId(), createInput(VersionBump.MINOR, base.getId()));

      verify(modelRegistryGateway)
          .storeModel(
              eq(Optional.of(EXISTING_LOGICAL_URN)),
              eq(dataStructure.getId()),
              any(),
              eq(Map.of()),
              isNull(),
              eq(VersionBump.MINOR),
              eq("2.0.0"));
      assertThat(result.getModelUrn())
          .isEqualTo(
              "urn:core:platform:civitas:element:common:7c96ac2d-1fad-817a-a9b0-c7374bba1952:1.0.0");
      assertThat(result.getDescription()).isEqualTo("Next");
      assertThat(dataStructure.getModelLogicalUrn()).isEqualTo(EXISTING_LOGICAL_URN);
    }

    @Test
    @DisplayName("Create writes the given model and styles into the new version")
    void createWritesTheGivenModelIntoTheNewVersion() {
      DataStructure dataStructure = existingStructure();
      Map<String, Object> model = Map.of("$defs", Map.of("Person", Map.of("type", "object")));
      Map<String, Object> styles = Map.of("nodes", List.of());
      DataStructureVersionCreateInputDTO input = createInput(VersionBump.MAJOR, null);
      input.setModel(model);
      input.setStyles(styles);
      input.setModelName("People");

      DataStructureVersion result =
          dataStructureVersionService.create(dataStructure.getId(), input);

      verify(modelRegistryGateway)
          .overwriteModel(
              eq(result.getModelUrn()), eq(dataStructure.getId()), any(), eq(model), eq(styles));
      assertThat(result.getModelName()).isEqualTo("People");
      assertThat(result.getVersion()).isEqualTo("1.0.0");
      assertThat(result.getDataStructureVersionStatus())
          .isEqualTo(DataStructureVersionStatus.DRAFT);
    }

    @Test
    @DisplayName(
        "Create with an imported structure not pinned to a version is refused and saves nothing")
    void createWithAnUnpinnedImportedStructureIsRefused() {
      DataStructure dataStructure = existingStructure();
      DataStructureVersionCreateInputDTO input = createInput(VersionBump.MAJOR, null);
      input.setImportedStructureUrns(
          List.of("urn:core:platform:civitas:datastructure:common:" + UUID.randomUUID()));

      assertThatThrownBy(() -> dataStructureVersionService.create(dataStructure.getId(), input))
          .isInstanceOf(InvalidInputException.class);
      verify(dataStructureVersionRepository, never()).save(any());
      verify(modelRegistryGateway, never()).overwriteModel(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A base of another data structure is not found and stores nothing")
    void createWithAForeignBaseIsRefused() {
      DataStructure dataStructure = existingStructure();
      DataStructure other = new DataStructure();
      other.setId(UUID.randomUUID());
      DataStructureVersion foreign = new DataStructureVersion();
      foreign.setId(UUID.randomUUID());
      foreign.setDataStructure(other);
      when(dataStructureVersionRepository.findById(foreign.getId()))
          .thenReturn(Optional.of(foreign));

      assertThatThrownBy(() ->
              dataStructureVersionService.create(
                  dataStructure.getId(), createInput(VersionBump.MINOR, foreign.getId())))
          .isInstanceOf(ResourceNotFoundException.class);
      verify(modelRegistryGateway, never())
          .storeModel(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Create on an unknown data structure is not found and stores nothing")
    void createOnAnUnknownDataStructureIsRefused() {
      UUID unknown = UUID.randomUUID();
      when(dataStructureRepository.findById(unknown)).thenReturn(Optional.empty());

      assertThatThrownBy(() ->
              dataStructureVersionService.create(unknown, createInput(VersionBump.MAJOR, null)))
          .isInstanceOf(ResourceNotFoundException.class);
      verifyNoInteractions(modelRegistryGateway);
    }

    private DataStructureVersionCreateInputDTO createInput(VersionBump bump, UUID baseVersionId) {
      DataStructureVersionCreateInputDTO input = new DataStructureVersionCreateInputDTO();
      input.setVersionIncrement(bump);
      input.setBaseVersionId(baseVersionId);
      input.setDescription("Next");
      return input;
    }

    /** A data structure whose model the registry holds already. */
    private DataStructure existingStructure() {
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      dataStructure.setModelLogicalUrn(EXISTING_LOGICAL_URN);
      lenient()
          .when(dataStructureRepository.findById(dataStructure.getId()))
          .thenReturn(Optional.of(dataStructure));
      lenient()
          .when(dataStructureVersionRepository.save(any()))
          .thenAnswer(inv -> inv.getArgument(0));
      return dataStructure;
    }

    @Test
    @DisplayName("Changing a model a version already has overwrites it and keeps its name")
    void editOverwritesTheVersion() {
      UUID versionId = UUID.randomUUID();
      UUID dataStructureId = UUID.randomUUID();
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(dataStructureId);
      dataStructure.setModelLogicalUrn(
          "urn:core:platform:civitas:element:common:00000000-0000-4000-8000-000000000016");

      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setVersion("2.4.0");
      version.setModelUrn(
          "urn:core:platform:civitas:element:common:7c96ac2d-1fad-817a-a9b0-c7374bba1952:2.4.0");
      version.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      version.setDataStructure(dataStructure);

      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModel(new HashMap<>(Map.of("title", "Replaced")));

      when(dataStructureVersionRepository.findById(versionId)).thenReturn(Optional.of(version));
      when(dataStructureVersionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      DataStructureVersion result = dataStructureVersionService.update(versionId, input);

      verify(modelRegistryGateway)
          .overwriteModel(
              eq(
                  "urn:core:platform:civitas:element:common:7c96ac2d-1fad-817a-a9b0-c7374bba1952:2.4.0"),
              eq(dataStructureId),
              any(),
              eq(Map.of("title", "Replaced")),
              any());
      verify(modelRegistryGateway, org.mockito.Mockito.never())
          .storeModel(any(), any(), any(), any(), any(), any(), any());
      assertThat(result.getVersion()).isEqualTo("2.4.0");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "<img src=x onerror=alert(1)>",
          "urn:core:platform:civitas:datastructure:frost:Things:k3j4h5g6f7:1.0.0",
          "urn:core:platform:civitas:element:common:7c96ac2d-1fad-817a-a9b0-c7374bba1952:1.0.0",
          "urn:core:platform:civitas:datastructure:frost:09846bf2-00d1-8ef2-bede-0e5936586b89"
        })
    @DisplayName("An imported structure that is not a pinned data structure URN is refused")
    void saveWithInvalidImportedStructureIsRefused(String importedStructureUrn) {
      UUID versionId = UUID.randomUUID();
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModel(new HashMap<>(Map.of("title", "Observation")));
      input.setImportedStructureUrns(List.of(importedStructureUrn));
      when(dataStructureVersionRepository.findById(versionId))
          .thenReturn(Optional.of(draftWithStoredModel(versionId, dataStructure)));

      assertThatThrownBy(() -> dataStructureVersionService.update(versionId, input))
          .isInstanceOf(InvalidInputException.class)
          .hasMessageContaining("importedStructureUrns");
      verifyNoInteractions(modelRegistryGateway);
    }

    @Test
    @DisplayName("An imported structure named by a pinned data structure URN is accepted")
    void saveWithPinnedImportedStructureIsAccepted() {
      UUID versionId = UUID.randomUUID();
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModel(new HashMap<>(Map.of("title", "Observation")));
      input.setImportedStructureUrns(
          List.of(
              "urn:core:platform:civitas:datastructure:frost:09846bf2-00d1-8ef2-bede-0e5936586b89:1.0.0"));
      when(dataStructureVersionRepository.findById(versionId))
          .thenReturn(Optional.of(draftWithStoredModel(versionId, dataStructure)));
      when(dataStructureVersionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      dataStructureVersionService.update(versionId, input);

      verify(modelRegistryGateway).overwriteModel(eq(STORED_PIN), any(), any(), any(), any());
    }

    private DataStructureVersion draftWithStoredModel(UUID versionId, DataStructure dataStructure) {
      DataStructureVersion version = new DataStructureVersion();
      version.setId(versionId);
      version.setVersion("2.4.0");
      version.setModelUrn(STORED_PIN);
      version.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
      version.setDataStructure(dataStructure);
      return version;
    }

    private static final String STORED_PIN =
        "urn:core:platform:civitas:element:common:7c96ac2d-1fad-817a-a9b0-c7374bba1952:2.4.0";

    @Test
    @DisplayName("References are checked against the stored model before anything is stored")
    void referencesAreCheckedBeforeTheModelIsStored() {
      UUID versionId = UUID.randomUUID();
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModel(new HashMap<>(Map.of("title", "Replaced")));

      when(dataStructureVersionRepository.findById(versionId))
          .thenReturn(Optional.of(draftWithStoredModel(versionId, dataStructure)));
      when(dataStructureVersionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      dataStructureVersionService.update(versionId, input);

      InOrder order = inOrder(modelReferenceAuthorizer, modelRegistryGateway);
      order
          .verify(modelReferenceAuthorizer)
          .authorizeWrite(dataStructure.getId(), input.getModel(), null, STORED_PIN);
      order.verify(modelRegistryGateway).overwriteModel(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A refused reference leaves nothing stored")
    void aRefusedReferenceLeavesNothingStored() {
      UUID versionId = UUID.randomUUID();
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModel(new HashMap<>(Map.of("title", "Observation")));
      when(dataStructureVersionRepository.findById(versionId))
          .thenReturn(Optional.of(draftWithStoredModel(versionId, dataStructure)));
      doThrow(new ModelReferenceNotAvailableException())
          .when(modelReferenceAuthorizer)
          .authorizeWrite(eq(dataStructure.getId()), any(), any(), eq(STORED_PIN));

      assertThatThrownBy(() -> dataStructureVersionService.update(versionId, input))
          .isInstanceOf(ModelReferenceNotAvailableException.class);
      verify(modelRegistryGateway, never()).overwriteModel(any(), any(), any(), any(), any());
      verify(dataStructureVersionRepository, never()).save(any());
    }

    @Test
    @DisplayName("An unchanged model stores nothing and keeps its pin")
    void anUnchangedModelStoresNothing() {
      UUID versionId = UUID.randomUUID();
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModel(new HashMap<>(Map.of("title", "Kept")));

      when(dataStructureVersionRepository.findById(versionId))
          .thenReturn(Optional.of(draftWithStoredModel(versionId, dataStructure)));
      when(dataStructureVersionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
      when(modelRegistryGateway.isUnchanged(eq(STORED_PIN), any(), any())).thenReturn(true);

      DataStructureVersion result = dataStructureVersionService.update(versionId, input);

      verify(modelRegistryGateway, never())
          .storeModel(any(), any(), any(), any(), any(), any(), any());
      verify(modelRegistryGateway, never()).overwriteModel(any(), any(), any(), any(), any());
      assertThat(result.getModelUrn()).isEqualTo(STORED_PIN);
    }

    @Test
    @DisplayName("A save without a model keeps the stored model")
    void aSaveWithoutModelKeepsTheStoredModel() {
      UUID versionId = UUID.randomUUID();
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setDescription("Only the description");

      when(dataStructureVersionRepository.findById(versionId))
          .thenReturn(Optional.of(draftWithStoredModel(versionId, dataStructure)));
      when(dataStructureVersionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      dataStructureVersionService.update(versionId, input);

      verify(modelRegistryGateway, never()).overwriteModel(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A save with an empty model overwrites the stored model with it")
    void aSaveWithAnEmptyModelEmptiesTheVersion() {
      UUID versionId = UUID.randomUUID();
      DataStructure dataStructure = new DataStructure();
      dataStructure.setId(UUID.randomUUID());
      DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
      input.setModel(new HashMap<>());

      when(dataStructureVersionRepository.findById(versionId))
          .thenReturn(Optional.of(draftWithStoredModel(versionId, dataStructure)));
      when(dataStructureVersionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

      dataStructureVersionService.update(versionId, input);

      verify(modelRegistryGateway)
          .overwriteModel(eq(STORED_PIN), eq(dataStructure.getId()), any(), eq(Map.of()), any());
    }
  }

  @Nested
  @DisplayName("Duplicate")
  class DuplicateTests {

    private static final String SOURCE_PIN =
        "urn:core:platform:civitas:datastructure:common:6f1c2a3e-8d4b-4c5a-9e7f-1a2b3c4d5e6f:1.0.0";
    private static final ModelRegistryGateway.ModelPin COPY_PIN =
        new ModelRegistryGateway.ModelPin(
            "urn:core:platform:civitas:datastructure:common:6f1c2a3e-8d4b-4c5a-9e7f-1a2b3c4d5e6f",
            "urn:core:platform:civitas:datastructure:common:6f1c2a3e-8d4b-4c5a-9e7f-1a2b3c4d5e6f:1.2.0",
            "1.2.0");
    private static final String IMPORTED_STRUCTURE =
        "urn:core:platform:civitas:datastructure:frost:09846bf2-00d1-8ef2-bede-0e5936586b89:1.0.0";

    private final DataStructure dataStructure = new DataStructure();

    @BeforeEach
    void saveReturnsTheEntity() {
      dataStructure.setId(UUID.randomUUID());
      lenient()
          .when(dataStructureVersionRepository.save(any()))
          .thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("A copy takes the source's metadata, starts as DRAFT and pins the copied model")
    void duplicateCopiesMetadataAndPinsTheCopiedModel() {
      DataStructureVersion source = source(SOURCE_PIN);
      when(modelRegistryGateway.copyModelVersion(SOURCE_PIN, VersionBump.MINOR, null))
          .thenReturn(COPY_PIN);

      DataStructureVersion copy =
          dataStructureVersionService.duplicate(
              dataStructure.getId(), source.getId(), duplicateAs(VersionBump.MINOR, null));

      assertThat(copy.getDataStructureVersionStatus()).isEqualTo(DataStructureVersionStatus.DRAFT);
      assertThat(copy.getDescription()).isEqualTo("Weather stations");
      assertThat(copy.getModelName()).isEqualTo("Station");
      assertThat(copy.getImportedStructureUrns()).containsExactly(IMPORTED_STRUCTURE);
      assertThat(copy.getDataStructure()).isSameAs(dataStructure);
      assertThat(copy.getModelUrn()).isEqualTo(COPY_PIN.versionedUrn());
      assertThat(copy.getVersion()).isEqualTo("1.2.0");
      verify(modelRegistryGateway, never())
          .storeModel(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A refused model reference copies nothing")
    void duplicateChecksReferencesBeforeTheCopy() {
      DataStructureVersion source = source(SOURCE_PIN);
      doThrow(new ModelReferenceNotAvailableException())
          .when(modelReferenceAuthorizer)
          .authorizeStored(dataStructure.getId(), SOURCE_PIN);

      assertThatThrownBy(() ->
              dataStructureVersionService.duplicate(
                  dataStructure.getId(), source.getId(), duplicateAs(VersionBump.MAJOR, null)))
          .isInstanceOf(ModelReferenceNotAvailableException.class);
      verify(modelRegistryGateway, never()).copyModelVersion(any(), any(), any());
      verify(dataStructureVersionRepository, never()).save(any());
    }

    @Test
    @DisplayName("A minor counts in the major of the chosen base version")
    void duplicateCountsAMinorInTheBaseMajor() {
      DataStructureVersion source = source(SOURCE_PIN);
      DataStructureVersion base = new DataStructureVersion();
      base.setId(UUID.randomUUID());
      base.setDataStructure(dataStructure);
      base.setVersion("2.0.0");
      when(dataStructureVersionRepository.findById(base.getId())).thenReturn(Optional.of(base));
      when(modelRegistryGateway.copyModelVersion(SOURCE_PIN, VersionBump.MINOR, "2.0.0"))
          .thenReturn(COPY_PIN);

      dataStructureVersionService.duplicate(
          dataStructure.getId(), source.getId(), duplicateAs(VersionBump.MINOR, base.getId()));

      verify(modelRegistryGateway).copyModelVersion(SOURCE_PIN, VersionBump.MINOR, "2.0.0");
    }

    private static DataStructureVersionNumberInputDTO duplicateAs(
        VersionBump bump, UUID baseVersionId) {
      DataStructureVersionNumberInputDTO input = new DataStructureVersionNumberInputDTO();
      input.setVersionIncrement(bump);
      input.setBaseVersionId(baseVersionId);
      return input;
    }

    private DataStructureVersion source(String modelUrn) {
      DataStructureVersion source = new DataStructureVersion();
      source.setId(UUID.randomUUID());
      source.setDataStructure(dataStructure);
      source.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
      source.setDescription("Weather stations");
      source.setModelName("Station");
      source.setModelUrn(modelUrn);
      source.setVersion("1.0.0");
      source.setImportedStructureUrns(List.of(IMPORTED_STRUCTURE));
      when(dataStructureVersionRepository.findById(source.getId())).thenReturn(Optional.of(source));
      return source;
    }
  }
}
