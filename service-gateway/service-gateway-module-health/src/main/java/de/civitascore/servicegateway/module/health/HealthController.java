package de.civitascore.servicegateway.module.health;

import de.civitascore.servicegateway.api.GatewayStatus;
import de.civitascore.servicegateway.api.GatewayStatus.Snapshot;
import de.civitascore.servicegateway.api.GatewayStatus.Status;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Status of the gateway and of its own dependencies. 200 for {@code UP} and {@code DEGRADED}, 503
 * for {@code DOWN}. No versions, addresses or error texts.
 */
@RestController
class HealthController {

  private final GatewayStatus gatewayStatus;

  HealthController(GatewayStatus gatewayStatus) {
    this.gatewayStatus = gatewayStatus;
  }

  @GetMapping("/health")
  ResponseEntity<Map<String, Object>> health() {
    Snapshot snapshot = gatewayStatus.check();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("status", snapshot.status().name());
    Map<String, String> dependencies = new LinkedHashMap<>();
    snapshot.dependencies().forEach((name, status) -> dependencies.put(name, status.name()));
    body.put("dependencies", dependencies);
    HttpStatus httpStatus =
        snapshot.status() == Status.DOWN ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.OK;
    return ResponseEntity.status(httpStatus).body(body);
  }
}
