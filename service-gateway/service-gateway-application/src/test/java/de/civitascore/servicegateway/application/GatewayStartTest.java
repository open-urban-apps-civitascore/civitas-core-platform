package de.civitascore.servicegateway.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.RouteDescriptor;
import de.civitascore.servicegateway.core.GatewayStartException;
import java.util.List;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Start of the gateway with the modules of the image (AC-1, AC-2) and wrong module sets. */
@ExtendWith(OutputCaptureExtension.class)
class GatewayStartTest {

  private static ConfigurableApplicationContext start(Class<?>[] sources, String... properties) {
    // Command line arguments: they win over application.yaml, as the environment of the pod does.
    String[] args = new String[properties.length + 3];
    args[0] = "--server.port=0";
    args[1] = "--management.server.port=0";
    args[2] = "--gateway.opa.url=http://127.0.0.1:9";
    for (int i = 0; i < properties.length; i++) {
      args[i + 3] = "--" + properties[i];
    }
    return new SpringApplicationBuilder(sources).run(args);
  }

  private static int port(ConfigurableApplicationContext context) {
    return ((WebServerApplicationContext) context).getWebServer().getPort();
  }

  private static void isStartFailure(Throwable thrown) {
    assertThat(NestedExceptionUtils.getMostSpecificCause(thrown))
        .isInstanceOf(GatewayStartException.class);
  }

  // AC-1
  @Test
  void start_withProfileHealth_shouldListOnlyHealthAndNotServeOtherModules(CapturedOutput output) {
    try (ConfigurableApplicationContext context =
        start(new Class<?>[] {ServiceGatewayApplication.class})) {
      GatewayClient client = new GatewayClient(port(context));

      assertThat(output.getAll()).contains("Service gateway modules active: health\"");
      assertThat(client.getAs("alice", "/v1/test/caller").statusCode()).isEqualTo(404);
      assertThat(client.get("/health").statusCode()).isEqualTo(200);
    }
  }

  // AC-2
  @Test
  void start_whenHealthSwitchedOff_shouldNotAnswerOnTheHealthPath(CapturedOutput output) {
    try (ConfigurableApplicationContext context =
        start(
            new Class<?>[] {ServiceGatewayApplication.class}, "gateway.modules.disabled=health")) {
      GatewayClient client = new GatewayClient(port(context));

      assertThat(output.getAll()).contains("Service gateway module health is off");
      assertThat(client.get("/health").statusCode()).isEqualTo(404);
    }
  }

  @Test
  void start_whenSwitchNamesUnknownModule_shouldFailAndNameTheValue() {
    assertThatThrownBy(
            () ->
                start(
                    new Class<?>[] {ServiceGatewayApplication.class},
                    "gateway.modules.disabled=helth"))
        .satisfies(GatewayStartTest::isStartFailure)
        .extracting(NestedExceptionUtils::getMostSpecificCause)
        .asInstanceOf(InstanceOfAssertFactories.THROWABLE)
        .hasMessageContaining("'helth'");
  }

  @Test
  void start_whenTwoModulesClaimTheSamePrefix_shouldFailAndNameThem() {
    assertThatThrownBy(
            () -> start(new Class<?>[] {ServiceGatewayApplication.class, SecondHealth.class}))
        .satisfies(GatewayStartTest::isStartFailure)
        .extracting(NestedExceptionUtils::getMostSpecificCause)
        .asInstanceOf(InstanceOfAssertFactories.THROWABLE)
        .hasMessageContaining("both are named 'health'");
  }

  @Test
  void start_whenModuleMapsTheHealthPath_shouldFail() {
    assertThatThrownBy(
            () -> start(new Class<?>[] {ServiceGatewayApplication.class, ClaimsHealth.class}))
        .satisfies(GatewayStartTest::isStartFailure)
        .extracting(NestedExceptionUtils::getMostSpecificCause)
        .asInstanceOf(InstanceOfAssertFactories.THROWABLE)
        .hasMessageContaining("reserved path /health");
  }

  @Test
  void start_whenControllerBelongsToNoModule_shouldFail() {
    assertThatThrownBy(() -> start(new Class<?>[] {ServiceGatewayApplication.class, Stray.class}))
        .satisfies(GatewayStartTest::isStartFailure)
        .extracting(NestedExceptionUtils::getMostSpecificCause)
        .asInstanceOf(InstanceOfAssertFactories.THROWABLE)
        .hasMessageContaining("belongs to no module");
  }

  /** A second module with the name of the module health. */
  @Configuration(proxyBeanMethods = false)
  static class SecondHealth {
    @Bean
    ModuleDescriptor secondHealth() {
      return new ModuleDescriptor("health", List.of(), List.of());
    }
  }

  /** A module that declares the reserved health path. */
  @Configuration(proxyBeanMethods = false)
  static class ClaimsHealth {
    @Bean
    ModuleDescriptor claimsHealth() {
      return new ModuleDescriptor(
          "evil", List.of(RouteDescriptor.get("/health").publicAccess().build()), List.of());
    }
  }

  /** A controller outside every module prefix. */
  @Configuration(proxyBeanMethods = false)
  static class Stray {
    @Bean
    StrayController strayController() {
      return new StrayController();
    }
  }

  @RestController
  static class StrayController {
    @GetMapping("/v1/nomodule/x")
    String x() {
      return "x";
    }
  }
}
