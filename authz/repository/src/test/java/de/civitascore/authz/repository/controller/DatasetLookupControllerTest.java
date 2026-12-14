package de.civitascore.authz.repository.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.civitascore.authz.repository.model.dto.DashboardDatasetResponse;
import de.civitascore.authz.repository.model.dto.DatasetPoolResponse;
import de.civitascore.authz.repository.service.DashboardDatasetService;
import de.civitascore.authz.repository.service.DatasetPoolService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** The lookups OPA uses to resolve a schema or a dashboard to its CORE dataset. */
@WebMvcTest(controllers = {DatasetPoolController.class, DashboardDatasetController.class})
@ContextConfiguration(
    classes = {
      DatasetPoolController.class,
      DashboardDatasetController.class,
      ValidationExceptionHandler.class
    })
class DatasetLookupControllerTest {

  private static final UUID DATASET_ID = UUID.fromString("5b3f7428-9004-4b76-becc-1538eb3b8388");
  private static final String SCHEMA = "temperature_readings_1538eb3b";

  @Autowired private MockMvc mockMvc;

  @MockitoBean private DatasetPoolService datasetPoolService;
  @MockitoBean private DashboardDatasetService dashboardDatasetService;

  @Test
  void schemaLookupReturnsTheAttributesOfTheDataset() throws Exception {
    when(datasetPoolService.getDatasetBySchema(SCHEMA))
        .thenReturn(
            Optional.of(
                DatasetPoolResponse.builder()
                    .datasetId(DATASET_ID)
                    .schemaName(SCHEMA)
                    .openDataAccess(true)
                    .available(false)
                    .build()));

    mockMvc
        .perform(get("/api/v1/dataset-pool/schema/" + SCHEMA))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.datasetId").value(DATASET_ID.toString()))
        .andExpect(jsonPath("$.schemaName").value(SCHEMA))
        .andExpect(jsonPath("$.openDataAccess").value(true))
        .andExpect(jsonPath("$.available").value(false));
  }

  @Test
  void schemaLookupOfAnUnknownSchemaIsNotFound() throws Exception {
    when(datasetPoolService.getDatasetBySchema(SCHEMA)).thenReturn(Optional.empty());

    mockMvc.perform(get("/api/v1/dataset-pool/schema/" + SCHEMA)).andExpect(status().isNotFound());
  }

  @Test
  void schemaLookupRejectsANameOutsideTheStaticNameAlphabet() throws Exception {
    mockMvc
        .perform(get("/api/v1/dataset-pool/schema/Temperature-Readings"))
        .andExpect(status().isBadRequest());

    verify(datasetPoolService, never()).getDatasetBySchema(any());
  }

  @Test
  void dashboardLookupReturnsTheDatasetAndReleaseState() throws Exception {
    when(dashboardDatasetService.getDashboardDataset("42"))
        .thenReturn(Optional.of(new DashboardDatasetResponse(DATASET_ID, true)));

    mockMvc
        .perform(get("/api/v1/dashboard-dataset/42"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.civitasDatasetId").value(DATASET_ID.toString()))
        .andExpect(jsonPath("$.released").value(true));
  }

  @Test
  void dashboardLookupOfAnUnknownDashboardIsNotFound() throws Exception {
    when(dashboardDatasetService.getDashboardDataset("42")).thenReturn(Optional.empty());

    mockMvc.perform(get("/api/v1/dashboard-dataset/42")).andExpect(status().isNotFound());
  }

  @Test
  void dashboardLookupRejectsAnIdThatIsNotANumber() throws Exception {
    mockMvc.perform(get("/api/v1/dashboard-dataset/abc")).andExpect(status().isBadRequest());

    verify(dashboardDatasetService, never()).getDashboardDataset(any());
  }

  @Test
  void postDashboardDatasetBatch_endpointRemoved_isNotServed() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/dashboard-dataset/batch").contentType("application/json").content("{}"))
        .andExpect(status().isMethodNotAllowed());
  }
}
