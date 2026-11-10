package de.civitascore.servicegateway.probe;

import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.RouteDescriptor;
import java.util.List;
import java.util.concurrent.Callable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A module with an async handler, which the core must reject at start (C8-3). Outside the package
 * of the application, so that the component scan does not find it.
 */
@Configuration(proxyBeanMethods = false)
@Import(AsyncProbeConfiguration.AsyncController.class)
public class AsyncProbeConfiguration {

  @Bean
  ModuleDescriptor probeModule() {
    return new ModuleDescriptor(
        "probe", List.of(RouteDescriptor.get("/v1/probe/async").build()), List.of());
  }

  /** Controller with an async handler. */
  @RestController
  static class AsyncController {
    @GetMapping("/v1/probe/async")
    Callable<String> async() {
      return () -> "late";
    }
  }
}
