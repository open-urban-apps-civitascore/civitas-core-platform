package de.civitascore.servicegateway.application;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.servicegateway.module.test.TestModuleConfiguration;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/**
 * AC-4 and AC-17 with a real OPA and the test policy {@code opa/test-policy.rego}. The same OPA
 * version as the dev environment.
 *
 * <p>Without Docker, start OPA 1.22.0 yourself with the test policy and pass its address: {@code
 * -Dit.opa.url=http://127.0.0.1:8181} or the environment variable {@code IT_OPA_URL}. The test then
 * starts no container.
 */
@SpringBootTest(
    classes = {ServiceGatewayApplication.class, TestModuleConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "management.server.port=0")
class OpaContainerIT {

  private static final int OPA_PORT = 8181;

  @SuppressWarnings("resource")
  private static final GenericContainer<?> OPA =
      new GenericContainer<>("openpolicyagent/opa:1.22.0-static")
          .withCopyFileToContainer(
              MountableFile.forClasspathResource("opa/test-policy.rego"), "/policy/test.rego")
          .withCommand("run", "--server", "--addr", ":" + OPA_PORT, "/policy")
          .withExposedPorts(OPA_PORT)
          .waitingFor(Wait.forHttp("/health").forPort(OPA_PORT));

  private static final String EXTERNAL_OPA =
      System.getProperty("it.opa.url", System.getenv("IT_OPA_URL"));

  static {
    if (EXTERNAL_OPA == null) {
      OPA.start();
    }
  }

  @LocalServerPort int port;
  private GatewayClient client;

  @DynamicPropertySource
  static void opa(DynamicPropertyRegistry registry) {
    registry.add(
        "gateway.opa.url",
        () ->
            EXTERNAL_OPA != null
                ? EXTERNAL_OPA
                : "http://" + OPA.getHost() + ":" + OPA.getMappedPort(OPA_PORT));
  }

  @AfterAll
  static void stop() {
    if (EXTERNAL_OPA == null) {
      OPA.stop();
    }
  }

  @BeforeEach
  void setUp() {
    client = new GatewayClient(port);
  }

  // AC-4
  @Test
  void health_whenOpaAnswers_shouldBeUp() {
    HttpResponse<String> response = client.get("/health");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"UP\"").contains("\"opa\":\"UP\"");
  }

  // AC-17: allowed
  @Test
  void listQuery_whenOpaAllowsSomeEntries_shouldShowOnlyThose() {
    HttpResponse<String> response = client.getAs("alice", "/v1/test/items");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"items\":[\"A\",\"C\"]");
  }

  // AC-17: blocked
  @Test
  void listQuery_whenOpaAllowsNothing_shouldShowNothingWithoutError() {
    HttpResponse<String> empty = client.getAs("bob", "/v1/test/items");
    HttpResponse<String> widened = client.getAs("alice", "/v1/test/items?filter=B");

    assertThat(empty.statusCode()).isEqualTo(200);
    assertThat(empty.body()).contains("\"items\":[]");
    assertThat(widened.body()).contains("\"items\":[]");
  }

  // OPA input contract (spec 2649, section 11, contract 3)
  @Test
  void listQuery_shouldSendTheInputContract() {
    HttpResponse<String> response = client.getAs("dave", "/v1/test/items");

    assertThat(response.body()).contains("\"items\":[\"B\"]");
  }

  // Fail closed: no rule matches, the result is undefined
  @Test
  void listQuery_whenResultUndefined_shouldAnswer503() {
    HttpResponse<String> response = client.getAs("carol", "/v1/test/items");

    assertThat(response.statusCode()).isEqualTo(503);
  }
}
