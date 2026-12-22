package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.DependencyCheck;
import de.civitascore.servicegateway.api.GatewayStatus;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Status of the gateway: the dependencies of the modules that are on. A required dependency down
 * gives {@code DOWN}, another one {@code DEGRADED}. The gateway has no connection to OPA.
 */
final class DefaultGatewayStatus implements GatewayStatus {

  private final List<DependencyCheck> checks;

  DefaultGatewayStatus(ModuleRegistry registry) {
    this.checks = List.copyOf(registry.activeDependencies());
  }

  @Override
  public Snapshot check() {
    Map<String, Status> dependencies = new LinkedHashMap<>();
    Status overall = Status.UP;
    for (DependencyCheck check : checks) {
      boolean up = safeIsUp(check);
      // Two checks can share a name: a check that is down keeps the name DOWN.
      dependencies.merge(
          check.name(),
          up ? Status.UP : Status.DOWN,
          (before, now) -> before == Status.DOWN ? Status.DOWN : now);
      if (!up) {
        if (check.required()) {
          overall = Status.DOWN;
        } else if (overall == Status.UP) {
          overall = Status.DEGRADED;
        }
      }
    }
    return new Snapshot(overall, dependencies);
  }

  /**
   * Tells if every required dependency answers. Used for readiness.
   *
   * @return true when no required dependency is down
   */
  boolean requiredUp() {
    return checks.stream()
        .filter(DependencyCheck::required)
        .allMatch(DefaultGatewayStatus::safeIsUp);
  }

  private static boolean safeIsUp(DependencyCheck check) {
    try {
      return check.isUp();
    } catch (RuntimeException e) {
      return false;
    }
  }
}
