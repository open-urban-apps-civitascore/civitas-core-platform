package de.civitascore.portal.service;

import de.civitascore.portal.mapper.LayerMapper;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.entity.Style;
import de.civitascore.portal.model.input.LayerInputDTO;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.repository.StyleRepository;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Service for managing {@link Layer} entities nested under a parent {@link DataSet}. Handles
 * dataset-scoped access and relationship resolution for the table, default Style, and alternative
 * Styles.
 */
@Slf4j
@Service
public class LayerService extends DataSetOwnedService<Layer, LayerInputDTO> {

  private final LayerRepository layerRepository;
  private final LayerMapper layerMapper;
  private final DataSetRepository dataSetRepository;
  private final DataSinkTableRepository dataSinkTableRepository;
  private final StyleRepository styleRepository;

  public LayerService(
      LayerRepository layerRepository,
      LayerMapper layerMapper,
      DataSetRepository dataSetRepository,
      DataSinkTableRepository dataSinkTableRepository,
      StyleRepository styleRepository,
      DataSetMutationGuard dataSetMutationGuard) {
    super(dataSetMutationGuard);
    this.layerRepository = layerRepository;
    this.layerMapper = layerMapper;
    this.dataSetRepository = dataSetRepository;
    this.dataSinkTableRepository = dataSinkTableRepository;
    this.styleRepository = styleRepository;
  }

  @Override
  protected LayerRepository getRepository() {
    return layerRepository;
  }

  @Override
  protected LayerMapper getMapper() {
    return layerMapper;
  }

  @Override
  protected String getEntityName() {
    return Layer.class.getSimpleName();
  }

  /**
   * Rejects saves that would create a duplicate layerName within the same dataset. The dataset is
   * the scope GeoServer publishes into — one workspace and one datastore per dataset, addressing
   * feature types by layer name alone — so two sinks of one dataset cannot carry the same layer
   * name even though they are distinct parents.
   *
   * @throws UniqueConstraintViolationException (409) if another Layer with the same layerName
   *     exists in the dataset
   */
  @Override
  protected Layer preSave(Layer entity) {
    layerRepository
        .findByDataSetIdAndLayerName(entity.getDataSet().getId(), entity.getLayerName())
        .filter(existing -> !existing.getId().equals(entity.getId()))
        .ifPresent(_ -> {
          throw new UniqueConstraintViolationException(
              getEntityName(),
              "layerName",
              entity.getLayerName(),
              "dataSetId",
              entity.getDataSet().getId().toString());
        });
    return super.preSave(entity);
  }

  /** Leaving both bounding boxes null lets GeoServer compute the extent. */
  @Override
  protected LayerInputDTO preProcessCreateInput(LayerInputDTO input) {
    LayerInputDTO guarded = super.preProcessCreateInput(input);
    validateBboxConsistency(guarded);
    return guarded;
  }

  @Override
  protected LayerInputDTO preProcessUpdateInput(LayerInputDTO input, Layer existingEntity) {
    LayerInputDTO guarded = super.preProcessUpdateInput(input, existingEntity);
    validateBboxConsistency(guarded);
    return guarded;
  }

  private void validateBboxConsistency(LayerInputDTO input) {
    if ((input.getNativeBoundingBox() == null) != (input.getLatLonBoundingBox() == null)) {
      throw new InvalidInputException(
          getEntityName(),
          "nativeBoundingBox",
          "nativeBoundingBox and latLonBoundingBox must be set together or both be null");
    }
  }

  /**
   * Resolves the parent dataset, the table, default Style, and alternative Styles from the input
   * DTO, and links the Layer to the dataset's API that publishes Layers.
   *
   * @throws ResourceNotFoundException if the dataset, a table of the dataset, or any referenced
   *     Style is not found
   * @throws InvalidInputException if the table is scheduled for deletion, or the dataset has no API
   *     that publishes Layers
   */
  @Override
  protected Layer postConvertToEntity(Layer entity, LayerInputDTO input) {
    Optional.ofNullable(input.getDataSetId())
        .flatMap(dataSetRepository::findById)
        .ifPresentOrElse(
            entity::setDataSet,
            () -> {
              throw new ResourceNotFoundException(
                  DataSet.class.getSimpleName(), input.getDataSetId());
            });

    DataSinkTable table =
        Optional.ofNullable(input.getTableId())
            .flatMap(dataSinkTableRepository::findById)
            .filter(found -> entity.getDataSet().getId().equals(found.getDataSet().getId()))
            .orElseThrow(() ->
                new ResourceNotFoundException(
                    DataSinkTable.class.getSimpleName(), input.getTableId()));
    if (!table.isActive() || !table.getDataSink().isActive()) {
      throw new InvalidInputException(
          getEntityName(),
          "tableId",
          "Table '%s' is scheduled for deletion at the next release".formatted(table.getName()));
    }
    entity.setTable(table);
    entity.setNamedApi(publishingApiOf(entity.getDataSet()));

    if (input.getDefaultStyleId() != null) {
      Style defaultStyle =
          styleRepository
              .findById(input.getDefaultStyleId())
              .orElseThrow(() ->
                  new ResourceNotFoundException(
                      Style.class.getSimpleName(), input.getDefaultStyleId()));
      entity.setDefaultStyle(defaultStyle);
    } else {
      entity.setDefaultStyle(null);
    }

    entity.setAlternativeStyles(resolveAlternativeStyles(input.getAlternativeStyleIds()));

    validateStyleOwnership(entity);

    return super.postConvertToEntity(entity, input);
  }

  private NamedApi publishingApiOf(DataSet dataSet) {
    return NamedApiRules.layerPublishingApi(dataSet.getNamedApis())
        .orElseThrow(() ->
            new InvalidInputException(
                getEntityName(),
                "namedApis",
                "The dataset has no named API that publishes Layers; add one first"));
  }

  private void validateStyleOwnership(Layer entity) {
    UUID dataSetId = entity.getDataSet().getId();

    if (entity.getDefaultStyle() != null
        && !dataSetId.equals(entity.getDefaultStyle().getDataSet().getId())) {
      throw new InvalidInputException(
          getEntityName(),
          "defaultStyleId",
          "defaultStyle must belong to the same dataset as the Layer");
    }

    entity.getAlternativeStyles().stream()
        .filter(style -> !dataSetId.equals(style.getDataSet().getId()))
        .findFirst()
        .ifPresent(_ -> {
          throw new InvalidInputException(
              getEntityName(),
              "alternativeStyleIds",
              "all alternativeStyles must belong to the same dataset as the Layer");
        });
  }

  private Set<Style> resolveAlternativeStyles(List<UUID> styleIds) {
    if (styleIds == null || styleIds.isEmpty()) {
      return new HashSet<>();
    }

    List<Style> found = styleRepository.findAllById(styleIds);

    Set<UUID> foundIds = found.stream().map(Style::getId).collect(Collectors.toSet());
    Set<UUID> missingIds =
        styleIds.stream().filter(id -> !foundIds.contains(id)).collect(Collectors.toSet());

    if (!missingIds.isEmpty()) {
      throw new ResourceNotFoundException(
          Style.class.getSimpleName(), missingIds.iterator().next());
    }

    return new HashSet<>(found);
  }
}
