package de.civitascore.portal.service;

import de.civitascore.configadapter.model.dataset.NgsiLdCoreTerms;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.input.DataSinkEntityTypeInputDTO;
import de.civitascore.portal.repository.DataSinkEntityTypeRepository;
import de.civitascore.portal.service.DataSinkDefinitions.EntityTypeDefinition;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * The entity types of an NGSI_LD Data storage. The Data structure version of an entity type lives
 * in the storage's definition in Model Forge, its state in a {@link DataSinkEntityType} row whose
 * id is the entity type's id there. A Dataset writes one entity type with one version, so an entity
 * type is fixed once it exists.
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

  private final DataSinkEntityTypeRepository dataSinkEntityTypeRepository;
  private final DataSinkDefinitions dataSinkDefinitions;
  private final DataStructureReferences dataStructureReferences;

  /**
   * @throws InvalidInputException if the name is no valid entity type or a term of the NGSI-LD core
   *     context
   */
  private static void requireValidEntityType(String entityType, String resource, String field) {
    if (entityType == null || !ENTITY_TYPE_PATTERN.matcher(entityType).matches()) {
      throw new InvalidInputException(
          resource,
          field,
          "entityType must start with a letter and contain only letters, digits and underscores,"
              + " at most 63 characters");
    }
    if (NgsiLdCoreTerms.isCoreTerm(entityType)) {
      // The NGSI-LD core context defines the name and would give the type its own IRI.
      throw new InvalidInputException(
          resource,
          field,
          "entityType '%s' is a term of the NGSI-LD core context; choose another name"
              .formatted(entityType));
    }
  }

  /**
   * Applies the entity types of the storage's configuration to its rows: an entry without an id
   * adds an entity type, an entry with an id keeps it.
   *
   * @return the entity types of the definition to store, in the order of the list
   * @throws InvalidInputException if an entry names an entity type the storage does not have, two
   *     entries share an id, the entity type or element is not valid, an entry changes an entity
   *     type, or the list leaves one out
   * @throws UniqueConstraintViolationException if the storage has the entity type
   */
  public List<EntityTypeDefinition> apply(DataSink sink, List<DataSinkEntityTypeInputDTO> entries) {
    Map<UUID, DataSinkEntityType> rows = new HashMap<>();
    sink.getEntityTypes().forEach(type -> rows.put(type.getId(), type));
    Map<UUID, String> elements = dataSinkDefinitions.elementsById(sink);
    Set<String> names = new HashSet<>();
    Set<UUID> kept = new HashSet<>();
    List<EntityTypeDefinition> definition = new ArrayList<>();
    for (DataSinkEntityTypeInputDTO entry : entries) {
      DataSinkEntityType type;
      if (entry.getId() == null) {
        requireValidEntityType(entry.getEntityType(), ENTITY, "entityType");
        dataStructureReferences.requireUsable(entry.getElement(), ENTITY, "element");
        if (rows.values().stream()
            .anyMatch(existing -> existing.getEntityType().equals(entry.getEntityType()))) {
          throw new UniqueConstraintViolationException(
              "This Data storage already has the entity type '%s'"
                  .formatted(entry.getEntityType()));
        }
        type = add(sink, entry.getEntityType());
      } else {
        type = keep(rows.get(entry.getId()), elements.get(entry.getId()), entry, kept);
      }
      if (!names.add(type.getEntityType())) {
        throw new InvalidInputException(
            ENTITY,
            "entityType",
            "Two entries of the list name the entity type '%s'".formatted(type.getEntityType()));
      }
      definition.add(
          new EntityTypeDefinition(type.getId(), type.getEntityType(), entry.getElement()));
    }
    rows.values().stream()
        .filter(type -> !kept.contains(type.getId()))
        .findFirst()
        .ifPresent(type -> {
          throw new InvalidInputException(
              ENTITY,
              type.getId(),
              "Removing an entity type is not supported; the list must keep entity type '%s'"
                  .formatted(type.getEntityType()));
        });
    return definition;
  }

  private static DataSinkEntityType keep(
      DataSinkEntityType type, String element, DataSinkEntityTypeInputDTO entry, Set<UUID> kept) {
    if (type == null) {
      throw new InvalidInputException(
          ENTITY,
          entry.getId(),
          "'%s' is not an entity type of the Data storage".formatted(entry.getId()));
    }
    if (!kept.add(type.getId())) {
      throw new InvalidInputException(
          ENTITY,
          type.getId(),
          "Two entries of the list name entity type '%s'".formatted(type.getId()));
    }
    if (!type.getEntityType().equals(entry.getEntityType())
        || !Objects.equals(element, entry.getElement())) {
      throw new InvalidInputException(
          ENTITY,
          type.getId(),
          "Changing an entity type or its Data structure version is not supported; add a new"
              + " entity type");
    }
    return type;
  }

  private DataSinkEntityType add(DataSink sink, String entityType) {
    DataSinkEntityType type = new DataSinkEntityType();
    type.setDataSet(sink.getDataSet());
    type.setDataSink(sink);
    type.setEntityType(entityType);
    sink.getEntityTypes().add(type);
    return dataSinkEntityTypeRepository.save(type);
  }
}
