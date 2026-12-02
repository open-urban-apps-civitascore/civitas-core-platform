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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A register run removes the Superset objects that CORE no longer has. */
class SupersetSagaHandlerCleanupTest {

  private static final String DATASET_ID = "0b6b8f6e-4a43-4f63-9a3e-2f4b7c1d9e10";

  private SupersetResourceClient client;
  private SupersetSagaHandler handler;

  @BeforeEach
  void setUp() {
    SupersetSession session = mock(SupersetSession.class);
    when(session.isAuthenticated()).thenReturn(true);
    client = mock(SupersetResourceClient.class);
    handler = new SupersetSagaHandler(session, client);
    when(client.findFrostDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    when(client.updateDatasetDefinition(anyInt(), anyString(), anyString(), anyString(), isNull()))
        .thenReturn(true);
    when(client.syncDatasetEditors(anyInt(), anyList())).thenReturn(true);
  }

  @Test
  void register_deletesTheSupersetDatasetOfARemovedSink() {
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID))
        .thenReturn(Map.of("measurements", 11, "removed_table", 12));

    SagaCommandResult result = handler.doHandle(register(Map.of()));

    assertEquals("STEP_COMPLETED", result.type(), result.error());
    verify(client).deleteDataset(12);
    verify(client, never()).deleteDataset(11);
  }

  @Test
  void register_deletesTheFrostDatasetsWhenTheFrostSinkIsGone() {
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of("measurements", 11));
    when(client.findFrostDatasetsByCivitasId(DATASET_ID))
        .thenReturn(Map.of("Observations", 31, "Things", 32));

    SagaCommandResult result = handler.doHandle(register(Map.of()));

    assertEquals("STEP_COMPLETED", result.type(), result.error());
    verify(client).deleteDataset(31);
    verify(client).deleteDataset(32);
    verify(client, never()).deleteDataset(11);
  }

  @Test
  void register_deletesTheDashboardsThatWereDeletedInCore() {
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of("measurements", 11));

    SagaCommandResult result =
        handler.doHandle(register(Map.of("deletedDashboardIds", List.of("41", "42"))));

    assertEquals("STEP_COMPLETED", result.type(), result.error());
    verify(client).deleteDashboardAndUnusedCharts(41);
    verify(client).deleteDashboardAndUnusedCharts(42);
  }

  @Test
  void doHandle_withCommand_startsTheRateLimitBudgetOfTheStep() {
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of("measurements", 11));

    handler.doHandle(register(Map.of()));

    verify(client).startRateLimitBudget("msg-1");
  }

  @Test
  void register_withDeletedDashboardWithoutSupersetId_deletesItByCoreId() {
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of("measurements", 11));
    String coreDashboardId = "5d1c8a4e-2f3b-4c6d-9e8f-0a1b2c3d4e5f";

    SagaCommandResult result =
        handler.doHandle(register(Map.of("deletedDashboardIds", List.of("41", coreDashboardId))));

    assertEquals("STEP_COMPLETED", result.type(), result.error());
    verify(client).deleteDashboardAndUnusedCharts(41);
    verify(client).deleteDashboardByUuid(coreDashboardId);
  }

  @Test
  void register_rejectsADeletedDashboardIdThatIsNotANumber() {
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of("measurements", 11));

    assertThrows(
        SagaApiException.class,
        () -> handler.doHandle(register(Map.of("deletedDashboardIds", List.of("abc")))));

    verify(client, never()).deleteDashboardAndUnusedCharts(anyInt());
  }

  private static SagaCommandMessage register(Map<String, Object> extra) {
    Map<String, Object> payload = new HashMap<>();
    payload.put("datasetId", DATASET_ID);
    payload.put("datasetName", "Air quality");
    payload.put("staticName", "air_quality_7c1d9e10");
    payload.put(
        "datasinks",
        List.of(Map.of("type", "POSTGIS", "configuration", Map.of("tableName", "measurements"))));
    payload.putAll(extra);
    return new SagaCommandMessage(
        "EXECUTE_STEP",
        "msg-1",
        "saga-1",
        "register-superset",
        "superset",
        "REGISTER_DATASET",
        payload);
  }
}
