/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.superset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Compensation deletes only what the compensated register run created. */
class SupersetSagaHandlerCompensationTest {

  private static final String DATASET_ID = "0b6b8f6e-4a43-4f63-9a3e-2f4b7c1d9e10";

  private SupersetResourceClient client;
  private SupersetSagaHandler handler;

  @BeforeEach
  void setUp() {
    SupersetSession session = mock(SupersetSession.class);
    when(session.isAuthenticated()).thenReturn(true);
    client = mock(SupersetResourceClient.class);
    handler = new SupersetSagaHandler(session, client);
  }

  @Test
  void register_recordsOnlyCreatedResourcesForCompensation() {
    // A re-release: the PostGIS dataset (11) and dashboard 21 exist from the earlier release.
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of("measurements", 11));
    when(client.findFrostDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    when(client.updateDatasetDefinition(eq(11), anyString(), anyString(), anyString(), isNull()))
        .thenReturn(true);
    when(client.syncDatasetEditors(anyInt(), anyList())).thenReturn(true);
    when(client.syncDashboardAccess(
            eq(21), anyString(), any(), anyList(), anyList(), anyBoolean(), any()))
        .thenReturn(true);
    when(client.createDashboard(
            eq("dash-new"), anyString(), any(), anyList(), anyList(), anyBoolean(), any()))
        .thenReturn(22);

    SagaCommandResult result =
        handler.doHandle(
            command(
                "EXECUTE_STEP",
                "REGISTER_DATASET",
                Map.of(
                    "datasetId",
                    DATASET_ID,
                    "datasetName",
                    "Air quality",
                    "staticName",
                    "air_quality_7c1d9e10",
                    "datasinks",
                    List.of(
                        Map.of(
                            "type",
                            "POSTGIS",
                            "configuration",
                            Map.of("tableName", "measurements"))),
                    "dashboards",
                    List.of(
                        dashboard("dash-old", "urn:old", "21"),
                        dashboard("dash-new", "urn:new", null)),
                    "artifacts",
                    Map.of("urn:old", Map.of("title", "Old"), "urn:new", Map.of("title", "New")))));

    assertEquals(List.of(22), result.compensationData().get("dashboardIds"));
    assertFalse(result.compensationData().containsKey("datasetIds"));
  }

