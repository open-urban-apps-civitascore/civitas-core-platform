package de.civitascore.portal.model.output.assembler;

import de.civitascore.portal.mapper.DataSinkMapper;
import de.civitascore.portal.mapper.DataStructureVersionMapper;
import de.civitascore.portal.model.datasink.DataSinkConfigurationOutput;
import de.civitascore.portal.model.datasink.FrostSinkPort;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.model.output.DataSinkOutputDTO;
import de.civitascore.portal.model.output.FrostConfigurationOutput;
import de.civitascore.portal.model.output.NgsiLdConfigurationOutput;
import de.civitascore.portal.model.output.PostgisConfigurationOutput;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.service.GoverningVersionLookup;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.owasp.encoder.Encode;
import org.springframework.stereotype.Component;

/**
 * Assembler for converting {@link DataSink} entities to {@link DataSinkOutputDTO}. Participates in
 * the template method pattern defined by {@link BaseAssembler}.
 *
 * <p>{@link #enrichDto} resolves the type-specific configuration (read back from the Model Forge
 * registry via the sink's {@code configurationUrn} pin):
 *
 * <ul>
 *   <li>FROST — sets a {@link FrostConfigurationOutput} with the referenced target structure.
 *   <li>POSTGIS — builds a {@link PostgisConfigurationOutput} with the table name, the referenced
 *       element URN, and the {@link de.civitascore.portal.model.entity.DataStructureVersion} that
 *       URN pins.
 *   <li>NGSI_LD — the element URN with its pinned {@link
 *       de.civitascore.portal.model.entity.DataStructureVersion}, the entity type and the
 *       notification allowlist.
 * </ul>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DataSinkAssembler implements BaseAssembler<DataSink, DataSinkOutputDTO> {

  private final DataSinkMapper dataSinkMapper;
  private final ModelRegistryGateway modelRegistryGateway;
  private final GoverningVersionLookup governingVersions;
  private final DataStructureVersionMapper dataStructureVersionMapper;
  private final LayerRepository layerRepository;

  /** {@inheritDoc} Delegates to the {@link DataSinkMapper} for basic field mapping. */
  @Override
  public DataSinkOutputDTO mapToBaseDto(DataSink entity) {
    return dataSinkMapper.toOutput(entity);
  }

  /**
   * {@inheritDoc} Resolves the type-specific {@code configuration} object from the registry-stored
   * configuration document and the two derived usage flags.
   */
  @Override
  public DataSinkOutputDTO enrichDto(DataSinkOutputDTO dto, DataSink entity) {
    dto.setInUseByPipeline(!entity.getPipelines().isEmpty());
    dto.setInUseByLayer(layerRepository.existsByDataSinkId(entity.getId()));

    if (entity.getDataSinkType() == null) {
      return dto;
    }

    dto.setConfiguration(buildConfiguration(entity, fetchConfiguration(entity)));
    dto.setConfigurationUrn(entity.getConfigurationUrn());
    return dto;
  }

  /**
   * Converts a DataSink entity back to its input DTO for PATCH operations. The current
   * configuration is read from the registry (an empty map when none is stored, e.g. FROST sinks,
   * satisfying the input's not-null constraint).
   */
  public DataSinkInputDTO toInput(DataSink entity) {
    DataSinkInputDTO input = dataSinkMapper.toInput(entity);
    Map<String, Object> configuration = fetchConfiguration(entity);
    input.setConfiguration(configuration != null ? configuration : new HashMap<>());
    return input;
  }

  /**
   * Reads the sink's configuration document back from the registry; {@code null} when no
   * configuration is stored (e.g. FROST sinks).
   *
   * <p>The {@code connectionType} discriminator is <b>synthetic</b>: {@link
   * de.civitascore.portal.service.DataSinkService} derives it from {@code dataSinkType} and stamps
   * it into the payload on write so the document satisfies {@code datasink.schema.json}'s {@code
   * oneOf}. It is not user-authored configuration, so it is stripped here — symmetric to the write
   * — leaving {@code configuration} as pure host content. Without this, a PATCH would reconstitute
   * the current configuration (via {@link #toInput}) with {@code connectionType} included, and
   * {@code DataSinkService.validateFrostConfiguration} (which requires an exact {@code {element}}
   * key set) would reject the unchanged FROST config with a 400.
   */
  private Map<String, Object> fetchConfiguration(DataSink entity) {
    if (entity.getConfigurationUrn() == null) {
      return null;
    }
    return modelRegistryGateway
        .fetchPayload(entity.getConfigurationUrn())
        .map(ModelRegistryGateway.RegistryDocument::content)
        .map(content -> {
          // Defensive copy: the registry read is mutable, but a stubbed Map.of(...) is not.
          Map<String, Object> hostContent = new HashMap<>(content);
          hostContent.remove("connectionType");
          return hostContent;
        })
        .orElse(null);
  }

  private DataSinkConfigurationOutput buildConfiguration(DataSink entity, Map<String, Object> raw) {
    return switch (entity.getDataSinkType()) {
      case FROST -> buildFrostConfiguration(raw);
      case POSTGIS -> buildPostgisConfiguration(raw);
      case NGSI_LD -> buildNgsiLdConfiguration(raw);
    };
  }

  private NgsiLdConfigurationOutput buildNgsiLdConfiguration(Map<String, Object> raw) {
    NgsiLdConfigurationOutput output = new NgsiLdConfigurationOutput();
    if (raw == null) {
      return output;
    }
    if (raw.get("element") instanceof String element) {
      output.setElement(element);
      governingVersions
          .governing(element)
          .map(dataStructureVersionMapper::toSummary)
          .ifPresent(output::setDataStructureVersion);
    }
    if (raw.get("entityType") instanceof String entityType) {
      output.setEntityType(entityType);
    }
    if (raw.get("notificationAllowlist") instanceof List<?> allowlist) {
      output.setNotificationAllowlist(
          allowlist.stream().filter(String.class::isInstance).map(String.class::cast).toList());
    }
    return output;
  }

  /**
   * The stored configuration is a free document, so the port arrives as text. A value outside the
   * closed set is left unset rather than passed on: the editor would offer it for selection, and
   * the deploy engine rejects it anyway.
   */
  private FrostConfigurationOutput buildFrostConfiguration(Map<String, Object> raw) {
    FrostConfigurationOutput output = new FrostConfigurationOutput();
    if (raw == null) {
      return output;
    }
    if (raw.get("element") instanceof String element) {
      output.setElement(element);
    }
    if (raw.get("port") instanceof String port) {
      try {
        output.setPort(FrostSinkPort.of(port));
      } catch (IllegalArgumentException e) {
        log.warn("DataSink carries an unknown FROST port {}", Encode.forJava(port));
      }
    }
    return output;
  }

  /**
   * The nested {@code dataStructureVersion} resolves {@code element} to the portal entity it pins,
   * a mapping only the backend can make. It stays unset for an element no stored version carries.
   */
  private PostgisConfigurationOutput buildPostgisConfiguration(Map<String, Object> raw) {
    PostgisConfigurationOutput output = new PostgisConfigurationOutput();
    if (raw == null) {
      return output;
    }
    output.setTableName((String) raw.get("tableName"));
    if (raw.get("element") instanceof String element) {
      output.setElement(element);
      governingVersions
          .governing(element)
          .map(dataStructureVersionMapper::toSummary)
          .ifPresent(output::setDataStructureVersion);
    }
    return output;
  }
}
