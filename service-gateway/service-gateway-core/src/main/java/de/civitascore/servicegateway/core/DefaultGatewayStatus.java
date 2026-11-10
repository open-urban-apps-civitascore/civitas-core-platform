package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.DependencyCheck;
import de.civitascore.servicegateway.api.GatewayStatus;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Status of the gateway: OPA and the dependencies of the modules that are on. OPA down gives {@code
 * DEGRADED}; a required dependency of a module down gives {@code DOWN}.
 */
final class DefaultGatewayStatus implements GatewayStatus {

  private final List<DependencyCheck> checks;

  DefaultGatewayStatus(DependencyCheck opa, ModuleRegistry registry) {
    List<DependencyCheck> all = new ArrayList<>();
    all.add(opa);
    all.addAll(registry.activeDependencies());
    this.checks = List.copyOf(all);
  }

  @Override
  public Snapshot check() {
    Map<String, Status> dependencies = new LinkedHashMap<>();
    Status overall = Status.UP;
    for (DependencyCheck check : checks) {
      boolean up = safeIsUp(check);
      dependencies.put(check.name(), up ? Status.UP : Status.DOWN);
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
