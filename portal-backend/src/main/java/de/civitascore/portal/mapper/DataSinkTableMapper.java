package de.civitascore.portal.mapper;

import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.input.DataSinkTableInputDTO;
import de.civitascore.portal.model.output.DataSinkTableOutputDTO;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.mapstruct.ReportingPolicy;

/**
 * MapStruct mapper for converting between {@link DataSinkTableInputDTO}, {@link
 * DataSinkTableOutputDTO}, and {@link DataSinkTable}. The Data structure version lives in the
 * storage definition in Model Forge, so the services set it.
 */
@Mapper(
    componentModel = "spring",
    nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE,
    unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface DataSinkTableMapper
    extends DtoMapper<DataSinkTableInputDTO, DataSinkTableOutputDTO, DataSinkTable> {

  @Mapping(target = "dataSet", ignore = true)
  @Mapping(target = "dataSink", ignore = true)
  @Mapping(target = "layers", ignore = true)
  @Override
  DataSinkTable toEntity(DataSinkTableInputDTO input);

  @Mapping(target = "dataSetId", source = "dataSet.id")
  @Mapping(target = "dataSinkId", source = "dataSink.id")
  @Mapping(target = "element", ignore = true)
  @Mapping(target = "status", ignore = true)
  @Override
  DataSinkTableOutputDTO toOutput(DataSinkTable entity);

  @Mapping(target = "element", ignore = true)
  @Override
  DataSinkTableInputDTO toInput(DataSinkTable entity);

  @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.SET_TO_NULL)
  @Mapping(target = "dataSet", ignore = true)
  @Mapping(target = "dataSink", ignore = true)
  @Mapping(target = "layers", ignore = true)
  @Override
  void updateEntity(@MappingTarget DataSinkTable entity, DataSinkTableInputDTO input);
}
