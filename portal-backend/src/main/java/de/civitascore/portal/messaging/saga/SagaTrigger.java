package de.civitascore.portal.messaging.saga;

import com.fasterxml.jackson.annotation.JsonInclude;
import de.civitascore.configadapter.model.dataset.Dashboard;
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
 * <p>The orchestrator provisions FROST project → APISIX routes (one per named API) → NiFi pipelines
 * on CREATE, runs targeted updates on UPDATE, tears down in reverse order on DELETE, and tears down
 * only the ingest/consumer-access layer (pipeline + route) on UNRELEASE while leaving the
 * data-holding sink intact.
 *
 * <p>{@code datasinks} holds the active Data sinks. CREATE also removes the storage of the {@code
 * pendingUnprovisionDatasinks}; DELETE removes the storage of every Data sink in {@code datasinks},
 * which then holds the pending ones too.
 *
 * <p>{@code staticName} is the readable SQL schema of the dataset (PostGIS views, FROST dataset
 * schema). CORE generates it once and keeps it after a rename of the dataset.
 *
 * <p>{@code routeIds} is keyed by named-API slug so per-route infrastructure state is addressable
 * independently.
 *
 * <p>{@code DATASET_DASHBOARD_SYNC} carries only what the readable views and the dashboard service
 * need: the Data sinks (the dashboard step deletes the dashboard-service datasets of a sink that is
 * not in the list), the dashboards and the access lists. {@code DATASET_DASHBOARD_CLEANUP} carries
 * the id of a deleted dataset and the dashboard-service ids of its dashboards; its {@code sagaId}
 * lets the portal match the result to the cleanup it started.
 *
 * <p>{@code NON_NULL} is required because the saga orchestrator deserializes the JSON into {@code
 * Map<String, Object>} and calls {@code Map.copyOf()}, which rejects null values.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public sealed interface SagaTrigger
    permits SagaTrigger.DatasetCreate,
        SagaTrigger.DatasetUpdate,
        SagaTrigger.DatasetUnrelease,
        SagaTrigger.DatasetDelete,
        SagaTrigger.DatasetDashboardSync,
        SagaTrigger.DatasetDashboardCleanup {

  /** Dataset UUID used as the Kafka message key and for duplicate detection. */
  String datasetId();

  /** The saga type serialized into the JSON payload for the orchestrator. */
  SagaType sagaType();

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record DatasetCreate(
      SagaType sagaType,
      String datasetId,
      String datasetName,
      String staticName,
      String description,
      String projectId,
      List<DataSinkPayload> datasinks,
      List<DataSinkPayload> pendingUnprovisionDatasinks,
      List<LayerPayload> layers,
      List<StylePayload> styles,
      List<DataPipeline> dataPipelines,
      List<NamedApiPayload> namedApis,
      List<Dashboard> dashboards,
      List<String> deletedDashboardIds,
      List<String> editorGroupIds,
      List<String> datasetCreatorGroupIds,
      Map<String, Map<String, Object>> artifacts,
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
        String staticName,
        String description,
        String projectId,
        List<DataSinkPayload> datasinks,
        List<DataSinkPayload> pendingUnprovisionDatasinks,
        List<LayerPayload> layers,
        List<StylePayload> styles,
        List<DataPipeline> dataPipelines,
        List<NamedApiPayload> namedApis,
        List<Dashboard> dashboards,
        List<String> deletedDashboardIds,
        List<String> editorGroupIds,
        List<String> datasetCreatorGroupIds,
        Map<String, Map<String, Object>> artifacts,
        String releasedNgsiLdSlug) {
      return new DatasetCreate(
          SagaType.DATASET_CREATE,
          datasetId,
          datasetName,
          staticName,
          description,
          projectId,
          datasinks,
          pendingUnprovisionDatasinks,
          layers,
          styles,
          dataPipelines,
          namedApis,
          dashboards,
          deletedDashboardIds,
          editorGroupIds,
          datasetCreatorGroupIds,
          artifacts,
          releasedNgsiLdSlug);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record DatasetUpdate(
      SagaType sagaType,
      String datasetId,
      String datasetName,
      String staticName,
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
      List<Dashboard> dashboards,
      List<String> deletedDashboardIds,
      List<String> editorGroupIds,
      List<String> datasetCreatorGroupIds,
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
        String staticName,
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
        List<Dashboard> dashboards,
        List<String> deletedDashboardIds,
        List<String> editorGroupIds,
        List<String> datasetCreatorGroupIds,
        Map<String, Map<String, Object>> artifacts) {
      return new DatasetUpdate(
          SagaType.DATASET_UPDATE,
          datasetId,
          datasetName,
          staticName,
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
          dashboards,
          deletedDashboardIds,
          editorGroupIds,
          datasetCreatorGroupIds,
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
      List<NamedApiPayload> namedApis,
      List<String> dashboardIds)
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
        List<NamedApiPayload> namedApis,
        List<String> dashboardIds) {
      return new DatasetUnrelease(
          SagaType.DATASET_UNRELEASE,
          datasetId,
          routeIds,
          serviceId,
          pipelineIds,
          namedApis,
          dashboardIds);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record DatasetDelete(
      SagaType sagaType,
      String datasetId,
      String staticName,
      String projectId,
      String frostBaseUrl,
      Map<String, String> routeIds,
      String serviceId,
      List<String> pipelineIds,
      List<DataSinkPayload> datasinks,
      List<NamedApiPayload> namedApis,
      List<String> dashboardIds)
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
        String staticName,
        String projectId,
        String frostBaseUrl,
        Map<String, String> routeIds,
        String serviceId,
        List<String> pipelineIds,
        List<DataSinkPayload> datasinks,
        List<NamedApiPayload> namedApis,
        List<String> dashboardIds) {
      return new DatasetDelete(
          SagaType.DATASET_DELETE,
          datasetId,
          staticName,
          projectId,
          frostBaseUrl,
          routeIds,
          serviceId,
          pipelineIds,
          datasinks,
          namedApis,
          dashboardIds);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record DatasetDashboardSync(
      SagaType sagaType,
      String datasetId,
      String datasetName,
      String staticName,
      String projectId,
      List<DataSinkPayload> datasinks,
      List<Dashboard> dashboards,
      List<String> deletedDashboardIds,
      List<String> editorGroupIds,
      List<String> datasetCreatorGroupIds,
      Map<String, Map<String, Object>> artifacts)
      implements SagaTrigger {

    public DatasetDashboardSync {
      if (sagaType != SagaType.DATASET_DASHBOARD_SYNC) {
        throw new IllegalArgumentException(
            "DatasetDashboardSync requires sagaType=DATASET_DASHBOARD_SYNC, got " + sagaType);
      }
      Objects.requireNonNull(datasetId, "datasetId");
    }

    public static DatasetDashboardSync of(
        String datasetId,
        String datasetName,
        String staticName,
        String projectId,
        List<DataSinkPayload> datasinks,
        List<Dashboard> dashboards,
        List<String> deletedDashboardIds,
        List<String> editorGroupIds,
        List<String> datasetCreatorGroupIds,
        Map<String, Map<String, Object>> artifacts) {
      return new DatasetDashboardSync(
          SagaType.DATASET_DASHBOARD_SYNC,
          datasetId,
          datasetName,
          staticName,
          projectId,
          datasinks,
          dashboards,
          deletedDashboardIds,
          editorGroupIds,
          datasetCreatorGroupIds,
          artifacts);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  record DatasetDashboardCleanup(
      SagaType sagaType, String sagaId, String datasetId, List<String> dashboardIds)
      implements SagaTrigger {

    public DatasetDashboardCleanup {
      if (sagaType != SagaType.DATASET_DASHBOARD_CLEANUP) {
        throw new IllegalArgumentException(
            "DatasetDashboardCleanup requires sagaType=DATASET_DASHBOARD_CLEANUP, got " + sagaType);
      }
      Objects.requireNonNull(sagaId, "sagaId");
      Objects.requireNonNull(datasetId, "datasetId");
    }

    public static DatasetDashboardCleanup of(
        String sagaId, String datasetId, List<String> dashboardIds) {
      return new DatasetDashboardCleanup(
          SagaType.DATASET_DASHBOARD_CLEANUP, sagaId, datasetId, dashboardIds);
    }
  }
}
