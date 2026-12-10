package de.civitascore.portal.service;

import de.civitascore.portal.configuration.NgsiLdProperties;
import de.civitascore.portal.mapper.DataSinkMapper;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.input.DataSinkConfigurationInputDTO;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.service.removal.DataSinkChange;
import de.civitascore.portal.service.removal.DataSinkRemovalService;
import de.civitascore.portal.service.removal.RemovalNotConfirmedException;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for the Data storages ({@link DataSink}) of a {@link DataSet}: at most one per type. A
 * storage is created without a Pipeline; Pipelines link it through their {@code dataSinkIds} (see
 * {@link PipelineService}). Its definition lives in Model Forge (see {@link DataSinkDefinitions});
 * its configuration lists the tables of a POSTGIS storage ({@link DataSinkTableService}) or the
 * entity types of an NGSI_LD storage ({@link DataSinkEntityTypeService}).
 *
 * <p>A storage that waits for the next release to remove it stays readable with its status.
 */
@Slf4j
@Service
public class DataSinkService extends DataSetOwnedService<DataSink, DataSinkInputDTO> {

  private final DataSinkRepository dataSinkRepository;
  private final DataSinkMapper dataSinkMapper;
  private final DataSetRepository dataSetRepository;
  private final NgsiLdProperties ngsiLdProperties;
  private final DataSinkRemovalService dataSinkRemovalService;
  private final DataSinkDefinitions dataSinkDefinitions;
  private final DataSinkTableService dataSinkTableService;
  private final DataSinkEntityTypeService dataSinkEntityTypeService;

  public DataSinkService(
      DataSinkRepository dataSinkRepository,
      DataSinkMapper dataSinkMapper,
      DataSetRepository dataSetRepository,
      DataSetMutationGuard dataSetMutationGuard,
      NgsiLdProperties ngsiLdProperties,
      DataSinkRemovalService dataSinkRemovalService,
      DataSinkDefinitions dataSinkDefinitions,
      DataSinkTableService dataSinkTableService,
      DataSinkEntityTypeService dataSinkEntityTypeService) {
    super(dataSetMutationGuard);
    this.dataSinkRepository = dataSinkRepository;
    this.dataSinkMapper = dataSinkMapper;
    this.dataSetRepository = dataSetRepository;
    this.ngsiLdProperties = ngsiLdProperties;
    this.dataSinkRemovalService = dataSinkRemovalService;
    this.dataSinkDefinitions = dataSinkDefinitions;
    this.dataSinkTableService = dataSinkTableService;
    this.dataSinkEntityTypeService = dataSinkEntityTypeService;
  }

  @Override
  protected DataSinkRepository getRepository() {
    return dataSinkRepository;
  }

  @Override
  protected DataSinkMapper getMapper() {
    return dataSinkMapper;
  }

  @Override
  protected String getEntityName() {
    return DataSink.class.getSimpleName();
  }

  @Override
  public Optional<DataSink> findById(UUID id) {
    return dataSinkRepository.findByIdWithRelations(id);
  }

  /**
   * A new NGSI_LD storage needs the NGSI-LD feature, and a Dataset has one storage per type. A
   * storage that waits for its removal counts: the PostGIS schema, the FROST project and the
   * NGSI-LD tenant belong to the Dataset, so old and new would share them.
   *
   * @throws InvalidInputException if the type is NGSI_LD and NGSI-LD is disabled
   * @throws UniqueConstraintViolationException if the Dataset has a storage of the type
   */
  @Override
  protected DataSinkInputDTO preProcessCreateInput(DataSinkInputDTO input) {
    if (input.getDataSinkType() == DataSinkType.NGSI_LD && !ngsiLdProperties.enabled()) {
      throw new InvalidInputException(
          "DataSink",
          "dataSinkType",
          "NGSI-LD is not enabled on this platform; an NGSI_LD data sink cannot be created");
    }
    requireFitsType(input.getDataSinkType(), input);
    DataSinkInputDTO guarded = super.preProcessCreateInput(input);
    dataSinkRepository.findByDataSetId(guarded.getDataSetId()).stream()
        .filter(sibling -> sibling.getDataSinkType() == guarded.getDataSinkType())
        .findFirst()
        .ifPresent(sibling -> {
          throw new UniqueConstraintViolationException(duplicateTypeMessage(sibling));
        });
    return guarded;
  }

  private static String duplicateTypeMessage(DataSink sibling) {
    if (sibling.getState() == DataSinkState.PENDING_UNPROVISION) {
      return "The %s Data storage of this dataset is scheduled for deletion; release the dataset"
              .formatted(sibling.getDataSinkType())
          + " first, then create a new one";
    }
    return "This dataset already has a %s Data storage".formatted(sibling.getDataSinkType());
  }

