package de.civitascore.servicegateway.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.PageLimits;
import de.civitascore.servicegateway.api.RouteDescriptor;
import de.civitascore.servicegateway.core.BodyBudgetProbe;
import de.civitascore.servicegateway.core.GatewayStartException;
import de.civitascore.servicegateway.module.test.TestModuleConfiguration;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.Socket;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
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
    String[] args = new String[properties.length + 2];
    args[0] = "--server.port=0";
    args[1] = "--management.server.port=0";
    for (int i = 0; i < properties.length; i++) {
      args[i + 2] = "--" + properties[i];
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
          "evil", List.of(RouteDescriptor.get("/health").optionalAccess().build()), List.of());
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

  // R-4: without a structured log format the access log cannot work, so the start stops
  @Test
  void start_whenNoStructuredLogFormat_shouldFail() {
    assertThatThrownBy(
            () ->
                start(
                    new Class<?>[] {ServiceGatewayApplication.class},
                    "logging.structured.format.console="))
        .satisfies(GatewayStartTest::isStartFailure)
        .hasStackTraceContaining("structured log format");
  }

  // R-3: a body that does not fit into the budget gets 503; requests without a body still work
  @Test
  void bodyBudget_whenFull_shouldAnswer503AndKeepRequestsWithoutBody() throws IOException {
    try (ConfigurableApplicationContext context =
        start(
            new Class<?>[] {ServiceGatewayApplication.class, TestModuleConfiguration.class},
            "gateway.limits.buffered-bodies=64KB")) {
      int port = port(context);
      GatewayClient client = new GatewayClient(port);

      // An open chunked request reserves the default limit of its route: the whole budget.
      try (Socket open = openChunkedRequest(port, "/v1/test/caller")) {
        BodyBudgetProbe.awaitFull(context, java.time.Duration.ofSeconds(10));
        HttpResponse<String> write = client.postAs("alice", "/v1/test/items/new", new byte[500]);

        assertThat(write.statusCode()).isEqualTo(503);
        assertThat(write.body()).contains("urn:civitas:error:busy");
        assertThat(client.get("/health").statusCode()).isEqualTo(200);
        // C4-1: a write without a body (no Content-Length, no Transfer-Encoding) takes no budget
        assertThat(statusWithoutBody(port, "/v1/test/items/new")).isNotEqualTo(503);
      }
    }
  }

  // C8-3: an async module handler stops the start (contract 1: no async handlers)
  @Test
  void start_whenAModuleHandlerIsAsync_shouldFail() {
    assertThatThrownBy(
            () ->
                start(
                    new Class<?>[] {
                      ServiceGatewayApplication.class,
                      de.civitascore.servicegateway.probe.AsyncProbeConfiguration.class
                    }))
        .satisfies(GatewayStartTest::isStartFailure)
        .hasStackTraceContaining("is async (Callable)");
  }

  // C8-3: a handler that is async through the type variable of a generic base also stops the start
  @Test
  void start_whenAModuleHandlerIsAsyncThroughAGenericBase_shouldFail() {
    assertThatThrownBy(
            () ->
                start(
                    new Class<?>[] {
                      ServiceGatewayApplication.class,
                      de.civitascore.servicegateway.probe.GenericAsyncProbeConfiguration.class
                    }))
        .satisfies(GatewayStartTest::isStartFailure)
        .hasStackTraceContaining("is async (Callable)");
  }

  // A maximum page size below 1 stops the start; a positive value stays as configured
  @Test
  void start_whenMaxPageSizeIsBelowOne_shouldFail() {
    for (String value : List.of("-1", "0")) {
      assertThatThrownBy(
              () ->
                  start(
                      new Class<?>[] {ServiceGatewayApplication.class},
                      "gateway.limits.max-page-size=" + value))
          .as(value)
          .satisfies(GatewayStartTest::isStartFailure)
          .hasStackTraceContaining("gateway.limits.max-page-size must be at least 1");
    }
  }

  @Test
  void start_whenMaxPageSizeIsPositive_shouldKeepIt() {
    try (ConfigurableApplicationContext context =
        start(new Class<?>[] {ServiceGatewayApplication.class}, "gateway.limits.max-page-size=7")) {
      PageLimits limits = context.getBean(PageLimits.class);

      assertThat(limits.maxPageSize()).isEqualTo(7);
      assertThat(limits.pageSize(null)).isEqualTo(7);
      assertThat(limits.pageSize(100)).isEqualTo(7);
    }
  }

  // C9-1: async processing that the start check cannot see ends synchronously with 500
  @Test
  void asyncAtRunTime_shouldAnswer500WithoutRunningTheLateModuleCode() throws InterruptedException {
    de.civitascore.servicegateway.probe.AsyncRuntimeProbeConfiguration.LATE_RUNS.set(0);
    try (ConfigurableApplicationContext context =
        start(
            new Class<?>[] {
              ServiceGatewayApplication.class,
              de.civitascore.servicegateway.probe.AsyncRuntimeProbeConfiguration.class
            })) {
      GatewayClient client = new GatewayClient(port(context));

      for (String path : List.of("/v1/probe/object", "/v1/probe/start")) {
        HttpResponse<String> response = client.get(path);

        assertThat(response.statusCode()).as(path).isEqualTo(500);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow())
            .startsWith("application/problem+json");
        assertThat(response.body()).as(path).contains("correlationId");
      }
      Thread.sleep(300);
      assertThat(de.civitascore.servicegateway.probe.AsyncRuntimeProbeConfiguration.LATE_RUNS)
          .hasValue(0);
    }
  }

  // C5-3: a body limit above the budget stops the start
  @Test
  void start_whenARouteLimitIsAboveTheBudget_shouldFail() {
    assertThatThrownBy(
            () ->
                start(
                    new Class<?>[] {ServiceGatewayApplication.class, TestModuleConfiguration.class},
                    "gateway.limits.buffered-bodies=1KB"))
        .satisfies(GatewayStartTest::isStartFailure)
        .hasStackTraceContaining("buffered-bodies");
  }

  /** Starts a chunked GET with one chunk and keeps it open. */
  private static Socket openChunkedRequest(int port, String path) throws IOException {
    Socket socket = new Socket(InetAddress.getLoopbackAddress(), port);
    String request =
        "GET "
            + path
            + " HTTP/1.1\r\nHost: localhost\r\nX-Userinfo: "
            + GatewayClient.userinfo("alice")
            + "\r\nTransfer-Encoding: chunked\r\n\r\n1\r\nx\r\n";
    socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
    socket.getOutputStream().flush();
    return socket;
  }

  /** Sends a POST without Content-Length and without body, which the HTTP client cannot do. */
  private static int statusWithoutBody(int port, String path) {
    try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
      String request =
          "POST "
              + path
              + " HTTP/1.1\r\nHost: localhost\r\nX-Userinfo: "
              + GatewayClient.userinfo("alice")
              + "\r\nConnection: close\r\n\r\n";
      socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
      String statusLine =
          new BufferedReader(
                  new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII))
              .readLine();
      return Integer.parseInt(statusLine.split(" ")[1]);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
