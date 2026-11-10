package de.civitascore.servicegateway.api;

import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Declaration of one route of a module.
 *
 * @param pathPattern path pattern in Spring syntax, for example {@code /v1/test/items/{id}}
 * @param methods HTTP methods in upper case; all other methods give 405
 * @param operation Operation of the route
 * @param accessMode who can call the route
 * @param bodyLimitBytes body size limit of the route; empty means the default of the core
 * @param corsOrigins origins that a browser may call the route from; empty means no CORS
 */
public record RouteDescriptor(
    String pathPattern,
    Set<String> methods,
    Operation operation,
    AccessMode accessMode,
    OptionalLong bodyLimitBytes,
    List<String> corsOrigins) {

  /** Validates the fields and makes the collections unmodifiable. */
  public RouteDescriptor {
    Objects.requireNonNull(pathPattern, "pathPattern");
    Objects.requireNonNull(operation, "operation");
    Objects.requireNonNull(accessMode, "accessMode");
    Objects.requireNonNull(bodyLimitBytes, "bodyLimitBytes");
    if (methods == null || methods.isEmpty()) {
      throw new IllegalArgumentException("A route needs at least one method: " + pathPattern);
    }
    methods = Set.copyOf(methods);
    corsOrigins = corsOrigins == null ? List.of() : List.copyOf(corsOrigins);
  }

  /**
   * Starts a route that reads with {@code GET} and needs a caller.
   *
   * @param pathPattern path pattern of the route
   * @return a builder
   */
  public static Builder get(String pathPattern) {
    return new Builder(pathPattern, Set.of("GET"), Operation.READ);
  }

  /**
   * Starts a route that writes with {@code POST} and needs a caller.
   *
   * @param pathPattern path pattern of the route
   * @return a builder
   */
  public static Builder post(String pathPattern) {
    return new Builder(pathPattern, Set.of("POST"), Operation.WRITE);
  }

  /** Builder with the secure defaults: a caller is required, the core body limit, no CORS. */
  public static final class Builder {
    private final String pathPattern;
    private final Set<String> methods;
    private final Operation operation;
    private AccessMode accessMode = AccessMode.AUTHENTICATED;
    private OptionalLong bodyLimitBytes = OptionalLong.empty();
    private List<String> corsOrigins = List.of();

    private Builder(String pathPattern, Set<String> methods, Operation operation) {
      this.pathPattern = pathPattern;
      this.methods = methods;
      this.operation = operation;
    }

    /**
     * Declares the route as public: no caller is required.
     *
     * @return this builder
     */
    public Builder publicAccess() {
      this.accessMode = AccessMode.PUBLIC;
      return this;
    }

    /**
     * Sets a body size limit for this route.
     *
     * @param bytes maximum body size in bytes
     * @return this builder
     */
    public Builder bodyLimitBytes(long bytes) {
      this.bodyLimitBytes = OptionalLong.of(bytes);
      return this;
    }

    /**
     * Switches on CORS for this route.
     *
     * @param origins origins that a browser may call the route from
     * @return this builder
     */
    public Builder corsOrigins(String... origins) {
      this.corsOrigins = List.of(origins);
      return this;
    }

    /**
     * Builds the route.
     *
     * @return the route
     */
    public RouteDescriptor build() {
      return new RouteDescriptor(
          pathPattern, methods, operation, accessMode, bodyLimitBytes, corsOrigins);
    }
  }
}
