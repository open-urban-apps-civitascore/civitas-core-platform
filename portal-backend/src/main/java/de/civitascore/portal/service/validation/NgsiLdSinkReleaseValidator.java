package de.civitascore.portal.service.validation;

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.UniqueConstraintViolationException;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Checks the active NGSI_LD sinks of a dataset before its release.
 *
 * <ul>
 *   <li>Each of them must name a data structure version that is AVAILABLE, with exactly the pinned
 *       URN (R-8). The broker, the guard plugin and the Pipeline load the {@code @context} of this
 *       URN, and the context endpoint serves only AVAILABLE versions. A dataset without a Pipeline
 *       gets no check from {@link PipelineClosureValidator}, so this check is necessary.
 *   <li>All NGSI_LD sinks of one entity type must use the same data structure version (spec D6).
 *       The save of a sink checks this too; no database constraint backs it, so the release checks
 *       it again.
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class NgsiLdSinkReleaseValidator {

  private static final String DATA_SINKS = "dataSinks";

  private final DataSinkRepository dataSinkRepository;
  private final DataStructureVersionRepository dataStructureVersionRepository;
  private final ModelRegistryGateway modelRegistryGateway;

  /**
   * Validates the active NGSI_LD sinks of the dataset. A removed sink waits for this release and
   * has no configuration left to check.
   *
   * @param dataSet the dataset to release
   * @throws InvalidInputException if an NGSI_LD sink names no AVAILABLE data structure version
   * @throws UniqueConstraintViolationException if two NGSI_LD sinks of one entity type use
   *     different data structure versions
   */
  public void validate(DataSet dataSet) {
    Map<String, String> elementByEntityType = new HashMap<>();
    for (DataSink sink :
        dataSinkRepository.findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE)) {
      if (sink.getDataSinkType() != DataSinkType.NGSI_LD) {
        continue;
      }
      Map<String, Object> configuration = configurationOf(sink);
      String entityType = stringOf(configuration, "entityType");
      String element = stringOf(configuration, "element");
      if (entityType == null || element == null) {
        throw new InvalidInputException(
            DATA_SINKS,
            dataSet.getId(),
            "An NGSI_LD DataSink of this dataset has no data structure version or no entity type."
                + " Configure the Data storage before the release");
      }
      if (!dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
          element, DataStructureVersionStatus.AVAILABLE)) {
        throw new InvalidInputException(
            DATA_SINKS,
            dataSet.getId(),
            ("The NGSI_LD DataSink of entityType '%s' uses a data structure version that is not"
                    + " AVAILABLE. Release the data structure version, or select an AVAILABLE"
                    + " version in the Data storage")
                .formatted(entityType));
      }
      String other = elementByEntityType.putIfAbsent(entityType, element);
      if (other != null && !other.equals(element)) {
        throw new UniqueConstraintViolationException(
            ("Two NGSI_LD DataSinks of this dataset use entityType '%s' with different data"
                    + " structure versions. All NGSI_LD DataSinks of one entity type must use the"
                    + " same data structure version")
                .formatted(entityType));
      }
    }
  }

  private Map<String, Object> configurationOf(DataSink sink) {
    if (sink.getConfigurationUrn() == null) {
      return Map.of();
    }
    return modelRegistryGateway
        .fetchPayload(sink.getConfigurationUrn())
        .map(ModelRegistryGateway.RegistryDocument::content)
        .orElse(Map.of());
  }

  private static String stringOf(Map<String, Object> configuration, String key) {
    return configuration.get(key) instanceof String text && !text.isBlank() ? text : null;
  }
}
