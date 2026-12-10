package de.civitascore.portal.messaging.saga;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;

/**
 * Typed representation of a saga result Kafka message payload. Used for both {@code SAGA_COMPLETED}
 * (infrastructure fields from the nested {@code result} object) and {@code SAGA_FAILED} (failure
 * details from the top-level message).
 *
 * <p>Field names match the JSON keys produced by the config-adapter orchestrator. Unknown fields
 * are ignored for forward compatibility. {@code routeIds} is keyed by named-API slug so per-route
 * infrastructure state is addressable independently.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SagaResultPayload(
    String datasetId,
    // SAGA_COMPLETED infrastructure fields
    String projectId,
    String baseUrl,
    Boolean projectDeleted,
    Map<String, String> routeIds,
    String serviceId,
    String publicUrl,
    List<String> pipelineIds,
    // SAGA_FAILED fields
    String failedStep,
    String error,
    Boolean compensated,
    Map<String, Object> pipelineStatus,
    List<DashboardResult> dashboards,
    // The dashboard step did not bring the dashboards to the dashboard service (completed and
    // failed results).
    Boolean dashboardSyncFailed,
    // Saga id; the portal sets it for a dashboard cleanup saga and matches the result with it.
    String sagaId,
    // The optional dashboard step of a delete saga failed; the dashboard service still holds the
    // objects of the deleted dataset.
    Boolean dashboardCleanupFailed,
    // SAGA_COMPLETED of a release: the slug of the released NGSI_LD named API
    String ngsiLdSlug,
    // SAGA_COMPLETED with dashboardSyncFailed: the error text of the failed dashboard step
    String dashboardSyncError) {
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record DashboardResult(String dashboardId, String externalDashboardId) {}

  public SagaResultPayload(
      String datasetId,
      String projectId,
      String baseUrl,
      Boolean projectDeleted,
      Map<String, String> routeIds,
      String serviceId,
      String publicUrl,
      List<String> pipelineIds,
      String failedStep,
      String error,
      Boolean compensated,
      Map<String, Object> pipelineStatus,
      List<DashboardResult> dashboards,
      Boolean dashboardSyncFailed,
      String sagaId,
      Boolean dashboardCleanupFailed,
      String ngsiLdSlug) {
    this(
        datasetId,
        projectId,
        baseUrl,
        projectDeleted,
        routeIds,
        serviceId,
        publicUrl,
        pipelineIds,
        failedStep,
        error,
        compensated,
        pipelineStatus,
        dashboards,
        dashboardSyncFailed,
        sagaId,
        dashboardCleanupFailed,
        ngsiLdSlug,
        null);
  }

  public SagaResultPayload(
      String datasetId,
      String projectId,
      String baseUrl,
      Boolean projectDeleted,
      Map<String, String> routeIds,
      String serviceId,
      String publicUrl,
      List<String> pipelineIds,
      String failedStep,
      String error,
      Boolean compensated,
      Map<String, Object> pipelineStatus,
      List<DashboardResult> dashboards,
      Boolean dashboardSyncFailed) {
    this(
        datasetId,
        projectId,
        baseUrl,
        projectDeleted,
        routeIds,
        serviceId,
        publicUrl,
        pipelineIds,
        failedStep,
        error,
        compensated,
        pipelineStatus,
        dashboards,
        dashboardSyncFailed,
        null,
        null,
        null);
  }

  public SagaResultPayload(
      String datasetId,
      String projectId,
      String baseUrl,
      Map<String, String> routeIds,
      String serviceId,
      String publicUrl,
      List<String> pipelineIds,
      String failedStep,
      String error,
      Boolean compensated,
      Map<String, Object> pipelineStatus,
      List<DashboardResult> dashboards) {
    this(
        datasetId,
        projectId,
        baseUrl,
        null,
        routeIds,
        serviceId,
        publicUrl,
        pipelineIds,
        failedStep,
        error,
        compensated,
        pipelineStatus,
        dashboards,
        null);
  }

  public SagaResultPayload(
      String datasetId,
      String projectId,
      String baseUrl,
      Map<String, String> routeIds,
      String serviceId,
      String publicUrl,
      List<String> pipelineIds,
      String failedStep,
      String error,
      Boolean compensated) {
    this(
        datasetId,
        projectId,
        baseUrl,
        null,
        routeIds,
        serviceId,
        publicUrl,
        pipelineIds,
        failedStep,
        error,
        compensated,
        null,
        null,
        null);
  }

  public SagaResultPayload(
      String datasetId,
      String projectId,
      String baseUrl,
      Map<String, String> routeIds,
      String serviceId,
      String publicUrl,
      List<String> pipelineIds,
      String failedStep,
      String error,
      Boolean compensated,
      Map<String, Object> pipelineStatus) {
    this(
        datasetId,
        projectId,
        baseUrl,
        routeIds,
        serviceId,
        publicUrl,
        pipelineIds,
        failedStep,
        error,
        compensated,
        pipelineStatus,
        null);
  }

  public SagaResultPayload(
      String datasetId,
      String projectId,
      String baseUrl,
      Boolean projectDeleted,
      Map<String, String> routeIds,
      String serviceId,
      String publicUrl,
      List<String> pipelineIds,
      String failedStep,
      String error,
      Boolean compensated,
      Map<String, Object> pipelineStatus) {
    this(
        datasetId,
        projectId,
        baseUrl,
        projectDeleted,
        routeIds,
        serviceId,
        publicUrl,
        pipelineIds,
        failedStep,
        error,
        compensated,
        pipelineStatus,
        null,
        null);
  }
}
