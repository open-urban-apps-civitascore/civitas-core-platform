package de.civitascore.servicegateway.api;

/** Check of a service that a module or the core needs. Used by health and readiness. */
public interface DependencyCheck {

  /**
   * Name in the health answer.
   *
   * @return short name, for example {@code metadata-db}
   */
  String name();

  /**
   * A required dependency that is down makes the gateway {@code DOWN} and not ready. A dependency
   * that is not required makes it {@code DEGRADED}.
   *
   * @return true if the module cannot serve without it
   */
  boolean required();

  /**
   * Checks the dependency. Must return within a short time and must not throw.
   *
   * @return true if the dependency answers
   */
  boolean isUp();
}