  /**
   * @throws ResourceNotFoundException if the dataset is not found
   */
  @Override
  protected DataSink postConvertToEntity(DataSink entity, DataSinkInputDTO input) {
    DataSet dataSet =
        Optional.ofNullable(input.getDataSetId())
            .flatMap(dataSetRepository::findById)
            .orElseThrow(() ->
                new ResourceNotFoundException(DataSet.class.getSimpleName(), input.getDataSetId()));
    entity.setDataSet(dataSet);
    return super.postConvertToEntity(entity, input);
  }

  /**
   * A replace keeps the type, and a storage scheduled for deletion cannot change.
   *
   * @throws InvalidInputException if the type changes or the configuration does not fit the type
   * @throws ResourceInUseException if the storage is scheduled for deletion
   */
  @Override
  protected DataSinkInputDTO preProcessUpdateInput(DataSinkInputDTO input, DataSink existing) {
    DataSinkInputDTO guarded = super.preProcessUpdateInput(input, existing);
    if (!existing.isActive()) {
      throw new ResourceInUseException(
          getEntityName(),
          existing.getId(),
          "The Data storage is scheduled for deletion at the next release");
    }
    if (input.getDataSinkType() != existing.getDataSinkType()) {
      throw new InvalidInputException(
          getEntityName(), "dataSinkType", "The type of a Data storage cannot change");
    }
    requireFitsType(existing.getDataSinkType(), input);
    return guarded;
  }

  private static void requireFitsType(DataSinkType type, DataSinkInputDTO input) {
    DataSinkConfigurationInputDTO configuration = configurationOf(input);
    if (type != DataSinkType.POSTGIS && !configuration.getTables().isEmpty()) {
      throw new InvalidInputException(
          "DataSink", "configuration", "Only a POSTGIS Data storage has tables");
    }
    if (type != DataSinkType.NGSI_LD && !configuration.getEntityTypes().isEmpty()) {
      throw new InvalidInputException(
          "DataSink", "configuration", "Only an NGSI_LD Data storage has entity types");
    }
  }

  private static DataSinkConfigurationInputDTO configurationOf(DataSinkInputDTO input) {
    return input.getConfiguration() == null
        ? new DataSinkConfigurationInputDTO()
        : input.getConfiguration();
  }

  /**
   * Applies the configuration to the rows and stores the definition, which needs the storage's id.
   */
  @Override
  protected DataSink postSave(DataSink saved, DataSinkInputDTO input) {
    DataSinkConfigurationInputDTO configuration = configurationOf(input);
    switch (saved.getDataSinkType()) {
      case POSTGIS ->
          dataSinkDefinitions.store(
              saved, dataSinkTableService.apply(saved, configuration.getTables()));
      case NGSI_LD ->
          dataSinkDefinitions.storeEntityTypes(
              saved, dataSinkEntityTypeService.apply(saved, configuration.getEntityTypes()));
      case FROST -> dataSinkDefinitions.store(saved, List.of());
    }
    return super.postSave(saved, input);
  }

  /** Does not confirm data loss; see {@link #deleteById(UUID, boolean)}. */
  @Override
  @Transactional
  public void deleteById(UUID id) {
    deleteById(id, false);
  }

  /**
   * {@link #deleteById(UUID, boolean)} for a storage of the dataset in the path.
   *
   * @throws ResourceNotFoundException if the storage does not exist or belongs to another dataset
   */
  @Transactional
  public void delete(UUID dataSetId, UUID id, boolean confirmDataLoss) {
    findOwned(dataSetId, id);
    deleteById(id, confirmDataLoss);
  }

  /**
   * Deletes the storage with its tables and Layers, and with the APIs it is the last backing
   * storage of (see {@link DataSinkRemovalService}). A provisioned storage stays as
   * PENDING_UNPROVISION until the next release removes it.
   *
   * @param confirmDataLoss whether the caller accepts that stored data goes
   * @throws ResourceInUseException if a Pipeline still links the storage, or the storage is already
   *     scheduled for deletion
   * @throws RemovalNotConfirmedException if the delete removes stored data and {@code
   *     confirmDataLoss} is not set
   */
  @Transactional
  public void deleteById(UUID id, boolean confirmDataLoss) {
    DataSink sink = preProcessDelete(id);
    dataSinkRemovalService.apply(
        dataSinkRemovalService.prepare(DataSinkChange.deleteDataSink(sink), confirmDataLoss));
  }

  @Override
  protected void onDelete(DataSink entity) {
    if (!entity.isActive()) {
      throw new ResourceInUseException(
          getEntityName(),
          entity.getId(),
          "The Data storage is already scheduled for deletion at the next release");
    }
  }
}
