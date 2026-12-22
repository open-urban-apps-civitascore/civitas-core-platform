package de.civitascore.servicegateway.api;

import java.util.Map;

/** Status of the gateway and of its dependencies. The module {@code health} serves it. */
public interface GatewayStatus {

  /** Overall status. */
  enum Status {
    /** All dependencies answer. */
    UP,
    /** A dependency that is not required does not answer. */
    DEGRADED,
    /** A required dependency does not answer. */
    DOWN
  }

  /**
   * Checks all dependencies now.
   *
   * @return the overall status and the status of each dependency, by name
   */
  Snapshot check();

  /**
   * Result of one check.
   *
   * @param status overall status
   * @param dependencies {@code UP} or {@code DOWN} for each dependency, by name
   */
  record Snapshot(Status status, Map<String, Status> dependencies) {

    /** Makes the map unmodifiable. */
    public Snapshot {
      dependencies = Map.copyOf(dependencies);
    }
  }
}
