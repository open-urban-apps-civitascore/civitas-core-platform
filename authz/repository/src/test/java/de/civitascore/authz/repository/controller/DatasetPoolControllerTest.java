package de.civitascore.authz.repository.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.civitascore.authz.repository.model.dto.DatasetPoolResponse;
import de.civitascore.authz.repository.service.DatasetPoolService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DatasetPoolControllerTest {

  @Test
  @DisplayName("answers with the keys that OPA and the config-adapter read")
  void answersWithTheKeysItsReadersUse() throws Exception {
    UUID datasetId = UUID.randomUUID();
    UUID poolId = UUID.randomUUID();
    DatasetPoolService service = mock(DatasetPoolService.class);
    when(service.getDatasetPool(datasetId))
        .thenReturn(
            Optional.of(
                DatasetPoolResponse.builder()
                    .poolId(poolId)
                    .openDataAccess(true)
                    .status("AVAILABLE")
                    .subscriptionsEnabled(true)
                    .ngsiLdSlug("ngsi-ld")
                    .notificationAllowlist(List.of("https://*.stadt-x.de/"))
                    .sagaInFlight(true)
                    .build()));
    MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new DatasetPoolController(service)).build();

    mockMvc
        .perform(get("/api/v1/dataset-pool/{datasetId}", datasetId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.poolId").value(poolId.toString()))
        .andExpect(jsonPath("$.openDataAccess").value(true))
        .andExpect(jsonPath("$.status").value("AVAILABLE"))
        .andExpect(jsonPath("$.subscriptionsEnabled").value(true))
        .andExpect(jsonPath("$.ngsiLdSlug").value("ngsi-ld"))
        .andExpect(jsonPath("$.notificationAllowlist[0]").value("https://*.stadt-x.de/"))
        .andExpect(jsonPath("$.sagaInFlight").value(true));
  }
}
