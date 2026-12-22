package de.civitascore.portal.mapper;

import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.output.DataSinkTableOutputDTO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.mapstruct.ReportingPolicy;

/**
 * MapStruct mapper for converting a {@link DataSinkTable} to its {@link DataSinkTableOutputDTO}.
 * The service creates and changes tables itself, and the Data structure version lives in the
 * storage definition in Model Forge, so the assembler sets it.
 */
@Mapper(
    componentModel = "spring",
    nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE,
    unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface DataSinkTableMapper {

  @Mapping(target = "dataSetId", source = "dataSet.id")
  @Mapping(target = "dataSinkId", source = "dataSink.id")
  @Mapping(target = "element", ignore = true)
  @Mapping(target = "status", ignore = true)
  DataSinkTableOutputDTO toOutput(DataSinkTable entity);
}
