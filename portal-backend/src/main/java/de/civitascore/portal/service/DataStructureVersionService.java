package de.civitascore.portal.service;

import de.civitascore.configadapter.model.dataset.CoreUrn;
import de.civitascore.portal.mapper.DataStructureVersionMapper;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.embedded.ScopeType;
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
import de.civitascore.portal.security.ScopeAccessAuthorizer;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ModelMemberUnreachableException;
import de.civitascore.portal.util.ModelMissingException;
import de.civitascore.portal.util.ModelReferenceNotAvailableException;
import de.civitascore.portal.util.ModelRootMissingException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for managing {@link DataStructureVersion} entities through their lifecycle (DRAFT to
 * AVAILABLE). The version's JSON Schema (and its UI styles) lives in the Model Forge registry — the
 * service stores it through the {@link ModelRegistryGateway} and mirrors the assigned pin onto the
 * shell — and constrains a version that something still references.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataStructureVersionService
    extends BaseService<DataStructureVersion, DataStructureVersionInputDTO> {

  private static final String DATASTRUCTURE_TYPE = "datastructure";
  private static final int URN_TYPE_SEGMENT = 4;

  private final DataStructureVersionRepository dataStructureVersionRepository;

  private final DataStructureRepository dataStructureRepository;

  private final DataStructureVersionMapper dataStructureVersionMapper;

  private final ModelRegistryGateway modelRegistryGateway;

  private final ArtifactUsageLookup artifactUsageLookup;

  private final ModelReferenceAuthorizer modelReferenceAuthorizer;

  private final ScopeAccessAuthorizer scopeAccessAuthorizer;

  @Override
  protected DataStructureVersionRepository getRepository() {
    return dataStructureVersionRepository;
  }

  @Override
  protected DataStructureVersionMapper getMapper() {
    return dataStructureVersionMapper;
  }

  @Override
  protected String getEntityName() {
    return DataStructureVersion.class.getSimpleName();
  }

  /**
   * @throws de.civitascore.portal.util.ResourceNotFoundException if the version does not exist or
   *     belongs to another data structure
   */
  public DataStructureVersion findOwned(UUID dataStructureId, UUID versionId) {
    DataStructureVersion version = findByIdOrThrow(versionId);
    ParentOwnership.requireSameParent(
        dataStructureId, version.getDataStructure().getId(), getEntityName(), versionId);
    return version;
  }

  /**
   * @throws de.civitascore.portal.util.ResourceNotFoundException if the data structure does not
   *     exist
   */
  @Transactional
  public DataStructureVersion create(
      UUID dataStructureId, DataStructureVersionCreateInputDTO input) {
    DataStructure parent =
        dataStructureRepository
            .findById(dataStructureId)
            .orElseThrow(() ->
                new ResourceNotFoundException(
                    DataStructure.class.getSimpleName(), dataStructureId));
    return addVersion(
        parent,
        input.getVersionIncrement(),
        baseVersion(dataStructureId, input.getBaseVersionId()),
        input);
  }

  /**
   * Not supported: a version is added by {@link #create(UUID, DataStructureVersionCreateInputDTO)}
   * or {@link #duplicate}, which assign its number in the model registry.
   */
  @Override
  public DataStructureVersion create(DataStructureVersionInputDTO input) {
    throw new UnsupportedOperationException("A version is added through create(UUID, ...)");
  }

  /** Adds version 1.0.0, with an empty model, to a data structure that has no version. */
  @Transactional
  public DataStructureVersion addFirstVersion(DataStructure dataStructure) {
    return addVersion(dataStructure, VersionBump.MAJOR, null, new DataStructureVersionInputDTO());
  }

  /**
   * Adds version 1.0.0 to a data structure that has no version, as a DRAFT copy of another version
   * of any data structure. The copy takes the description, model name and imported structure URNs
   * of the source version, and the data structure takes the type of the source's data structure.
   *
   * @param dataStructure a saved data structure without versions and without a model
   * @param sourceVersionId the version to copy
   * @return the new version
   * @throws InvalidInputException if the source version does not exist or the caller may not read
   *     it
   * @throws ModelMissingException if the model registry no longer holds the source's model
   * @throws ModelReferenceNotAvailableException if the copy references a model the caller may not
   *     use
   * @throws de.civitascore.modelforge.contract.ValidationFailedException if the model registry
   *     cannot copy the source's model
   */
  @Transactional
  public DataStructureVersion addCopiedFirstVersion(
      DataStructure dataStructure, UUID sourceVersionId) {
    DataStructureVersion source = readableCopySource(sourceVersionId);
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.copyModelVersionInto(
            source.getModelUrn(), dataStructure.getId(), dataStructure.getName());
    modelReferenceAuthorizer.authorizeStored(dataStructure.getId(), pin.versionedUrn());
    dataStructure.setType(source.getDataStructure().getType());
    dataStructure.setModelLogicalUrn(pin.logicalUrn());
    DataStructureVersion copy = save(draftCopyOf(source, dataStructure, pin));
    dataStructure.getDataStructureVersions().add(copy);
    return copy;
  }

  /** Refuses an unknown and an unreadable source alike, so the answer does not reveal which. */
  private DataStructureVersion readableCopySource(UUID versionId) {
    DataStructureVersion source =
        dataStructureVersionRepository
            .findById(versionId)
            .orElseThrow(DataStructureVersionService::copySourceNotAvailable);
    try {
      scopeAccessAuthorizer.authorizeReadAccess(
          ScopeType.DATASTRUCTURE, Set.of(source.getDataStructure().getId()));
    } catch (AccessDeniedException e) {
      throw copySourceNotAvailable();
    }
    return source;
  }

  private static InvalidInputException copySourceNotAvailable() {
    return new InvalidInputException(
        "DataStructure", "sourceVersionId", "The source version is not available");
  }

  /**
   * @throws de.civitascore.portal.util.ResourceNotFoundException if the version does not exist or
   *     belongs to another data structure
   */
  @Transactional
  public DataStructureVersion update(
      UUID dataStructureId, UUID versionId, DataStructureVersionInputDTO input) {
    findOwned(dataStructureId, versionId);
    return update(versionId, input);
  }

  /**
   * @throws de.civitascore.portal.util.ResourceNotFoundException if the version does not exist or
   *     belongs to another data structure
   */
  @Transactional
  public DataStructureVersion updateReleasedMeta(
      UUID dataStructureId, UUID versionId, DataStructureVersionMetaInputDTO meta) {
    findOwned(dataStructureId, versionId);
    return updateReleasedMeta(versionId, meta);
  }

  /**
   * @throws de.civitascore.portal.util.ResourceNotFoundException if the version does not exist or
   *     belongs to another data structure
   */
  @Transactional
  public DataStructureVersion release(UUID dataStructureId, UUID versionId) {
    findOwned(dataStructureId, versionId);
    return release(versionId);
  }

  /**
   * @throws de.civitascore.portal.util.ResourceNotFoundException if the version does not exist or
   *     belongs to another data structure
   */
  @Transactional
  public DataStructureVersion unrelease(UUID dataStructureId, UUID versionId) {
    findOwned(dataStructureId, versionId);
    return unrelease(versionId);
  }

  /**
   * @throws de.civitascore.portal.util.ResourceNotFoundException if the version does not exist or
   *     belongs to another data structure
   */
  @Transactional
  public DataStructureVersion duplicate(
      UUID dataStructureId, UUID versionId, DataStructureVersionNumberInputDTO input) {
    DataStructureVersion source = findOwned(dataStructureId, versionId);
    return duplicate(
        source,
        input.getVersionIncrement(),
        baseVersion(dataStructureId, input.getBaseVersionId()));
  }

  /** The version number an increment counts from; {@code null} for the default base. */
  private String baseVersion(UUID dataStructureId, UUID baseVersionId) {
    return baseVersionId == null ? null : findOwned(dataStructureId, baseVersionId).getVersion();
  }

  /**
   * @throws de.civitascore.portal.util.ResourceNotFoundException if the version does not exist or
   *     belongs to another data structure
   */
  @Transactional
  public void delete(UUID dataStructureId, UUID versionId) {
    findOwned(dataStructureId, versionId);
    deleteById(versionId);
  }

  @Override
  protected DataStructureVersion postConvertToEntity(
      DataStructureVersion entity, DataStructureVersionInputDTO input) {
    requirePinnedStructureUrns(input.getImportedStructureUrns());
    // Done here rather than in preSave because model and styles live on the input DTO, which
    // preSave does not receive. The registry refuses a model that is not a conforming JSON Schema,
    // reported as a 400 by ModelRegistryExceptionHandler.
    overwriteModel(entity, input);
    return super.postConvertToEntity(entity, input);
  }

  /**
   * Adds a DRAFT version with an empty model, then applies the content as a replace does, so a
   * create accepts exactly what a replace accepts.
   */
  private DataStructureVersion addVersion(
      DataStructure parent,
      VersionBump bump,
      String bumpFromVersion,
      DataStructureVersionInputDTO content) {
    ModelRegistryGateway.ModelPin pin = storeEmptyModel(parent, bump, bumpFromVersion);
    DataStructureVersion version = dataStructureVersionMapper.toEntity(content);
    version.setDataStructure(parent);
    version.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
    version.setModelUrn(pin.versionedUrn());
    version.setVersion(pin.version());
    version = save(postConvertToEntity(version, content));
    parent.getDataStructureVersions().add(version);
    return version;
  }

  /** Adds an empty model version to the data structure's model in the registry. */
  private ModelRegistryGateway.ModelPin storeEmptyModel(
      DataStructure parent, VersionBump bump, String bumpFromVersion) {
    boolean first = parent.getModelLogicalUrn() == null;
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.storeModel(
            Optional.ofNullable(parent.getModelLogicalUrn()),
            parent.getId(),
            parent.getName(),
            Map.of(),
            null,
            bump,
            bumpFromVersion);
    if (first) {
      parent.setModelLogicalUrn(pin.logicalUrn());
    }
    return pin;
  }

  /**
   * Overwrites the stored model of the version in place with the input's model (styles merged in as
   * {@code x-ui-styles} by the gateway), so its pin and number stay. An input without a model, or
   * with the stored model and styles, writes nothing.
   */
  private void overwriteModel(DataStructureVersion entity, DataStructureVersionInputDTO input) {
    if (input.getModel() == null
        || modelRegistryGateway.isUnchanged(
            entity.getModelUrn(), input.getModel(), input.getStyles())) {
      return;
    }
    DataStructure parent = entity.getDataStructure();
    // Before anything is written: a refused write must leave no trace in the registry.
    modelReferenceAuthorizer.authorizeWrite(
        parent.getId(), input.getModel(), input.getStyles(), entity.getModelUrn());
    modelRegistryGateway.overwriteModel(
        entity.getModelUrn(),
        parent.getId(),
        parent.getName(),
        input.getModel(),
        input.getStyles());
  }

  private static void requirePinnedStructureUrns(List<String> importedStructureUrns) {
    if (importedStructureUrns != null
        && !importedStructureUrns.stream()
            .allMatch(DataStructureVersionService::isPinnedDataStructureUrn)) {
      throw new InvalidInputException(
          "DataStructureVersion",
          "importedStructureUrns",
          "importedStructureUrns must name data structures by CORE URNs pinned to a version");
    }
  }

  private static boolean isPinnedDataStructureUrn(String urn) {
    return CoreUrn.isValid(urn) && DATASTRUCTURE_TYPE.equals(urn.split(":")[URN_TYPE_SEGMENT]);
  }

  /**
   * Override update to ensure it can only be called for DRAFT versions. For released versions, use
   * updateReleasedMeta instead.
   *
   * @param id the version ID
   * @param input the update input
   * @return the updated version
   * @throws InvalidInputException if trying to update a non-DRAFT version
   */
  @Override
  public DataStructureVersion update(UUID id, DataStructureVersionInputDTO input) {
    DataStructureVersion existingEntity = findByIdOrThrow(id);
    if (existingEntity.getDataStructureVersionStatus() != DataStructureVersionStatus.DRAFT) {
      throw new InvalidInputException(
          "dataStructureVersionStatus", id, "Cannot update non-DRAFT DataStructureVersion.");
    }
    return super.update(id, input);
  }

  /**
   * Updates the metadata of a released data structure version.
   *
   * @param id the version ID
   * @param meta the metadata
   * @return the updated version
   * @throws InvalidInputException if the version is DRAFT
   */
  @Transactional
  DataStructureVersion updateReleasedMeta(UUID id, DataStructureVersionMetaInputDTO meta) {
    DataStructureVersion existingEntity = findByIdOrThrow(id);
    if (existingEntity.getDataStructureVersionStatus() == DataStructureVersionStatus.DRAFT) {
      throw new InvalidInputException(
          "dataStructureVersionStatus",
          id,
          "Cannot update released metadata for a DRAFT DataStructureVersion.");
    }
    existingEntity.setDescription(meta.getDescription());
    return save(existingEntity);
  }

  /**
   * Returns the current metadata of the version, which a metadata patch starts from.
   *
   * @param entity the version
   * @return the metadata
   */
  public DataStructureVersionMetaInputDTO toMetaInput(DataStructureVersion entity) {
    return dataStructureVersionMapper.toMetaInput(entity);
  }

  /**
   * Releases a data structure version by validating its model has exactly one root Element and
   * setting status to AVAILABLE.
   *
   * @param id the version ID
   * @return the released version
   * @throws InvalidInputException if the version is already released
   * @throws ModelRootMissingException if the version's model has no root Element, as an empty model
   * @throws ModelMemberUnreachableException if members of the version's model are not reachable
   *     from its root Element
   * @throws ModelMissingException if the model registry no longer holds the version's model
   * @throws ModelReferenceNotAvailableException if the version's model references a model the
   *     caller may not use
   */
  @Transactional
  DataStructureVersion release(UUID id) {
    DataStructureVersion version = findByIdOrThrow(id);

    // Validate that version is currently in DRAFT status
    if (version.getDataStructureVersionStatus() != DataStructureVersionStatus.DRAFT) {
      throw new InvalidInputException(
          "dataStructureVersionStatus", id, "DataStructureVersion is already released");
    }

    modelRegistryGateway.requireSingleRoot(version.getModelUrn());
    modelReferenceAuthorizer.authorizeStored(
        version.getDataStructure().getId(), version.getModelUrn());

    version.setDataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE);
    return dataStructureVersionRepository.save(version);
  }

  /**
   * Duplicates a data structure version into a new DRAFT version of the same data structure. The
   * copy takes the description, model name and imported structure URNs of the source, and is pinned
   * to a registry copy of exactly the source's model version, numbered as {@code bump} says.
   *
   * @param source the version to duplicate
   * @param bump MAJOR for the next major, MINOR for the next minor in the major of {@code
   *     bumpFromVersion}
   * @param bumpFromVersion the version whose major a MINOR counts in; null for the source's
   * @return the new version
   * @throws ModelMissingException if the model registry no longer holds the source's model
   * @throws ModelReferenceNotAvailableException if the source's model references a model the caller
   *     may not use
   */
  @Transactional
  DataStructureVersion duplicate(
      DataStructureVersion source, VersionBump bump, String bumpFromVersion) {
    DataStructure parent = source.getDataStructure();
    modelReferenceAuthorizer.authorizeStored(parent.getId(), source.getModelUrn());
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.copyModelVersion(source.getModelUrn(), bump, bumpFromVersion);
    return save(draftCopyOf(source, parent, pin));
  }

  /** A DRAFT of {@code parent} pinned to {@code pin}, with the metadata of {@code source}. */
  private static DataStructureVersion draftCopyOf(
      DataStructureVersion source, DataStructure parent, ModelRegistryGateway.ModelPin pin) {
    return DataStructureVersion.builder()
        .dataStructure(parent)
        .dataStructureVersionStatus(DataStructureVersionStatus.DRAFT)
        .description(source.getDescription())
        .modelName(source.getModelName())
        .importedStructureUrns(
            source.getImportedStructureUrns() == null
                ? null
                : new ArrayList<>(source.getImportedStructureUrns()))
        .modelUrn(pin.versionedUrn())
        .version(pin.version())
        .build();
  }

  /**
   * Unreleases a data structure version by setting status back to DRAFT.
   *
   * @param id the version ID
   * @return the unreleased version
   * @throws InvalidInputException if version is already DRAFT
   * @throws ResourceInUseException if a released entity or a provisioned Data sink references the
   *     version
   */
  @Transactional
  DataStructureVersion unrelease(UUID id) {
    DataStructureVersion version = findByIdOrThrow(id);

    // Validate that version is currently released
    if (version.getDataStructureVersionStatus() == DataStructureVersionStatus.DRAFT) {
      throw new InvalidInputException(
          "dataStructureVersionStatus", id, "DataStructureVersion is already in DRAFT status");
    }

    artifactUsageLookup.of(version).requireNoReleasedReferrer(getEntityName(), id);

    version.setDataStructureVersionStatus(DataStructureVersionStatus.DRAFT);
    return dataStructureVersionRepository.save(version);
  }

  /**
   * Refuses the delete while anything references the version's model in the model registry or a
   * Data source is pinned to it.
   *
   * @param id the version ID to delete
   * @return the version entity to be deleted
   * @throws ResourceInUseException if the version is in use
   */
  @Override
  protected DataStructureVersion preProcessDelete(UUID id) {
    DataStructureVersion version = findByIdOrThrow(id);
    artifactUsageLookup.requireNotInUse(version, getEntityName());
    return version;
  }

  /**
   * Deletes the version's model from Model Forge in the delete's transaction. Once the registry
   * holds nothing of the data structure's model any more, the data structure forgets its logical
   * URN, so that its next model is imported as a new Data structure and not saved as a version of
   * the deleted model's Element.
   *
   * @param version the deleted version
   */
  @Override
  protected void postDelete(DataStructureVersion version) {
    modelRegistryGateway.deleteModelVersion(version.getModelUrn());
    // Loading the parent's versions here would put the deleted row back into the persistence
    // context, and Hibernate would drop the delete at flush.
    DataStructure parent = version.getDataStructure();
    if (parent.getModelLogicalUrn() != null
        && !modelRegistryGateway.holds(parent.getModelLogicalUrn())) {
      parent.setModelLogicalUrn(null);
    }
  }
}
