package de.civitascore.servicegateway.api;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Declaration of a module. Each module gives the core one bean of this type from its
 * auto-configuration.
 *
 * <p>The routes of a module are below {@code /v1/<name>/}. Only the module {@code health} serves
 * the reserved path {@code /health}. A controller mapping without a route declaration gets the
 * default: a caller is required, and the Operation follows from the method.
 *
 * @param name short kebab-case name, the same as in the switch and in the start log
 * @param routes declared routes
 * @param dependencies checks of the services that the module needs
 */
public record ModuleDescriptor(
    String name, List<RouteDescriptor> routes, List<DependencyCheck> dependencies) {

  private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9]*(-[a-z0-9]+)*");

  /** Validates the name and makes the lists unmodifiable. */
  public ModuleDescriptor {
    Objects.requireNonNull(name, "name");
    if (!NAME.matcher(name).matches()) {
      throw new IllegalArgumentException("Module name must be kebab-case: " + name);
    }
    routes = routes == null ? List.of() : List.copyOf(routes);
    dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
  }

  /**
   * Path prefix of the module.
   *
   * @return {@code /v1/<name>/}
   */
  public String pathPrefix() {
    return "/v1/" + name + "/";
  }
}
