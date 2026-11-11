package de.civitascore.authz.repository.model.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class DatasetPoolResponseTest {

  @Test
  @DisplayName("serialises the keys that OPA and the config-adapter read")
  void serialisesTheKeysItsReadersUse() {
    UUID poolId = UUID.randomUUID();
    DatasetPoolResponse response =
        DatasetPoolResponse.builder()
            .poolId(poolId)
            .openDataAccess(true)
            .status("AVAILABLE")
            .subscriptionsEnabled(true)
            .ngsiLdSlug("ngsi-ld")
            .notificationAllowlist(List.of("https://*.stadt-x.de/"))
            .sagaInFlight(true)
            .build();

    JsonNode json = JsonMapper.builder().build().valueToTree(response);

    assertThat(json.propertyNames())
        .containsExactlyInAnyOrder(
            "poolId",
            "openDataAccess",
            "status",
            "subscriptionsEnabled",
            "ngsiLdSlug",
            "notificationAllowlist",
            "sagaInFlight");
    assertThat(json.get("poolId").asString()).isEqualTo(poolId.toString());
    assertThat(json.get("openDataAccess").asBoolean()).isTrue();
    assertThat(json.get("subscriptionsEnabled").asBoolean()).isTrue();
    assertThat(json.get("ngsiLdSlug").asString()).isEqualTo("ngsi-ld");
    assertThat(json.get("notificationAllowlist").get(0).asString())
        .isEqualTo("https://*.stadt-x.de/");
    assertThat(json.get("sagaInFlight").asBoolean()).isTrue();
  }
}
