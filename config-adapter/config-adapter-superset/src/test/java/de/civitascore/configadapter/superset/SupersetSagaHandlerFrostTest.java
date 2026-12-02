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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FROST datasets use the catalog of the CORE connection; their SQL names the FROST catalog. */
class SupersetSagaHandlerFrostTest {

  private static final String DATASET_ID = "0b6b8f6e-4a43-4f63-9a3e-2f4b7c1d9e10";
  private static final String STATIC_NAME = "air_quality_7c1d9e10";
  private static final String CONNECTION_CATALOG = "geodata";

  private SupersetResourceClient client;
  private SupersetSagaHandler handler;

  @BeforeEach
  void setUp() {
    SupersetSession session = mock(SupersetSession.class);
    when(session.isAuthenticated()).thenReturn(true);
    client = mock(SupersetResourceClient.class);
    handler = new SupersetSagaHandler(session, client);
    when(client.findPostgisDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    when(client.syncDatasetEditors(anyInt(), anyList())).thenReturn(true);
  }

  @Test
  void register_withReleasedFrostDataset_updatesWithConnectionCatalog() {
    // The first release made the 7 FROST datasets; this is a later saga for the same dataset.
    Map<String, Integer> existing = new HashMap<>();
    int id = 100;
    for (String view :
        List.of(
            "things_scoped",
            "datastreams_scoped",
            "observations_scoped",
            "sensors_scoped",
            "locations_scoped",
            "features_scoped",
            "hist_locations_scoped")) {
      existing.put(view, id++);
    }
    when(client.findFrostDatasetsByCivitasId(DATASET_ID)).thenReturn(existing);
    when(client.updateDatasetDefinition(
            anyInt(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn(true);

    SagaCommandResult result = handler.doHandle(register());

    assertEquals("STEP_COMPLETED", result.type(), result.error());
    verify(client)
        .updateDatasetDefinition(
            eq(102),
            eq(CONNECTION_CATALOG),
            eq(STATIC_NAME),
            eq("Air quality — Observations (12)"),
            eq("SELECT * FROM sensordata." + STATIC_NAME + ".observations_scoped"));
    verify(client, times(7))
        .updateDatasetDefinition(
            anyInt(),
            eq(CONNECTION_CATALOG),
            eq(STATIC_NAME),
            anyString(),
            startsWith("SELECT * FROM sensordata."));
    verify(client, never())
        .createDataset(anyString(), anyString(), anyString(), anyString(), anyMap(), anyList());
  }

  @Test
  void register_withNewFrostDataset_createsWithConnectionCatalog() {
    when(client.findFrostDatasetsByCivitasId(DATASET_ID)).thenReturn(Map.of());
    when(client.createDataset(
            anyString(), anyString(), anyString(), anyString(), anyMap(), anyList()))
        .thenReturn(7);

    SagaCommandResult result = handler.doHandle(register());

    assertEquals("STEP_COMPLETED", result.type(), result.error());
    verify(client, times(7))
        .createDataset(
            eq(CONNECTION_CATALOG),
            eq(STATIC_NAME),
            anyString(),
            startsWith("SELECT * FROM sensordata."),
            anyMap(),
            anyList());
  }

  private static SagaCommandMessage register() {
    Map<String, Object> payload = new HashMap<>();
    payload.put("datasetId", DATASET_ID);
    payload.put("datasetName", "Air quality");
    payload.put("staticName", STATIC_NAME);
    payload.put("projectId", "12");
    payload.put("datasinks", List.of(Map.of("type", "FROST")));
    return new SagaCommandMessage(
        "EXECUTE_STEP",
        "msg-1",
        "saga-2",
        "register-superset",
        "superset",
        "REGISTER_DATASET",
        payload);
  }
}
