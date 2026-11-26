package de.civitascore.portal.mapper;

import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.input.DataSetInputDTO;
import de.civitascore.portal.model.input.DataSetMetaInputDTO;
import de.civitascore.portal.model.input.NamedApiInputDTO;
import de.civitascore.portal.model.output.DataSetOutputDTO;
import de.civitascore.portal.model.output.NamedApiOutputDTO;
import de.civitascore.portal.model.output.summary.DataSetSummaryDTO;
import org.mapstruct.AfterMapping;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.mapstruct.ReportingPolicy;

/**
 * MapStruct mapper for converting between {@link DataSetInputDTO}, {@link DataSetOutputDTO}, and
 * {@link DataSet}.
 */
@Mapper(
    componentModel = "spring",
    nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE,
    uses = {
      DataPoolMapper.class,
    },
    unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface DataSetMapper extends DtoMapper<DataSetInputDTO, DataSetOutputDTO, DataSet> {
  @Mapping(target = "pipelines", ignore = true)
  @Mapping(target = "projectId", ignore = true)
  @Mapping(target = "frostBaseUrl", ignore = true)
  @Mapping(target = "serviceId", ignore = true)
  @Mapping(target = "publicUrl", ignore = true)
  @Mapping(target = "pipelineIds", ignore = true)
  @Mapping(target = "pendingSagaType", ignore = true)
  @Mapping(target = "provisioned", ignore = true)
  @Mapping(target = "assignments", ignore = true)
  // namedApis is reconciled by DataSetService.postConvertToEntity (slug-keyed replace).
  @Mapping(target = "namedApis", ignore = true)
  @Mapping(target = "dataPool", ignore = true)
  @Override
  DataSet toEntity(DataSetInputDTO input);

  @Mapping(target = "createdBy", ignore = true)
  @Mapping(source = "dataPool", target = "datapool")
  @Override
  DataSetOutputDTO toOutput(DataSet entity);

  @Mapping(target = "assignments", ignore = true)
  @Mapping(target = "namedApis", ignore = true)
  @Mapping(source = "dataPool.id", target = "datapoolId")
  @Override
  DataSetInputDTO toInput(DataSet entity);

  // Reset to null so the PATCH reconciler can distinguish "field omitted" from "field present".
  @AfterMapping
  default void nullOutNamedApisAfterToInput(@MappingTarget DataSetInputDTO dto) {
    dto.setNamedApis(null);
  }

  @Mapping(target = "assignments", ignore = true)
  @Mapping(source = "dataPool.id", target = "datapoolId")
  DataSetMetaInputDTO toMetaInput(DataSet entity);

  @Mapping(target = "namedApis", ignore = true)
  @Mapping(target = "datapoolId", ignore = true)
  @Mapping(target = "datapoolIdPresent", ignore = true)
  DataSetInputDTO toUpdateInput(DataSetMetaInputDTO meta);

  // The datapoolId setter marks the field present, so an unconditional copy would turn an omitted
  // datapoolId into an explicit clear.
  @AfterMapping
  default void copyDatapoolIdIfPresent(
      DataSetMetaInputDTO meta, @MappingTarget DataSetInputDTO input) {
    if (meta.isDatapoolIdPresent()) {
      input.setDatapoolId(meta.getDatapoolId());
    }
  }

  DataSetSummaryDTO toSummary(DataSet entity);

  @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.SET_TO_NULL)
  @Mapping(target = "pipelines", ignore = true)
  @Mapping(target = "assignments", ignore = true)
  @Mapping(target = "projectId", ignore = true)
  @Mapping(target = "frostBaseUrl", ignore = true)
  @Mapping(target = "serviceId", ignore = true)
  @Mapping(target = "publicUrl", ignore = true)
  @Mapping(target = "pipelineIds", ignore = true)
  @Mapping(target = "pendingSagaType", ignore = true)
  @Mapping(target = "provisioned", ignore = true)
  @Mapping(target = "namedApis", ignore = true)
  @Mapping(target = "dataPool", ignore = true)
  @Override
  void updateEntity(@MappingTarget DataSet entity, DataSetInputDTO input);

  @Mapping(target = "id", ignore = true)
  @Mapping(target = "createdAt", ignore = true)
  @Mapping(target = "modifiedAt", ignore = true)
  @Mapping(target = "createdBy", ignore = true)
  @Mapping(target = "modifiedBy", ignore = true)
  @Mapping(target = "dataSet", ignore = true)
  @Mapping(target = "routeId", ignore = true)
  NamedApi toNamedApiEntity(NamedApiInputDTO dto);

  // previewUrl and links are built by DataSetAssembler since they depend on configuration.
  @Mapping(target = "previewUrl", ignore = true)
  @Mapping(target = "links", ignore = true)
  NamedApiOutputDTO toNamedApiOutputDto(NamedApi entity);
}
