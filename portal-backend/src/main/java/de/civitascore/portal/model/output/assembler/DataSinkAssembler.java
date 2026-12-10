package de.civitascore.portal.model.output.assembler;

import de.civitascore.portal.mapper.DataSinkMapper;
import de.civitascore.portal.mapper.DataSinkTableMapper;
import de.civitascore.portal.mapper.DataStructureVersionMapper;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.output.DataSinkEntityTypeOutputDTO;
import de.civitascore.portal.model.output.DataSinkOutputDTO;
import de.civitascore.portal.model.output.DataSinkStatus;
import de.civitascore.portal.model.output.DataSinkTableOutputDTO;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.service.DataSinkDefinitions;
import de.civitascore.portal.service.GoverningVersionLookup;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    Map<String, String> elements = dataSinkDefinitions.elementsByName(entity);
    dto.setTables(
        entity.getTables().stream()
            .sorted(Comparator.comparing(DataSinkTable::getName))
            .map(table -> toOutput(table, elements.get(table.getName())))
            .toList());
    dto.setEntityTypes(
        toEntityTypeOutput(
            entity,
            entity.getEntityTypes().stream()
                .sorted(Comparator.comparing(DataSinkEntityType::getEntityType))
                .toList()));
    return dto;
  }

  /** The outputs of entity types of one storage, with one read of its definition. */
  public List<DataSinkEntityTypeOutputDTO> toEntityTypeOutput(
      DataSink sink, List<DataSinkEntityType> types) {
    if (types.isEmpty()) {
      return List.of();
    }
    Map<String, String> elements = new HashMap<>();
    dataSinkDefinitions
        .entityTypesOf(sink)
        .forEach(definition -> elements.put(definition.entityType(), definition.element()));
    return types.stream()
        .map(type -> {
          DataSinkEntityTypeOutputDTO dto = new DataSinkEntityTypeOutputDTO();
          dto.setId(type.getId());
          dto.setCreatedAt(type.getCreatedAt());
          dto.setModifiedAt(type.getModifiedAt());
          dto.setDataSinkId(sink.getId());
          dto.setEntityType(type.getEntityType());
          dto.setStatus(statusOf(sink.isActive(), type.isProvisioned()));
          String element = elements.get(type.getEntityType());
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

  /** The output of one table, with its Data structure version read from the storage definition. */
  public DataSinkTableOutputDTO toOutput(DataSinkTable table) {
    return toOutput(
        table, dataSinkDefinitions.elementsByName(table.getDataSink()).get(table.getName()));
  }

  /** The outputs of tables of one storage, with one read of its definition. */
  public List<DataSinkTableOutputDTO> toOutput(DataSink sink, List<DataSinkTable> tables) {
    Map<String, String> elements = dataSinkDefinitions.elementsByName(sink);
    return tables.stream().map(table -> toOutput(table, elements.get(table.getName()))).toList();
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
