package de.civitascore.servicegateway.module.health;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.servicegateway.api.GatewayStatus.Snapshot;
import de.civitascore.servicegateway.api.GatewayStatus.Status;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class HealthControllerTest {

  @Test
  void health_whenDegraded_shouldAnswer200WithEachDependency() {
    HealthController controller =
        new HealthController(() -> new Snapshot(Status.DEGRADED, Map.of("cache", Status.DOWN)));

    var response = controller.health();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody())
        .containsEntry("status", "DEGRADED")
        .containsEntry("dependencies", Map.of("cache", "DOWN"));
  }

  @Test
  void health_whenDown_shouldAnswer503() {
    HealthController controller =
        new HealthController(() -> new Snapshot(Status.DOWN, Map.of("database", Status.DOWN)));

    assertThat(controller.health().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
  }
}
