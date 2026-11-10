package de.civitascore.servicegateway.api;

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
 * @param cors whether the route allows CORS; the origins come from the settings of the module
 *     ({@code gateway.modules.<name>.cors.allowed-origins}), empty by default
 * @param errorRenderer format of the error answers, or {@code null} for RFC 9457
 */
public record RouteDescriptor(
    String pathPattern,
    Set<String> methods,
    Operation operation,
    AccessMode accessMode,
    OptionalLong bodyLimitBytes,
    boolean cors,
    ErrorRenderer errorRenderer) {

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
  }

  /**
   * A route that reads with {@code GET} (and {@code HEAD}).
   *
   * @param pathPattern path pattern
   * @return the builder
   */
  public static Builder get(String pathPattern) {
    return new Builder(pathPattern, Set.of("GET"), Operation.READ);
  }

  /**
   * A route that writes with {@code POST}. Use {@link Builder#read()} for a POST that only reads,
   * for example a search with a body.
   *
   * @param pathPattern path pattern
   * @return the builder
   */
  public static Builder post(String pathPattern) {
    return new Builder(pathPattern, Set.of("POST"), Operation.WRITE);
  }

  /** Builder with the secure defaults: caller required, default body limit, no CORS, RFC 9457. */
  public static final class Builder {
    private final String pathPattern;
    private final Set<String> methods;
    private Operation operation;
    private AccessMode accessMode = AccessMode.AUTHENTICATED;
    private OptionalLong bodyLimitBytes = OptionalLong.empty();
    private boolean cors;
    private ErrorRenderer errorRenderer;

    private Builder(String pathPattern, Set<String> methods, Operation operation) {
      this.pathPattern = pathPattern;
      this.methods = methods;
      this.operation = operation;
    }

    /**
     * The route needs no caller: always {@code anonymous}.
     *
     * @return this builder
     */
    public Builder publicAccess() {
      this.accessMode = AccessMode.PUBLIC;
      return this;
    }

    /**
     * The route takes the caller when the request had a token, else {@code anonymous}.
     *
     * @return this builder
     */
    public Builder optionalAccess() {
      this.accessMode = AccessMode.OPTIONAL;
      return this;
    }

    /**
     * The route only reads, also with {@code POST}: no audit of writes, no 503 when the audit
     * fails. The body limit still applies.
     *
     * @return this builder
     */
    public Builder read() {
      this.operation = Operation.READ;
      return this;
    }

    /**
     * Own body size limit of the route.
     *
     * @param bytes the limit in bytes
     * @return this builder
     */
    public Builder bodyLimitBytes(long bytes) {
      this.bodyLimitBytes = OptionalLong.of(bytes);
      return this;
    }

    /**
     * The route allows CORS. The origins come from the settings of the module.
     *
     * @return this builder
     */
    public Builder cors() {
      this.cors = true;
      return this;
    }

    /**
     * Format of the error answers of the route.
     *
     * @param renderer the renderer
     * @return this builder
     */
    public Builder errorRenderer(ErrorRenderer renderer) {
      this.errorRenderer = Objects.requireNonNull(renderer, "renderer");
      return this;
    }

    /**
     * Builds the declaration.
     *
     * @return the route
     */
    public RouteDescriptor build() {
      return new RouteDescriptor(
          pathPattern, methods, operation, accessMode, bodyLimitBytes, cors, errorRenderer);
    }
  }
}
