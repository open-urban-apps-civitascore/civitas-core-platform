package de.civitascore.servicegateway.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import de.civitascore.servicegateway.api.GatewayStatus;
import de.civitascore.servicegateway.module.test.TestModuleCalls;
import de.civitascore.servicegateway.module.test.TestModuleConfiguration;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Acceptance criteria of spec 2649 for the core, with the test module and an OPA stub. The tests
 * with a real OPA are in {@link OpaContainerIT}.
 */
@SpringBootTest(
    classes = {ServiceGatewayApplication.class, TestModuleConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"management.server.port=0", "gateway.opa.timeout=500ms"})
@ExtendWith(OutputCaptureExtension.class)
class GatewayRoutesTest {

  private static final OpaStub OPA = OpaStub.start();

  @LocalServerPort int port;
  @Autowired TestModuleCalls calls;
  @MockitoSpyBean GatewayStatus gatewayStatus;

  private GatewayClient client;

  @DynamicPropertySource
  static void opa(DynamicPropertyRegistry registry) {
    registry.add("gateway.opa.url", OPA::url);
  }

  @AfterAll
  static void stopOpa() {
    OPA.close();
  }

  @BeforeEach
  void setUp() {
    client = new GatewayClient(port);
    OPA.reset();
    calls.reset();
  }

