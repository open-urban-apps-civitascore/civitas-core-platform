package de.civitascore.servicegateway.module.test;

import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.RouteDescriptor;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Test module {@code test}: the example of the module contract. It is not an auto-configuration, so
 * a test imports it explicitly; it is on the test classpath only and in no image (spec 2649,
 * section 3).
 *
 * <p>Routes: {@code /v1/test/caller} needs a caller; {@code /v1/test/items} (GET) filters with a
 * list from OPA; {@code /v1/test/items} (POST) writes, with a body limit of 1 KB; {@code
 * /v1/test/public} is public; {@code /v1/test/undeclared} has no declaration; {@code /v1/test/cors}
 * allows CORS from {@code https://allowed.example}; {@code /v1/test/xml} reads XML with the
 * hardened parser.
 */
@Configuration(proxyBeanMethods = false)
@Import(TestModuleController.class)
public class TestModuleConfiguration {

  /** Name of the module. */
  public static final String NAME = "test";

  /** Body limit of the POST route. */
  public static final long ITEMS_BODY_LIMIT = 1024;

  @Bean
  ModuleDescriptor testModule() {
    return new ModuleDescriptor(
        NAME,
        List.of(
            RouteDescriptor.get("/v1/test/caller").build(),
            RouteDescriptor.get("/v1/test/items").build(),
            RouteDescriptor.post("/v1/test/items/new").bodyLimitBytes(ITEMS_BODY_LIMIT).build(),
            RouteDescriptor.get("/v1/test/public").publicAccess().build(),
            RouteDescriptor.get("/v1/test/cors").corsOrigins("https://allowed.example").build(),
            RouteDescriptor.post("/v1/test/xml").build()),
        List.of());
  }

  @Bean
  TestModuleCalls testModuleCalls() {
    return new TestModuleCalls();
  }
}
