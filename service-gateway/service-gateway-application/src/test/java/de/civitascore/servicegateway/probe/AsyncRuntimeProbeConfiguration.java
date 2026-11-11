package de.civitascore.servicegateway.probe;

import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.RouteDescriptor;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A module whose handlers go async in ways that the start check cannot see (C9-1): a handler with
 * the return type {@code Object} that returns a {@link Callable}, and a handler that calls {@code
 * request.startAsync()}. Outside the package of the application, so that the component scan does
 * not find it.
 */
@Configuration(proxyBeanMethods = false)
@Import(AsyncRuntimeProbeConfiguration.RuntimeAsyncController.class)
public class AsyncRuntimeProbeConfiguration {

  /** Number of times the module code after the async start ran. */
  public static final AtomicInteger LATE_RUNS = new AtomicInteger();

  @Bean
  ModuleDescriptor runtimeProbeModule() {
    return new ModuleDescriptor(
        "probe",
        List.of(
            RouteDescriptor.get("/v1/probe/object").optionalAccess().build(),
            RouteDescriptor.get("/v1/probe/start").optionalAccess().build()),
        List.of());
  }

  /** Controller that goes async at run time. */
  @RestController
  static class RuntimeAsyncController {
    @GetMapping("/v1/probe/object")
    Object object() {
      Callable<String> late =
          () -> {
            LATE_RUNS.incrementAndGet();
            return "late";
          };
      return late;
    }

    @GetMapping("/v1/probe/start")
    void start(HttpServletRequest request) {
      request.startAsync();
      LATE_RUNS.incrementAndGet();
    }
  }
}
