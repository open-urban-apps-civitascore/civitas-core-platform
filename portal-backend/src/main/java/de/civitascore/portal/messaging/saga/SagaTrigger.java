package de.civitascore.portal.messaging.saga;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.civitascore.configadapter.model.dataset.DataPipeline;
import de.civitascore.configadapter.model.saga.SagaType;
import de.civitascore.portal.model.saga.DataSinkPayload;
import de.civitascore.portal.model.saga.LayerPayload;
import de.civitascore.portal.model.saga.NamedApiPayload;
import de.civitascore.portal.model.saga.StylePayload;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Typed saga trigger payloads sent to the orchestrator topic. Each record carries {@code sagaType}
 * as an explicit field so Jackson serializes it into the flat JSON that the saga orchestrator (the
 * config-adapter service) consumes and resolves via {@code SagaType.valueOf(sagaTypeStr)}.
 *
 * <p>The permitted subtypes map 1:1 to {@link SagaType} variants. Construct via the static {@code
 * of(...)} factories; the canonical constructors enforce that the supplied {@code sagaType} matches
 * the variant and that {@code datasetId} is non-null.
 *
 * <p>The orchestrator provisions FROST project → APISIX routes (one per named API) → Redpanda
 * pipelines on CREATE, runs targeted updates on UPDATE, tears down in reverse order on DELETE, and
 * tears down only the ingest/consumer-access layer (pipeline + route) on UNRELEASE while leaving
 * the data-holding sink intact.
 *
 * <p>{@code datasinks} holds the active Data sinks. CREATE also removes the storage of the {@code
 * pendingUnprovisionDatasinks}; DELETE removes the storage of every Data sink in {@code datasinks},
 * which then holds the pending ones too.
 *
 * <p>{@code routeIds} is keyed by named-API slug so per-route infrastructure state is addressable
 * independently.
 *
 * <p>{@code NON_NULL} is required because the saga orchestrator deserializes the JSON into {@code
 * Map<String, Object>} and calls {@code Map.copyOf()}, which rejects null values.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public sealed interface SagaTrigger
    permits SagaTrigger.DatasetCreate,
        SagaTrigger.DatasetUpdate,
        SagaTrigger.DatasetUnrelease,
        SagaTrigger.DatasetDelete {

  /** Dataset UUID used as the Kafka message key and for duplicate detection. */
  String datasetId();

  /** The saga type serialized into the JSON payload for the orchestrator. */
  SagaType sagaType();

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record DatasetCreate(
      SagaType sagaType,
      String datasetId,
      String datasetName,
      String description,
      String projectId,
      List<DataSinkPayload> datasinks,
      List<DataSinkPayload> pendingUnprovisionDatasinks,
      List<LayerPayload> layers,
      List<StylePayload> styles,
      List<DataPipeline> dataPipelines,
      List<NamedApiPayload> namedApis,
      Map<String, Map<String, Object>> artifacts,
      // the slug of the NGSI_LD named API at the last release; another slug now deletes its
      // subscriptions
      String releasedNgsiLdSlug)
      implements SagaTrigger {

    public DatasetCreate {
      if (sagaType != SagaType.DATASET_CREATE) {
        throw new IllegalArgumentException(
            "DatasetCreate requires sagaType=DATASET_CREATE, got " + sagaType);
      }
      Objects.requireNonNull(datasetId, "datasetId");
    }

    public static DatasetCreate of(
        String datasetId,
        String datasetName,
        String description,
        String projectId,
        List<DataSinkPayload> datasinks,
        List<DataSinkPayload> pendingUnprovisionDatasinks,
        List<LayerPayload> layers,
        List<StylePayload> styles,
        List<DataPipeline> dataPipelines,
        List<NamedApiPayload> namedApis,
        Map<String, Map<String, Object>> artifacts,
        String releasedNgsiLdSlug) {
      return new DatasetCreate(
          SagaType.DATASET_CREATE,
          datasetId,
          datasetName,
          description,
          projectId,
          datasinks,
          pendingUnprovisionDatasinks,
          layers,
          styles,
          dataPipelines,
          namedApis,
          artifacts,
          releasedNgsiLdSlug);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record DatasetUpdate(
      SagaType sagaType,
      String datasetId,
      String datasetName,
      String description,
      String projectId,
      Map<String, String> routeIds,
      String serviceId,
      List<String> pipelineIds,
      List<DataSinkPayload> datasinks,
      List<LayerPayload> layers,
      List<StylePayload> styles,
      List<DataPipeline> dataPipelines,
      List<NamedApiPayload> namedApis,
      Map<String, Map<String, Object>> artifacts)
      implements SagaTrigger {

    public DatasetUpdate {
      if (sagaType != SagaType.DATASET_UPDATE) {
        throw new IllegalArgumentException(
            "DatasetUpdate requires sagaType=DATASET_UPDATE, got " + sagaType);
      }
      Objects.requireNonNull(datasetId, "datasetId");
    }

    public static DatasetUpdate of(
        String datasetId,
        String datasetName,
        String description,
        String projectId,
        Map<String, String> routeIds,
        String serviceId,
        List<String> pipelineIds,
        List<DataSinkPayload> datasinks,
        List<LayerPayload> layers,
        List<StylePayload> styles,
        List<DataPipeline> dataPipelines,
        List<NamedApiPayload> namedApis,
        Map<String, Map<String, Object>> artifacts) {
      return new DatasetUpdate(
          SagaType.DATASET_UPDATE,
          datasetId,
          datasetName,
          description,
          projectId,
          routeIds,
          serviceId,
          pipelineIds,
          datasinks,
          layers,
          styles,
          dataPipelines,
          namedApis,
          artifacts);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record DatasetUnrelease(
      SagaType sagaType,
      String datasetId,
      Map<String, String> routeIds,
      String serviceId,
      List<String> pipelineIds,
      List<NamedApiPayload> namedApis)
      implements SagaTrigger {

    public DatasetUnrelease {
      if (sagaType != SagaType.DATASET_UNRELEASE) {
        throw new IllegalArgumentException(
            "DatasetUnrelease requires sagaType=DATASET_UNRELEASE, got " + sagaType);
      }
      Objects.requireNonNull(datasetId, "datasetId");
    }

    public static DatasetUnrelease of(
        String datasetId,
        Map<String, String> routeIds,
        String serviceId,
        List<String> pipelineIds,
        List<NamedApiPayload> namedApis) {
      return new DatasetUnrelease(
          SagaType.DATASET_UNRELEASE, datasetId, routeIds, serviceId, pipelineIds, namedApis);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record DatasetDelete(
      SagaType sagaType,
      String datasetId,
      String projectId,
      String frostBaseUrl,
      Map<String, String> routeIds,
      String serviceId,
      List<String> pipelineIds,
      List<DataSinkPayload> datasinks,
      List<NamedApiPayload> namedApis)
      implements SagaTrigger {

    public DatasetDelete {
      if (sagaType != SagaType.DATASET_DELETE) {
        throw new IllegalArgumentException(
            "DatasetDelete requires sagaType=DATASET_DELETE, got " + sagaType);
      }
      Objects.requireNonNull(datasetId, "datasetId");
    }

    public static DatasetDelete of(
        String datasetId,
        String projectId,
        String frostBaseUrl,
        Map<String, String> routeIds,
        String serviceId,
        List<String> pipelineIds,
        List<DataSinkPayload> datasinks,
        List<NamedApiPayload> namedApis) {
      return new DatasetDelete(
          SagaType.DATASET_DELETE,
          datasetId,
          projectId,
          frostBaseUrl,
          routeIds,
          serviceId,
          pipelineIds,
          datasinks,
          namedApis);
    }
  }
}
