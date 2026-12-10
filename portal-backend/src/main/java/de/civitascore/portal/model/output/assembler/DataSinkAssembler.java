package de.civitascore.portal.model.output.assembler;

import de.civitascore.portal.mapper.DataSinkMapper;
import de.civitascore.portal.mapper.DataSinkTableMapper;
import de.civitascore.portal.mapper.DataStructureVersionMapper;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.output.DataSinkConfigurationOutputDTO;
import de.civitascore.portal.model.output.DataSinkEntityTypeOutputDTO;
import de.civitascore.portal.model.output.DataSinkOutputDTO;
import de.civitascore.portal.model.output.DataSinkStatus;
import de.civitascore.portal.model.output.DataSinkTableOutputDTO;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.service.DataSinkDefinitions;
import de.civitascore.portal.service.GoverningVersionLookup;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Assembler for Data storages ({@link DataSink}) with their tables and entity types. The status
 * comes from the rows; the Data structure version of a table from the storage's definition in Model
 * Forge, resolved to the {@link de.civitascore.portal.model.entity.DataStructureVersion} it pins.
 */
@Component
@RequiredArgsConstructor
public class DataSinkAssembler implements BaseAssembler<DataSink, DataSinkOutputDTO> {

  private final DataSinkMapper dataSinkMapper;
  private final DataSinkTableMapper dataSinkTableMapper;
  private final DataSinkDefinitions dataSinkDefinitions;
  private final GoverningVersionLookup governingVersions;
  private final DataStructureVersionMapper dataStructureVersionMapper;
  private final LayerRepository layerRepository;

  @Override
  public DataSinkOutputDTO mapToBaseDto(DataSink entity) {
    return dataSinkMapper.toOutput(entity);
  }

  @Override
  public DataSinkOutputDTO enrichDto(DataSinkOutputDTO dto, DataSink entity) {
    dto.setStatus(statusOf(entity.isActive(), entity.isProvisioned()));
    dto.setInUseByPipeline(!entity.getPipelines().isEmpty());
    dto.setInUseByLayer(layerRepository.existsByTableDataSinkId(entity.getId()));
    Map<UUID, String> elements = dataSinkDefinitions.elementsById(entity);
    DataSinkConfigurationOutputDTO configuration = new DataSinkConfigurationOutputDTO();
    configuration.setTables(
        entity.getTables().stream()
            .sorted(Comparator.comparing(DataSinkTable::getName))
            .map(table -> toOutput(table, elements.get(table.getId())))
            .toList());
    configuration.setEntityTypes(
        toEntityTypeOutput(
            entity,
            entity.getEntityTypes().stream()
                .sorted(Comparator.comparing(DataSinkEntityType::getEntityType))
                .toList(),
            elements));
    dto.setConfiguration(configuration);
    return dto;
  }

  private List<DataSinkEntityTypeOutputDTO> toEntityTypeOutput(
      DataSink sink, List<DataSinkEntityType> types, Map<UUID, String> elements) {
    return types.stream()
        .map(type -> {
          DataSinkEntityTypeOutputDTO dto = new DataSinkEntityTypeOutputDTO();
          dto.setId(type.getId());
          dto.setCreatedAt(type.getCreatedAt());
          dto.setModifiedAt(type.getModifiedAt());
          dto.setDataSinkId(sink.getId());
          dto.setEntityType(type.getEntityType());
          dto.setStatus(statusOf(sink.isActive(), type.isProvisioned()));
          String element = elements.get(type.getId());
          if (element != null) {
            dto.setElement(element);
            governingVersions
                .governing(element)
                .map(dataStructureVersionMapper::toSummary)
                .ifPresent(dto::setDataStructureVersion);
          }
          return dto;
        })
        .toList();
  }

  private DataSinkTableOutputDTO toOutput(DataSinkTable table, String element) {
    DataSinkTableOutputDTO dto = dataSinkTableMapper.toOutput(table);
    dto.setStatus(
        statusOf(table.isActive() && table.getDataSink().isActive(), table.isProvisioned()));
    dto.setInUseByLayer(layerRepository.existsByTableId(table.getId()));
    if (element != null) {
      dto.setElement(element);
      governingVersions
          .governing(element)
          .map(dataStructureVersionMapper::toSummary)
          .ifPresent(dto::setDataStructureVersion);
    }
    return dto;
  }

  private static DataSinkStatus statusOf(boolean active, boolean provisioned) {
    if (!active) {
      return DataSinkStatus.SCHEDULED_FOR_DELETION;
    }
    return provisioned ? DataSinkStatus.PROVISIONED : DataSinkStatus.CONFIGURED;
  }
}
