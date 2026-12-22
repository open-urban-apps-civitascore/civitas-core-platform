package de.civitascore.servicegateway.module.health;

import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.RouteDescriptor;
import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * Module {@code health}: the internal status endpoint {@code GET /health}. Access mode {@code
 * optional} in the route table: a request without {@code X-Userinfo} gets the status, an invalid
 * {@code X-Userinfo} gets 401. The network policy and the missing APISIX route protect it (spec
 * 2649, section 6).
 */
@AutoConfiguration
@Import(HealthController.class)
public class HealthModuleAutoConfiguration {

  /** Name of the module. */
  public static final String NAME = "health";

  @Bean
  ModuleDescriptor healthModule() {
    return new ModuleDescriptor(
        NAME, List.of(RouteDescriptor.get("/health").optionalAccess().build()), List.of());
  }
}
