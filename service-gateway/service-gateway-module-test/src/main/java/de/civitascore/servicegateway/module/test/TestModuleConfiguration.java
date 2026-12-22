package de.civitascore.servicegateway.module.test;

import de.civitascore.servicegateway.api.ErrorRenderer;
import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.RouteDescriptor;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Test module {@code test}: the example of the module contract. It is not an auto-configuration, so
 * a test imports it explicitly; it is on the test classpath only and in no image (spec 2649,
 * section 3).
 *
 * <p>Routes: {@code /v1/test/caller} needs a caller; {@code /v1/test/items} (GET) filters with the
 * allowed scopes; {@code /v1/test/items} (POST) writes, with a body limit of 1 KB; {@code
 * /v1/test/public} needs no caller (optional); {@code /v1/test/public/new} (POST) writes without a
 * caller; {@code /v1/test/undeclared} has no declaration; {@code /v1/test/cors} allows CORS from
 * {@code https://allowed.example}; {@code /v1/test/xml} reads XML with the hardened parser; {@code
 * /v1/test/form} (POST) reads a form parameter; {@code /v1/test/optional/items} has the access mode
 * optional; {@code /v1/test/search} is a POST that reads; {@code /v1/test/settings} shows a
 * setting; {@code /v1/test/rendered} has its own error renderer, {@code /v1/test/rendered-broken}
 * one that fails; {@code /v1/test/fail} (POST) throws an {@link Error}.
 */
@Configuration(proxyBeanMethods = false)
@Import(TestModuleController.class)
@EnableConfigurationProperties(TestModuleSettings.class)
public class TestModuleConfiguration {

  /** Content type of the test renderer. */
  public static final String RENDERED_TYPE = "application/vnd.civitas.test-error+xml";

  /** Name of the module. */
  public static final String NAME = "test";

  /** Body limit of the POST route. */
  public static final long ITEMS_BODY_LIMIT = 1024;

  @Bean
  TestDependency testDependency() {
    return new TestDependency();
  }

  @Bean
  ModuleDescriptor testModule(TestDependency dependency) {
    return new ModuleDescriptor(
        NAME,
        List.of(
            RouteDescriptor.get("/v1/test/caller").build(),
            RouteDescriptor.get("/v1/test/items").build(),
            RouteDescriptor.post("/v1/test/items/new").bodyLimitBytes(ITEMS_BODY_LIMIT).build(),
            RouteDescriptor.get("/v1/test/public").optionalAccess().build(),
            RouteDescriptor.post("/v1/test/public/new").optionalAccess().build(),
            RouteDescriptor.get("/v1/test/cors").cors().build(),
            RouteDescriptor.get("/v1/test/optional/items").optionalAccess().build(),
            RouteDescriptor.post("/v1/test/search").read().bodyLimitBytes(ITEMS_BODY_LIMIT).build(),
            RouteDescriptor.get("/v1/test/settings").build(),
            RouteDescriptor.get("/v1/test/cond/open").optionalAccess().build(),
            RouteDescriptor.get("/v1/test/cond/{id}").build(),
            RouteDescriptor.get("/v1/test/rendered")
                .errorRenderer(TestModuleConfiguration::render)
                .build(),
            RouteDescriptor.get("/v1/test/rendered-error")
                .errorRenderer(
                    error -> {
                      throw new AssertionError("renderer ends with an Error");
                    })
                .build(),
            RouteDescriptor.get("/v1/test/rendered-badtype")
                .errorRenderer(
                    error ->
                        new ErrorRenderer.Rendered(
                            "not a type", "x".getBytes(StandardCharsets.UTF_8)))
                .build(),
            RouteDescriptor.get("/v1/test/rendered-wildcard")
                .errorRenderer(
                    error ->
                        new ErrorRenderer.Rendered(
                            "application/*", "x".getBytes(StandardCharsets.UTF_8)))
                .build(),
            RouteDescriptor.get("/v1/test/rendered-broken")
                .errorRenderer(
                    error -> {
                      throw new IllegalStateException("renderer broken");
                    })
                .build(),
            RouteDescriptor.post("/v1/test/xml").build(),
            RouteDescriptor.post("/v1/test/form").build(),
            RouteDescriptor.post("/v1/test/fail").build()),
        List.of(dependency));
  }

  @Bean
  TestModuleCalls testModuleCalls() {
    return new TestModuleCalls();
  }

  /** A small XML error format, as an OGC service would use. */
  private static ErrorRenderer.Rendered render(ErrorRenderer.Error error) {
    String xml =
        "<error status=\""
            + error.status()
            + "\" code=\""
            + error.code()
            + "\" correlationId=\""
            + error.correlationId()
            + "\"/>";
    return new ErrorRenderer.Rendered(RENDERED_TYPE, xml.getBytes(StandardCharsets.UTF_8));
  }
}