  @Test
  void register_writesTheCorePublicationStateToSuperset() {
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    when(client.findFrostDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    when(client.syncDashboardAccess(
            eq(21), anyString(), any(), anyList(), anyList(), anyBoolean(), any()))
        .thenReturn(true);
    when(client.createDashboard(
            eq("dash-new"), anyString(), any(), anyList(), anyList(), anyBoolean(), any()))
        .thenReturn(22);

    handler.doHandle(
        command(
            "EXECUTE_STEP",
            "REGISTER_DATASET",
            Map.of(
                "datasetId",
                DATASET_ID,
                "dashboards",
                List.of(
                    dashboard("dash-old", "urn:old", "21"), dashboard("dash-new", "urn:new", null)),
                "artifacts",
                Map.of(
                    "urn:old",
                    Map.of("title", "Old", "released", true),
                    "urn:new",
                    Map.of("title", "New")))));

    verify(client)
        .syncDashboardAccess(
            eq(21), eq("Old"), any(), anyList(), anyList(), anyBoolean(), eq(Boolean.TRUE));
    // A model without the flag is a draft.
    verify(client)
        .createDashboard(
            eq("dash-new"),
            eq("New"),
            any(),
            anyList(),
            anyList(),
            anyBoolean(),
            eq(Boolean.FALSE));
  }

  @Test
  void register_doesNotRecordAnAdoptedDashboardForCompensation() {
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    when(client.findFrostDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    // The platform lost the id, but Superset has the dashboard under the CORE dashboard id.
    when(client.findDashboardByUuid("dash-1")).thenReturn(31);
    when(client.syncDashboardAccess(
            eq(31), anyString(), any(), anyList(), anyList(), anyBoolean(), any()))
        .thenReturn(true);

    SagaCommandResult result =
        handler.doHandle(
            command(
                "EXECUTE_STEP",
                "REGISTER_DATASET",
                Map.of(
                    "datasetId",
                    DATASET_ID,
                    "dashboards",
                    List.of(dashboard("dash-1", "urn:1", null)),
                    "artifacts",
                    Map.of("urn:1", Map.of("title", "One")))));

    assertFalse(result.compensationData().containsKey("dashboardIds"));
    verify(client, never())
        .createDashboard(
            anyString(), anyString(), any(), anyList(), anyList(), anyBoolean(), any());
  }

  @Test
  void deregister_asCompensation_deletesOnlyRecordedResources() {
    handler.doHandle(
        command(
            "COMPENSATE_STEP",
            "DEREGISTER_DATASET",
            Map.of("datasetId", DATASET_ID, "datasetIds", List.of(7), "dashboardIds", List.of(9))));

    verify(client).deleteDataset(7);
    verify(client).deleteDashboardAndUnusedCharts(9);
    verify(client, never()).findPostgisDatasetsByCivitasId(anyString());
    verify(client, never()).findFrostDatasetsByCivitasId(anyString());
  }

  /**
   * A sync creates dashboard A and fails on dashboard B, so CORE never gets the Superset id of A.
   * CORE then sends the CORE id of A, which is the UUID of the Superset dashboard.
   */
  @Test
  void handle_whenSyncFailsAfterCreatingADashboard_laterStepsDeleteItByCoreId() {
    String dashboardA = "5d1c8a4e-2f3b-4c6d-9e8f-0a1b2c3d4e5f";
    String dashboardB = "6e2d9b5f-3a4c-4d7e-8f90-1b2c3d4e5f60";
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    when(client.findFrostDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    when(client.createDashboard(
            eq(dashboardA), anyString(), any(), anyList(), anyList(), anyBoolean(), any()))
        .thenReturn(31);
    when(client.createDashboard(
            eq(dashboardB), anyString(), any(), anyList(), anyList(), anyBoolean(), any()))
        .thenThrow(new SagaApiException("create dashboard failed: HTTP 422", 422));

    SagaCommandResult failed =
        handler.handle(
            command(
                "EXECUTE_STEP",
                "REGISTER_DATASET",
                Map.of(
                    "datasetId",
                    DATASET_ID,
                    "dashboards",
                    List.of(
                        dashboard(dashboardA, "urn:a", null), dashboard(dashboardB, "urn:b", null)),
                    "artifacts",
                    Map.of("urn:a", Map.of("title", "A"), "urn:b", Map.of("title", "B")))));
    assertEquals("STEP_FAILED", failed.type());

    // The user deleted A in CORE; the next sync and the delete of the dataset carry its CORE id.
    handler.doHandle(
        command(
            "EXECUTE_STEP",
            "REGISTER_DATASET",
            Map.of("datasetId", DATASET_ID, "deletedDashboardIds", List.of(dashboardA))));
    handler.doHandle(
        command(
            "EXECUTE_STEP",
            "DEREGISTER_DATASET",
            Map.of("datasetId", DATASET_ID, "dashboardIds", List.of(dashboardA, "32"))));

    verify(client, times(2)).deleteDashboardByUuid(dashboardA);
    verify(client).deleteDashboardAndUnusedCharts(32);
  }

  @Test
  void handle_whenRetriedAfterAPartialRegister_createsNoDuplicates() {
    // The first run creates the dataset of table a and fails on table b. The retry finds the
    // dataset of table a by the CORE dataset stamp and creates only the one of table b.
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID))
        .thenReturn(Map.of())
        .thenReturn(Map.of("table_a", 11));
    when(client.findFrostDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    when(client.createDataset(
            anyString(), anyString(), eq("table_a"), isNull(), anyMap(), anyList()))
        .thenReturn(11);
    when(client.createDataset(
            anyString(), anyString(), eq("table_b"), isNull(), anyMap(), anyList()))
        .thenThrow(new SagaApiException("create dataset failed: HTTP 503", 503))
        .thenReturn(12);
    when(client.updateDatasetDefinition(eq(11), anyString(), anyString(), anyString(), isNull()))
        .thenReturn(true);
    when(client.syncDatasetEditors(anyInt(), anyList())).thenReturn(true);
    Map<String, Object> payload =
        Map.of(
            "datasetId",
            DATASET_ID,
            "staticName",
            "air_quality_7c1d9e10",
            "datasinks",
            List.of(
                Map.of("type", "POSTGIS", "configuration", Map.of("tableName", "table_a")),
                Map.of("type", "POSTGIS", "configuration", Map.of("tableName", "table_b"))));

    SagaCommandResult first = handler.handle(command("EXECUTE_STEP", "REGISTER_DATASET", payload));
    SagaCommandResult second = handler.handle(command("EXECUTE_STEP", "REGISTER_DATASET", payload));

    assertEquals("STEP_FAILED", first.type());
    assertTrue(first.retryable());
    assertEquals("STEP_COMPLETED", second.type(), second.error());
    verify(client, times(1))
        .createDataset(anyString(), anyString(), eq("table_a"), isNull(), anyMap(), anyList());
    verify(client, times(2))
        .createDataset(anyString(), anyString(), eq("table_b"), isNull(), anyMap(), anyList());
    // Only what the second run created goes into its compensation data.
    assertEquals(List.of(12), second.compensationData().get("datasetIds"));
  }

  @Test
  void deregister_asDeleteStep_deletesEveryStampedDataset() {
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of("measurements", 11));
    when(client.findFrostDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of("things_scoped", 12));

    handler.doHandle(
        command("EXECUTE_STEP", "DEREGISTER_DATASET", Map.of("datasetId", DATASET_ID)));

    verify(client).deleteDataset(11);
    verify(client).deleteDataset(12);
  }

  private static Map<String, Object> dashboard(String id, String modelUrn, String externalId) {
    return externalId == null
        ? Map.of("id", id, "modelUrn", modelUrn)
        : Map.of("id", id, "modelUrn", modelUrn, "externalDashboardId", externalId);
  }

  private static SagaCommandMessage command(
      String type, String operation, Map<String, Object> payload) {
    return new SagaCommandMessage(
        type, "msg-1", "saga-1", "register-superset", "superset", operation, payload);
  }
}
