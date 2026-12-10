package de.civitascore.portal.service;

import de.civitascore.configadapter.model.dataset.NgsiLdCoreTerms;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.input.DataSinkEntityTypeInputDTO;
import de.civitascore.portal.repository.DataSinkEntityTypeRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.service.DataSinkDefinitions.EntityTypeDefinition;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for the entity types of an NGSI_LD Data storage. The Data structure version of an entity
 * type lives in the storage's definition in Model Forge, its state in a {@link DataSinkEntityType}
 * row. A Dataset writes one entity type with one version, so the version is fixed. A sink node
 * selects an entity type; a type it selects that the storage does not have yet is added when the
 * Pipeline is saved.
 */
@Service
@RequiredArgsConstructor
public class DataSinkEntityTypeService {

  private static final String ENTITY = DataSinkEntityType.class.getSimpleName();

  /**
   * An NGSI-LD entity type is a short term: the term in the {@code @context} and part of the entity
   * IDs the Data storage builds ({@code urn:ngsi-ld:<type>:<value>}).
   */
  private static final Pattern ENTITY_TYPE_PATTERN = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,62}");

  private final DataSinkRepository dataSinkRepository;
  private final DataSinkEntityTypeRepository dataSinkEntityTypeRepository;
  private final DataSetMutationGuard dataSetMutationGuard;
  private final DataSinkDefinitions dataSinkDefinitions;
  private final DataStructureReferences dataStructureReferences;

  /**
   * @throws InvalidInputException if the name is no valid entity type or a term of the NGSI-LD core
   *     context
   */
  public static void requireValidEntityType(String entityType, String resource, String field) {
    if (entityType == null || !ENTITY_TYPE_PATTERN.matcher(entityType).matches()) {
      throw new InvalidInputException(
          resource,
          field,
          "entityType must start with a letter and contain only letters, digits and underscores,"
              + " at most 63 characters");
    }
    if (NgsiLdCoreTerms.isCoreTerm(entityType)) {
      // W-4: the NGSI-LD core context defines the name and would give the type its own IRI.
      throw new InvalidInputException(
          resource,
          field,
          "entityType '%s' is a term of the NGSI-LD core context; choose another name"
              .formatted(entityType));
    }
  }

  /** The entity types of the storage, sorted by name. */
  @Transactional(readOnly = true)
  public List<DataSinkEntityType> findAll(UUID dataSetId, UUID dataSinkId) {
    return findStorage(dataSetId, dataSinkId).getEntityTypes().stream()
        .sorted(Comparator.comparing(DataSinkEntityType::getEntityType))
        .toList();
  }

  /**
   * @throws ResourceNotFoundException if it is not an entity type of the storage in the dataset
   */
  @Transactional(readOnly = true)
  public DataSinkEntityType findOwned(UUID dataSetId, UUID dataSinkId, UUID entityTypeId) {
    findStorage(dataSetId, dataSinkId);
    return dataSinkEntityTypeRepository
        .findById(entityTypeId)
        .filter(type -> type.getDataSink().getId().equals(dataSinkId))
        .orElseThrow(() -> new ResourceNotFoundException(ENTITY, entityTypeId));
  }

  /**
   * @throws ResourceNotFoundException if the storage is not a storage of the dataset
   * @throws InvalidInputException if the storage is not NGSI_LD, or the entity type or element is
   *     not valid
   * @throws ResourceInUseException if the storage is scheduled for deletion
   * @throws UniqueConstraintViolationException if the storage has the entity type
   */
  @Transactional
  public DataSinkEntityType create(
      UUID dataSetId, UUID dataSinkId, DataSinkEntityTypeInputDTO input) {
    DataSink sink = findStorage(dataSetId, dataSinkId);
    dataSetMutationGuard.requireMutable(sink, "create " + ENTITY);
    if (sink.getDataSinkType() != DataSinkType.NGSI_LD) {
      throw new InvalidInputException(
          ENTITY, "dataSinkId", "Only an NGSI_LD Data storage has entity types");
    }
    if (!sink.isActive()) {
      throw new ResourceInUseException(
          DataSink.class.getSimpleName(),
          dataSinkId,
          "The Data storage is scheduled for deletion at the next release");
    }
    requireValidEntityType(input.getEntityType(), ENTITY, "entityType");
    if (sink.getEntityTypes().stream()
        .anyMatch(type -> type.getEntityType().equals(input.getEntityType()))) {
      throw new UniqueConstraintViolationException(
          "This Data storage already has the entity type '%s'".formatted(input.getEntityType()));
    }
    dataStructureReferences.requireUsable(input.getElement(), ENTITY, "element");
    DataSinkEntityType created =
        add(sink, Map.of(input.getEntityType(), input.getElement())).getFirst();
    return dataSinkEntityTypeRepository.save(created);
  }

  private List<DataSinkEntityType> add(DataSink sink, Map<String, String> elementByEntityType) {
    List<EntityTypeDefinition> definitions =
        new ArrayList<>(dataSinkDefinitions.entityTypesOf(sink));
    List<DataSinkEntityType> added = new ArrayList<>();
    elementByEntityType.forEach((entityType, element) -> {
      DataSinkEntityType type = new DataSinkEntityType();
      type.setDataSet(sink.getDataSet());
      type.setDataSink(sink);
      type.setEntityType(entityType);
      sink.getEntityTypes().add(type);
      added.add(type);
      definitions.add(new EntityTypeDefinition(entityType, element));
    });
    dataSinkDefinitions.storeEntityTypes(sink, definitions);
    return added;
  }

  private DataSink findStorage(UUID dataSetId, UUID dataSinkId) {
    return dataSinkRepository
        .findByIdWithRelations(dataSinkId)
        .filter(sink -> sink.getDataSet().getId().equals(dataSetId))
        .orElseThrow(
            () -> new ResourceNotFoundException(DataSink.class.getSimpleName(), dataSinkId));
  }
}