  // AC-4
  @Test
  void health_whenOpaAnswers_shouldBeUpWithEachDependency() {
    HttpResponse<String> response = client.get("/health");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"UP\"").contains("\"opa\":\"UP\"");
  }

  // AC-5
  @Test
  void health_whenOpaDoesNotAnswer_shouldBeDegraded() {
    OPA.healthy(false);

    HttpResponse<String> response = client.get("/health");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"DEGRADED\"").contains("\"opa\":\"DOWN\"");
  }

  // AC-6
  @Test
  void routeWithCaller_whenNoOrMalformedCaller_shouldAnswer401(CapturedOutput output) {
    HttpResponse<String> missing = client.get("/v1/test/caller");
    HttpResponse<String> malformed =
        client.send(client.request("/v1/test/caller").header("X-Userinfo", "%%%").GET());

    assertThat(missing.statusCode()).isEqualTo(401);
    assertThat(missing.headers().firstValue("Content-Type").orElseThrow())
        .startsWith("application/problem+json");
    assertThat(missing.body()).contains("urn:civitas:error:unauthenticated");
    assertThat(malformed.statusCode()).isEqualTo(401);
    assertThat(calls.count()).isZero();
  }

  // AC-6, W-21
  @Test
  void anyRoute_whenTokenInUrl_shouldAnswer401AndNotLogTheToken(CapturedOutput output) {
    String token = "eyJhbGciOiJSUzI1NiJ9.secret-" + UUID.randomUUID();

    HttpResponse<String> withCaller =
        client.getAs("alice", "/v1/test/caller?access_token=" + token);
    HttpResponse<String> publicRoute = client.get("/v1/test/public?x=1&access_token=" + token);

    assertThat(withCaller.statusCode()).isEqualTo(401);
    assertThat(withCaller.body()).contains("urn:civitas:error:token-in-url");
    assertThat(publicRoute.statusCode()).isEqualTo(401);
    assertThat(calls.count()).isZero();
    assertThat(output.getAll()).doesNotContain(token);
  }

  // AC-7
  @Test
  void listQuery_whenOpaTooSlow_shouldAnswer503WithoutData(CapturedOutput output) {
    OPA.list("alice", List.of("A", "B", "C"));
    OPA.delay(Duration.ofSeconds(2));
    String correlationId = UUID.randomUUID().toString();

    HttpResponse<String> response =
        client.send(
            client
                .request("/v1/test/items")
                .header("X-Userinfo", GatewayClient.userinfo("alice"))
                .header("X-Request-Id", correlationId)
                .GET());

    assertThat(response.statusCode()).isEqualTo(503);
    assertThat(response.body())
        .contains("urn:civitas:error:opa-unavailable")
        .contains(correlationId)
        .doesNotContain("\"items\"");
    assertThat(output.getAll()).contains("List query failed").contains(correlationId);
  }

  // AC-7, undefined result
  @Test
  void listQuery_whenResultUndefined_shouldAnswer503() {
    HttpResponse<String> response = client.getAs("carol", "/v1/test/items");

    assertThat(response.statusCode()).isEqualTo(503);
  }

  // AC-8
  @Test
  void anyRoute_whenBodyAboveDefaultLimit_shouldAnswer413AsProblem() {
    byte[] body = new byte[1024 * 1024 + 1];

    HttpResponse<String> response = client.postAs("alice", "/v1/test/xml", body);

    assertThat(response.statusCode()).isEqualTo(413);
    assertThat(response.body())
        .contains("urn:civitas:error:content-too-large")
        .doesNotContain("trace")
        .doesNotContain("exception")
        .doesNotContain("de.civitascore");
    assertThat(calls.count()).isZero();
  }

  // AC-9
  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
  void health_whenWriteMethod_shouldAnswer405WithoutModuleCall(String method) {
    HttpResponse<String> response =
        client.send(client.request("/health").method(method, HttpRequest.BodyPublishers.noBody()));

    assertThat(response.statusCode()).isEqualTo(405);
    assertThat(response.headers().firstValue("Allow")).hasValue("GET, HEAD");
    verify(gatewayStatus, never()).check();
  }

  // AC-10
  @Test
  void writeRoute_whenWithinLimit_shouldWriteOneAuditEntryWithoutBody(CapturedOutput output) {
    String secret = "BODY-" + UUID.randomUUID();
    String correlationId = UUID.randomUUID().toString();

    HttpResponse<String> response =
        client.send(
            client
                .request("/v1/test/items/new")
                .header("X-Userinfo", GatewayClient.userinfo("alice"))
                .header("X-Request-Id", correlationId)
                .POST(HttpRequest.BodyPublishers.ofString(secret)));

    assertThat(response.statusCode()).isEqualTo(200);
    List<String> entries = accessEntries(output, correlationId);
    assertThat(entries).hasSize(1);
    assertThat(entries.getFirst())
        .contains("\"caller\":\"alice\"")
        .contains("\"route\":\"/v1/test/items/new\"")
        .contains("\"operation\":\"write\"")
        .contains("\"result\":\"ok\"");
    assertThat(output.getAll()).doesNotContain(secret);
  }

  // AC-10
  @Test
  void writeRoute_whenBodyAboveRouteLimit_shouldAnswer413WithoutModuleCall() {
    byte[] body = new byte[(int) TestModuleConfiguration.ITEMS_BODY_LIMIT + 1];

    HttpResponse<String> withLength = client.postAs("alice", "/v1/test/items/new", body);
    HttpResponse<String> chunked = client.postChunkedAs("alice", "/v1/test/items/new", body);

    assertThat(withLength.statusCode()).isEqualTo(413);
    assertThat(chunked.statusCode()).isEqualTo(413);
    assertThat(calls.count()).isZero();
  }

  // Edge case: the audit entry cannot be written
  @Test
  void writeRoute_whenAccessLogCannotBeWritten_shouldAnswer503WithoutModuleCall() {
    LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    List<Appender<ILoggingEvent>> appenders = new ArrayList<>();
    root.iteratorForAppenders().forEachRemaining(appenders::add);
    appenders.forEach(Appender::stop);
    HttpResponse<String> response;
    try {
      response = client.postAs("alice", "/v1/test/items/new", "x".getBytes(StandardCharsets.UTF_8));
    } finally {
      appenders.forEach(Appender::start);
    }

    assertThat(response.statusCode()).isEqualTo(503);
    assertThat(response.body()).contains("urn:civitas:error:audit-unavailable");
    assertThat(calls.count()).isZero();
  }

  // AC-11
  @Test
  void undeclaredRoute_shouldNeedACaller() {
    HttpResponse<String> without = client.get("/v1/test/undeclared");
    HttpResponse<String> with = client.getAs("alice", "/v1/test/undeclared");

    assertThat(without.statusCode()).isEqualTo(401);
    assertThat(with.statusCode()).isEqualTo(200);
    assertThat(with.body()).contains("\"caller\":\"alice\"");
    assertThat(calls.count()).isEqualTo(1);
  }

  // AC-11
  @Test
  void publicRoute_shouldAnswerWithoutCallerAndIgnoreASentCaller() {
    HttpResponse<String> without = client.get("/v1/test/public");
    HttpResponse<String> forged = client.getAs("mallory", "/v1/test/public");

    assertThat(without.statusCode()).isEqualTo(200);
    assertThat(without.body()).contains("\"caller\":\"anonymous\"");
    assertThat(forged.body()).contains("\"caller\":\"anonymous\"");
  }

  // AC-12
  @Test
  void accessLog_shouldHaveOneEntryPerRequestWithoutSecrets(CapturedOutput output) {
    OPA.list("alice", List.of("A"));
    String granted = UUID.randomUUID().toString();
    String failed = UUID.randomUUID().toString();
    String missing = UUID.randomUUID().toString();
    String bearer = "Bearer secret-" + UUID.randomUUID();

    client.send(
        client
            .request("/v1/test/items")
            .header("X-Userinfo", GatewayClient.userinfo("alice"))
            .header("Authorization", bearer)
            .header("X-Request-Id", granted)
            .GET());
    client.send(
        client
            .request("/v1/test/items")
            .header("X-Userinfo", GatewayClient.userinfo("carol"))
            .header("X-Request-Id", failed)
            .GET());
    client.send(client.request("/v1/test/items").header("X-Request-Id", missing).GET());

    assertThat(accessEntries(output, granted))
        .singleElement()
        .asString()
        .contains("\"caller\":\"alice\"")
        .contains("\"result\":\"ok\"")
        .contains("\"listRule\":\"readable_items\"")
        .contains("\"listSize\":1");
    assertThat(accessEntries(output, failed))
        .singleElement()
        .asString()
        .contains("\"caller\":\"carol\"")
        .contains("\"result\":\"error\"")
        .contains("\"status\":503");
    assertThat(accessEntries(output, missing))
        .singleElement()
        .asString()
        .contains("\"caller\":\"anonymous\"")
        .contains("\"result\":\"unauthenticated\"");
    assertThat(output.getAll())
        .doesNotContain(bearer)
        .doesNotContain(GatewayClient.userinfo("alice"));
  }

  // AC-13
  @Test
  void cors_shouldAllowOnlyTheDeclaredOriginOnTheDeclaredRoute() {
    HttpResponse<String> allowed = preflight("/v1/test/cors", "https://allowed.example");
    HttpResponse<String> other = preflight("/v1/test/cors", "https://other.example");
    HttpResponse<String> otherRoute = preflight("/v1/test/caller", "https://allowed.example");

    assertThat(allowed.statusCode()).isEqualTo(200);
    assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin"))
        .hasValue("https://allowed.example");
    assertThat(other.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    assertThat(other.statusCode()).isEqualTo(403);
    assertThat(otherRoute.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    assertThat(otherRoute.statusCode()).isEqualTo(403);
  }

  // AC-17, with the stub; the real OPA is in OpaContainerIT
  @Test
  void listQuery_shouldShowOnlyWhatTheListAllows() {
    OPA.list("alice", List.of("A", "C"));
    OPA.list("bob", List.of());

    HttpResponse<String> alice = client.getAs("alice", "/v1/test/items");
    HttpResponse<String> bob = client.getAs("bob", "/v1/test/items");
    HttpResponse<String> widened = client.getAs("alice", "/v1/test/items?filter=B");

    assertThat(alice.body()).contains("[\"A\",\"C\"]");
    assertThat(bob.statusCode()).isEqualTo(200);
    assertThat(bob.body()).contains("\"items\":[]");
    assertThat(widened.body()).contains("\"items\":[]");
    assertThat(OPA.lastInput())
        .contains("\"module\":\"test\"")
        .contains("\"route\":\"/v1/test/items\"")
        .contains("\"operation\":\"read\"");
  }

  // Edge case: XML with a DTD
  @Test
  void xmlRoute_whenDtd_shouldAnswer400() {
    String attack =
        "<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><a>&x;</a>";

    HttpResponse<String> response =
        client.postAs("alice", "/v1/test/xml", attack.getBytes(StandardCharsets.UTF_8));

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.body()).contains("urn:civitas:error:xml-rejected").doesNotContain("passwd");
  }

  @Test
  void unknownPath_shouldAnswer404AsProblem() {
    HttpResponse<String> response = client.getAs("alice", "/v1/unknown/x");

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(response.body()).contains("urn:civitas:error:not-found");
  }

  @Test
  void anyRoute_shouldEchoAValidCorrelationIdAndReplaceAnInvalidOne() {
    String valid = UUID.randomUUID().toString();

    HttpResponse<String> kept =
        client.send(client.request("/v1/test/public").header("X-Request-Id", valid).GET());
    HttpResponse<String> replaced =
        client.send(client.request("/v1/test/public").header("X-Request-Id", "not-a-uuid").GET());

    assertThat(kept.headers().firstValue("X-Request-Id")).hasValue(valid);
    assertThat(replaced.headers().firstValue("X-Request-Id").orElseThrow()).hasSize(36);
  }

  private HttpResponse<String> preflight(String path, String origin) {
    return client.send(
        client
            .request(path)
            .header("Origin", origin)
            .header("Access-Control-Request-Method", "GET")
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody()));
  }

  private static List<String> accessEntries(CapturedOutput output, String correlationId) {
    return output
        .getOut()
        .lines()
        .filter(line -> line.contains("\"civitas.access\""))
        .filter(line -> line.contains(correlationId))
        .toList();
  }
}
