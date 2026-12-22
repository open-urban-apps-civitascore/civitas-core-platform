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
 * A module whose handler is async only through a type variable of a generic base class. The core
 * must reject it at start, as a handler that returns {@code Callable} directly (C8-3). Outside the
 * package of the application, so that the component scan does not find it.
 */
@Configuration(proxyBeanMethods = false)
@Import(GenericAsyncProbeConfiguration.GenericAsyncController.class)
public class GenericAsyncProbeConfiguration {

  @Bean
  ModuleDescriptor probeModule() {
    return new ModuleDescriptor(
        "probe", List.of(RouteDescriptor.get("/v1/probe/generic").build()), List.of());
  }

  /** Base class with a handler that returns its type variable. */
  abstract static class Base<T> {
    @GetMapping("/v1/probe/generic")
    T value() {
      return create();
    }

    abstract T create();
  }

  /** Controller that makes the handler of its base class async. */
  @RestController
  static class GenericAsyncController extends Base<Callable<String>> {
    @Override
    Callable<String> create() {
      return () -> "late";
    }
  }
}
