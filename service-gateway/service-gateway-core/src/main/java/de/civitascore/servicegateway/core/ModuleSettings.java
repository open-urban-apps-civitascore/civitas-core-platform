package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.ModuleDescriptor;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

/**
 * The settings of the modules under {@code gateway.modules.<name>.*} (spec 2649, contract 9). The
 * core checks at start that each name is a module in the image, and reads the CORS origins of each
 * module. A module binds its other settings itself, with its own prefix; all modules run in one
 * JVM, so the separation is a rule of the contract, not a security boundary.
 */
final class ModuleSettings {

  /** The key of the switch; no module can have this name. */
  static final String SWITCH = "disabled";

  private static final String PREFIX = "gateway.modules";

  private final Map<String, List<String>> corsOrigins;

  private ModuleSettings(Map<String, List<String>> corsOrigins) {
    this.corsOrigins = Map.copyOf(corsOrigins);
  }

  /**
   * Reads and checks the settings.
   *
   * @param environment the environment
   * @param registry the modules in the image
   * @return the settings
   * @throws GatewayStartException when a name under {@code gateway.modules} is not a module in the
   *     image
   */
  static ModuleSettings of(Environment environment, ModuleRegistry registry) {
    Binder binder = Binder.get(environment);
    Map<String, ModuleDescriptor> byKey = new HashMap<>();
    for (ModuleDescriptor module : registry.modules()) {
      byKey.put(normalizedName(module.name()), module);
    }
    Set<String> configured =
        binder
            .bind(PREFIX, Bindable.mapOf(String.class, Object.class))
            .map(Map::keySet)
            .orElse(Set.of());
    for (String name : configured) {
      if (!SWITCH.equals(name) && !byKey.containsKey(normalizedName(name))) {
        throw new GatewayStartException(
            "The configuration "
                + PREFIX
                + "."
                + name
                + " names no module in the image. Modules: "
                + byKey.values().stream()
                    .map(ModuleDescriptor::name)
                    .sorted()
                    .collect(Collectors.joining(", ")));
      }
    }
    Map<String, List<String>> origins = new HashMap<>();
    for (ModuleDescriptor module : registry.modules()) {
      origins.put(
          module.name(),
          binder
              .bind(
                  PREFIX + "." + module.name() + ".cors.allowed-origins",
                  Bindable.listOf(String.class))
              .orElse(List.of()));
    }
    return new ModuleSettings(origins);
  }

  /** Settings without values, for tests of the route table. */
  static ModuleSettings empty() {
    return new ModuleSettings(Map.of());
  }

  /**
   * The CORS origins of a module.
   *
   * @param module module name
   * @return the origins; empty means no CORS
   */
  List<String> corsOrigins(String module) {
    return corsOrigins.getOrDefault(module, List.of());
  }

  /** Environment variables lose the "-" of a name, so names compare without it. */
  private static String normalizedName(String name) {
    return name.replace("-", "").toLowerCase(Locale.ROOT);
  }
}
