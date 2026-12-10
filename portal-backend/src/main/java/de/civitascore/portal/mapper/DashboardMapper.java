package de.civitascore.portal.mapper;

import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.input.DashboardInputDTO;
import de.civitascore.portal.model.output.DashboardOutputDTO;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.mapstruct.ReportingPolicy;

/** Maps dashboard input DTOs to the {@link Dashboard} entity and the entity to its output DTO. */
@Mapper(
    componentModel = "spring",
    nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE,
    unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface DashboardMapper
    extends DtoMapper<DashboardInputDTO, DashboardOutputDTO, Dashboard> {

  @Mapping(target = "dataSet", ignore = true)
  @Mapping(target = "active", ignore = true)
  @Mapping(target = "externalDashboardId", ignore = true)
  @Override
  Dashboard toEntity(DashboardInputDTO input);

  @Mapping(target = "dataSetId", source = "dataSet.id")
  @Mapping(target = "dataSetName", source = "dataSet.name")
  @Mapping(target = "dataPoolId", source = "dataSet.dataPool.id")
  @Mapping(target = "dataSetOpenDataAccess", source = "dataSet.openDataAccess")
  @Override
  DashboardOutputDTO toOutput(Dashboard entity);

  @Mapping(target = "dataSetId", source = "dataSet.id")
  @Override
  DashboardInputDTO toInput(Dashboard entity);

  @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.SET_TO_NULL)
  @Mapping(target = "dataSet", ignore = true)
  @Mapping(target = "active", ignore = true)
  @Mapping(target = "externalDashboardId", ignore = true)
  @Mapping(
      target = "released",
      nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
  @Mapping(
      target = "standaloneMode",
      nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
  @Mapping(
      target = "showFilters",
      nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
  @Mapping(
      target = "filterExpansion",
      nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
  @Override
  void updateEntity(@MappingTarget Dashboard entity, DashboardInputDTO input);
}
