package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.DependencyCheck;
import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.Operation;
import de.civitascore.servicegateway.api.RouteDescriptor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The modules in the image and the ones that are switched off. Validates them at start: a wrong
 * module set stops the start (spec 2649, section 5).
 */
public final class ModuleRegistry {

  /** Name of the module that may serve the reserved health path. */
  public static final String HEALTH_MODULE = "health";

  /** The reserved health path. */
  public static final String HEALTH_PATH = "/health";

  private final Map<String, ModuleDescriptor> modules;
  private final Set<String> disabled;

  private ModuleRegistry(Map<String, ModuleDescriptor> modules, Set<String> disabled) {
    this.modules = modules;
    this.disabled = disabled;
  }

  /**
   * Validates the modules and the switch.
   *
   * @param descriptors the module descriptors in the image
   * @param disabledNames the names in the switch
   * @return the registry
   * @throws GatewayStartException when there is no module, two modules have the same name and so
   *     the same prefix, a route is outside the prefix of its module, a module other than {@code
   *     health} claims the health path, or the switch names an unknown module
   */
  public static ModuleRegistry of(
      Collection<ModuleDescriptor> descriptors, Collection<String> disabledNames) {
    if (descriptors.isEmpty()) {
      throw new GatewayStartException("The image contains no module");
    }
    Map<String, ModuleDescriptor> byName = new LinkedHashMap<>();
    for (ModuleDescriptor descriptor : descriptors) {
      if (ModuleSettings.SWITCH.equals(descriptor.name())) {
        throw new GatewayStartException(
            "The module name '" + ModuleSettings.SWITCH + "' is reserved for the switch");
      }
      if (byName.putIfAbsent(descriptor.name(), descriptor) != null) {
        throw new GatewayStartException(
            "Two modules claim the path prefix "
                + descriptor.pathPrefix()
                + ": both are named '"
                + descriptor.name()
                + "'");
      }
      for (RouteDescriptor route : descriptor.routes()) {
        checkRoutePath(descriptor, route.pathPattern());
        checkRouteDeclaration(descriptor, route);
      }
    }
    Set<String> disabled = new TreeSet<>();
    for (String name : disabledNames) {
      String trimmed = name.trim();
      if (trimmed.isEmpty()) {
        continue;
      }
      if (!byName.containsKey(trimmed)) {
        throw new GatewayStartException(
            "gateway.modules.disabled names the unknown module '"
                + trimmed
                + "'; modules in the image: "
                + byName.keySet());
      }
      disabled.add(trimmed);
    }
    return new ModuleRegistry(byName, Set.copyOf(disabled));
  }

  /**
   * Checks that a path belongs to a module.
   *
   * @param module the module
   * @param pathPattern a route or controller path
   * @throws GatewayStartException when the path is outside the prefix of the module
   */
  /**
   * Checks what the builder of a route ensures, also for a route made with the constructor: only
   * GET, HEAD and POST can be a read, GET and HEAD are always a read, and a body limit is larger
   * than 0.
   */
  private static void checkRouteDeclaration(ModuleDescriptor module, RouteDescriptor route) {
    if (route.operation() == Operation.READ
        && !Set.of("GET", "HEAD", "POST").containsAll(route.methods())) {
      throw new GatewayStartException(
          "Module '"
              + module.name()
              + "' declares "
              + route.pathPattern()
              + " as a read with the methods "
              + route.methods()
              + "; only GET, HEAD and POST can be a read");
    }
    if (route.operation() == Operation.WRITE
        && (route.methods().contains("GET") || route.methods().contains("HEAD"))) {
      // OPA and the access log must not get "write" for a safe method (X6-1).
      throw new GatewayStartException(
          "Module '"
              + module.name()
              + "' declares "
              + route.pathPattern()
              + " as a write with the methods "
              + route.methods()
              + "; GET and HEAD are always a read");
    }
    if (route.bodyLimitBytes().isPresent() && route.bodyLimitBytes().getAsLong() <= 0) {
      throw new GatewayStartException(
          "Module '"
              + module.name()
              + "' declares a body limit of "
              + route.bodyLimitBytes().getAsLong()
              + " for "
              + route.pathPattern());
    }
  }

  static void checkRoutePath(ModuleDescriptor module, String pathPattern) {
    if (HEALTH_PATH.equals(pathPattern)) {
      if (!HEALTH_MODULE.equals(module.name())) {
        throw new GatewayStartException(
            "Module '" + module.name() + "' maps the reserved path " + HEALTH_PATH);
      }
      return;
    }
    if (!pathPattern.startsWith(module.pathPrefix())) {
      throw new GatewayStartException(
          "Module '"
              + module.name()
              + "' maps "
              + pathPattern
              + ", which is outside its prefix "
              + module.pathPrefix());
    }
  }

  /**
   * Finds the module that owns a path.
   *
   * @param pathPattern a controller path
   * @return the module, or {@code null} when no module owns the path
   */
  ModuleDescriptor ownerOf(String pathPattern) {
    if (HEALTH_PATH.equals(pathPattern)) {
      return modules.get(HEALTH_MODULE);
    }
    for (ModuleDescriptor module : modules.values()) {
      if (pathPattern.startsWith(module.pathPrefix())) {
        return module;
      }
    }
    return null;
  }

  /**
   * Tells if a module is switched off.
   *
   * @param name module name
   * @return true when the switch names it
   */
  public boolean isDisabled(String name) {
    return disabled.contains(name);
  }

  /**
   * Names of the modules that are on.
   *
   * @return names in the order of the image
   */
  public List<String> activeNames() {
    return modules.keySet().stream().filter(name -> !disabled.contains(name)).toList();
  }

  /**
   * Names of the modules that are off.
   *
   * @return sorted names
   */
  public Set<String> disabledNames() {
    return disabled;
  }

  /**
   * Dependency checks of the modules that are on.
   *
   * @return the checks
   */
  public List<DependencyCheck> activeDependencies() {
    List<DependencyCheck> checks = new ArrayList<>();
    for (ModuleDescriptor module : modules.values()) {
      if (!disabled.contains(module.name())) {
        checks.addAll(module.dependencies());
      }
    }
    return checks;
  }

  /**
   * All modules in the image.
   *
   * @return the modules
   */
  Collection<ModuleDescriptor> modules() {
    return modules.values();
  }
}
