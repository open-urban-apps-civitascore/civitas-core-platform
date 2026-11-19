package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.AccessMode;
import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.Operation;
import de.civitascore.servicegateway.api.RouteDescriptor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.server.PathContainer;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * The routes that the core enforces, built at start from the controller mappings and the route
 * declarations of the modules.
 */
public final class RouteTable {

  /**
   * A controller mapping, as Spring MVC found it.
   *
   * @param pathPattern path pattern
   * @param methods HTTP methods; empty means all methods
   * @param handler name of the controller method, for messages
   */
  public record Mapping(String pathPattern, Set<String> methods, String handler) {}

  private final List<ResolvedRoute> routes;

  private RouteTable(List<ResolvedRoute> routes) {
    this.routes = routes;
  }

  /**
   * Builds the route table.
   *
   * @param registry the validated modules
   * @param mappings the controller mappings of the modules
   * @param defaultBodyLimitBytes body size limit for routes without their own
   * @return the route table
   * @throws GatewayStartException when a mapping belongs to no module, a mapping has no method, a
   *     declared route has methods that its controller does not map, or a declared route has no
   *     controller
   */
  public static RouteTable build(
      ModuleRegistry registry, Collection<Mapping> mappings, long defaultBodyLimitBytes) {
    return build(registry, mappings, defaultBodyLimitBytes, ModuleSettings.empty());
  }

  /**
   * Builds the table with the settings of the modules (CORS origins).
   *
   * @param registry the modules
   * @param mappings the controller mappings
   * @param defaultBodyLimitBytes default body size limit
   * @param settings the settings of the modules
   * @return the table
   */
  static RouteTable build(
      ModuleRegistry registry,
      Collection<Mapping> mappings,
      long defaultBodyLimitBytes,
      ModuleSettings settings) {
    Map<String, Set<String>> mappedMethods = new LinkedHashMap<>();
    Map<String, ModuleDescriptor> owners = new HashMap<>();
    for (Mapping mapping : mappings) {
      ModuleDescriptor owner = registry.ownerOf(mapping.pathPattern());
      if (owner == null) {
        throw new GatewayStartException(
            "Controller "
                + mapping.handler()
                + " maps "
                + mapping.pathPattern()
                + ", which belongs to no module");
      }
      if (mapping.methods().isEmpty()) {
        throw new GatewayStartException(
            "Controller " + mapping.handler() + " must name its HTTP methods");
      }
      ModuleRegistry.checkRoutePath(owner, mapping.pathPattern());
      owners.put(mapping.pathPattern(), owner);
      mappedMethods
          .computeIfAbsent(mapping.pathPattern(), key -> new LinkedHashSet<>())
          .addAll(mapping.methods());
    }

    Map<String, RouteDescriptor> declared = declarations(registry, mappedMethods);

    PathPatternParser parser = new PathPatternParser();
    List<ResolvedRoute> routes = new ArrayList<>();
    for (Map.Entry<String, Set<String>> entry : mappedMethods.entrySet()) {
      String path = entry.getKey();
      ModuleDescriptor owner = owners.get(path);
      RouteDescriptor route = declared.get(path);
      Set<String> methods = Set.copyOf(entry.getValue());
      Map<String, Operation> operations = new HashMap<>();
      for (String method : methods) {
        operations.put(method, route == null ? Operation.ofMethod(method) : route.operation());
      }
      AccessMode accessMode = route == null ? AccessMode.AUTHENTICATED : route.accessMode();
      long bodyLimit =
          route == null
              ? defaultBodyLimitBytes
              : route.bodyLimitBytes().orElse(defaultBodyLimitBytes);
      routes.add(
          new ResolvedRoute(
              owner.name(),
              parser.parse(path),
              methods,
              Map.copyOf(operations),
              accessMode,
              bodyLimit,
              route == null ? null : cors(route, methods, settings.corsOrigins(owner.name())),
              route == null ? null : route.errorRenderer(),
              registry.isDisabled(owner.name())));
    }
    routes.sort(Comparator.comparing(ResolvedRoute::pattern, PathPattern.SPECIFICITY_COMPARATOR));
    return new RouteTable(List.copyOf(routes));
  }

  private static Map<String, RouteDescriptor> declarations(
      ModuleRegistry registry, Map<String, Set<String>> mappedMethods) {
    Map<String, RouteDescriptor> declared = new HashMap<>();
    for (ModuleDescriptor module : registry.modules()) {
      for (RouteDescriptor route : module.routes()) {
        Set<String> mapped = mappedMethods.get(route.pathPattern());
        if (mapped == null) {
          throw new GatewayStartException(
              "Module '"
                  + module.name()
                  + "' declares "
                  + route.pathPattern()
                  + ", but no controller maps it");
        }
        if (!mapped.equals(route.methods())) {
          throw new GatewayStartException(
              "Module '"
                  + module.name()
                  + "' declares the methods "
                  + route.methods()
                  + " for "
                  + route.pathPattern()
                  + ", but its controller maps "
                  + mapped);
        }
        declared.put(route.pathPattern(), route);
      }
    }

    return declared;
  }

  private static CorsConfiguration cors(
      RouteDescriptor route, Set<String> methods, List<String> origins) {
    if (!route.cors() || origins.isEmpty()) {
      return null;
    }
    CorsConfiguration cors = new CorsConfiguration();
    cors.setAllowedOrigins(origins);
    // HEAD is allowed wherever GET is, also for a browser.
    Set<String> allowed = new java.util.TreeSet<>(methods);
    if (allowed.contains("GET")) {
      allowed.add("HEAD");
    }
    cors.setAllowedMethods(List.copyOf(allowed));
    cors.addAllowedHeader("Authorization");
    cors.addAllowedHeader("Content-Type");
    cors.setAllowCredentials(false);
    cors.setMaxAge(3600L);
    return cors;
  }

  /**
   * Finds the route of a path. The most specific pattern wins.
   *
   * @param path request path without the query string
   * @return the route, or {@code null} when no route matches
   */
  ResolvedRoute match(String path) {
    PathContainer container = PathContainer.parsePath(path);
    for (ResolvedRoute route : routes) {
      if (route.pattern().matches(container)) {
        return route;
      }
    }
    return null;
  }

  /**
   * All routes.
   *
   * @return the routes, most specific first
   */
  List<ResolvedRoute> routes() {
    return routes;
  }
}
