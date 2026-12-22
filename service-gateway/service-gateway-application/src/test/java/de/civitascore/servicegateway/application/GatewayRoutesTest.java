package de.civitascore.servicegateway.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import de.civitascore.servicegateway.api.AllowedScopes;
import de.civitascore.servicegateway.api.GatewayStatus;
import de.civitascore.servicegateway.module.test.TestDependency;
import de.civitascore.servicegateway.module.test.TestItem;
import de.civitascore.servicegateway.module.test.TestModuleCalls;
import de.civitascore.servicegateway.module.test.TestModuleConfiguration;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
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
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Acceptance criteria of spec 2649 for the core, with the test module. The client sends the scope
 * headers as APISIX gives them from OPA.
 */
@SpringBootTest(
    classes = {ServiceGatewayApplication.class, TestModuleConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "gateway.modules.test.greeting=hello",
      "gateway.modules.test.cors.allowed-origins=https://allowed.example"
    })
@ExtendWith(OutputCaptureExtension.class)
class GatewayRoutesTest {

  @LocalServerPort int port;
  @LocalManagementPort int managementPort;
  @Autowired TestModuleCalls calls;
  @Autowired TestDependency testDependency;
  @MockitoSpyBean GatewayStatus gatewayStatus;

  private GatewayClient client;

  @BeforeEach
  void setUp() {
    client = new GatewayClient(port);
    calls.reset();
    testDependency.up(true);
  }

  // AC-4
  @Test
  void health_shouldBeUpWithEachDependency() {
    HttpResponse<String> response = client.get("/health");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"UP\"").contains("\"test-db\":\"UP\"");
    assertThat(response.body()).doesNotContain("opa");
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
    HttpResponse<String> openRoute = client.get("/v1/test/public?x=1&access_token=" + token);
    HttpResponse<String> encoded = client.getAs("alice", "/v1/test/caller?access%5Ftoken=" + token);
    HttpResponse<String> encodedLetter =
        client.getAs("alice", "/v1/test/caller?%61ccess_token=" + token);

    assertThat(encoded.statusCode()).isEqualTo(401);
    assertThat(encodedLetter.statusCode()).isEqualTo(401);
    assertThat(withCaller.statusCode()).isEqualTo(401);
    assertThat(withCaller.body()).contains("urn:civitas:error:token-in-url");
    assertThat(openRoute.statusCode()).isEqualTo(401);
    assertThat(calls.count()).isZero();
    assertThat(output.getAll()).doesNotContain(token);
  }

  // AC-7
  @Test
  void scopes_whenHeaderMissing_shouldAnswer403WithoutData(CapturedOutput output) {
    String correlationId = UUID.randomUUID().toString();

    HttpResponse<String> response =
        client.send(client.requestAs("alice", "/v1/test/items", correlationId).GET());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.body())
        .contains("urn:civitas:error:scopes-missing")
        .contains(correlationId)
        .doesNotContain("\"items\"");
    assertThat(output.getAll()).contains("Allowed scopes rejected");
    assertThat(accessEntries(output, correlationId))
        .singleElement()
        .asString()
        .contains("\"result\":\"rejected\"")
        .contains("\"status\":403");
  }

  // AC-7, invalid values
  @Test
  void scopes_whenHeaderInvalid_shouldAnswer403WithoutData(CapturedOutput output) {
    String secret = "not-a-uuid-" + UUID.randomUUID();
    for (String[] headers :
        new String[][] {
          {AllowedScopes.SCOPE_HEADER, secret},
          {AllowedScopes.SCOPE_HEADER, "*," + TestItem.SCOPE_A},
        }) {
      HttpResponse<String> response =
          client.send(
              client.requestAs("alice", "/v1/test/items").header(headers[0], headers[1]).GET());

      assertThat(response.statusCode()).isEqualTo(403);
      assertThat(response.body()).doesNotContain("\"items\"");
    }
    client.scopesOf("alice", "A");
    HttpResponse<String> badPool =
        client.send(
            client
                .requestAs("alice", "/v1/test/items")
                .header(AllowedScopes.POOL_HEADER, "x")
                .GET());

    assertThat(badPool.statusCode()).isEqualTo(403);
    assertThat(output.getAll()).doesNotContain(secret);
    assertThat(calls.count()).isEqualTo(3);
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
  void writeRoute_whenWithinLimit_shouldWriteTheAuditEntriesWithoutBody(CapturedOutput output) {
    String secret = "BODY-" + UUID.randomUUID();
    String correlationId = UUID.randomUUID().toString();

    HttpResponse<String> response =
        client.send(
            client
                .requestAs("alice", "/v1/test/items/new", correlationId)
                .POST(HttpRequest.BodyPublishers.ofString(secret)));

    assertThat(response.statusCode()).isEqualTo(200);
    List<String> entries = accessEntries(output, correlationId);
    assertThat(entries).hasSize(2);
    assertThat(entries.getFirst())
        .contains("\"caller\":\"alice\"")
        .contains("\"operation\":\"write\"")
        .contains("\"result\":\"started\"");
    assertThat(entries.getLast())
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
    HttpResponse<String> response =
        withFailingStdout(
            () ->
                client.postAs("alice", "/v1/test/items/new", "x".getBytes(StandardCharsets.UTF_8)));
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
  void openRoute_shouldAnswerWithoutCallerAndKeepASentCaller() {
    HttpResponse<String> without = client.get("/v1/test/public");
    HttpResponse<String> withCaller = client.getAs("alice", "/v1/test/public");

    assertThat(without.statusCode()).isEqualTo(200);
    assertThat(without.body()).contains("\"caller\":\"anonymous\"");
    // No mode ignores a sent caller: its scopes would reach the module as "anonymous" (C11-1).
    assertThat(withCaller.body()).contains("\"caller\":\"alice\"");
  }

  // AC-12
  @Test
  void accessLog_shouldHaveOneEntryPerRequestWithoutSecrets(CapturedOutput output) {
    client.scopesOf("alice", "A");
    String granted = UUID.randomUUID().toString();
    String failed = UUID.randomUUID().toString();
    String missing = UUID.randomUUID().toString();
    String bearer = "Bearer secret-" + UUID.randomUUID();

    client.send(
        client
            .requestAs("alice", "/v1/test/items")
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
        .contains("\"scopes\":\"1\"")
        .contains("\"pools\":0")
        .doesNotContain(TestItem.SCOPE_A.toString());
    assertThat(accessEntries(output, failed))
        .singleElement()
        .asString()
        .contains("\"caller\":\"carol\"")
        .contains("\"result\":\"rejected\"")
        .contains("\"status\":403");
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

  // AC-17: the allowed scopes from the headers
  @Test
  void scopes_shouldShowOnlyWhatTheScopesAllow() {
    client.scopesOf("alice", "A", "C");
    client.scopes("bob", "");
    client.scopes("tenant", "*");

    HttpResponse<String> alice = client.getAs("alice", "/v1/test/items");
    HttpResponse<String> bob = client.getAs("bob", "/v1/test/items");
    HttpResponse<String> tenant = client.getAs("tenant", "/v1/test/items");
    HttpResponse<String> pool =
        client.send(
            client
                .requestAs("bob", "/v1/test/items")
                .header(AllowedScopes.POOL_HEADER, TestItem.POOL_B.toString())
                .GET());
    HttpResponse<String> widened = client.getAs("alice", "/v1/test/items?filter=B");

    assertThat(alice.body()).contains("[\"A\",\"C\"]");
    assertThat(bob.statusCode()).isEqualTo(200);
    assertThat(bob.body()).contains("\"items\":[]");
    assertThat(tenant.body()).contains("[\"A\",\"B\",\"C\"]");
    assertThat(pool.body()).contains("[\"B\"]");
    assertThat(widened.body()).contains("\"items\":[]");
  }

  // Edge case "very many scopes": 5,000 scope ids (about 185 KB) fit below the limit of 256 KB
  @Test
  void scopes_whenVeryManyScopes_shouldStillFilter() {
    String many =
        Stream.concat(
                Stream.of(TestItem.SCOPE_A.toString()),
                IntStream.range(0, 4_999).mapToObj(i -> UUID.randomUUID().toString()))
            .collect(Collectors.joining(","));
    client.scopes("alice", many);

    HttpResponse<String> response = client.getAs("alice", "/v1/test/items");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("[\"A\"]");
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

  // A failing Logback appender (any logger) neither blocks writes nor loses the audit entries
  @Test
  void writeRoute_whenALogbackAppenderFails_shouldStillWriteAndAudit(CapturedOutput output) {
    LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    AppenderBase<ILoggingEvent> failing =
        new AppenderBase<>() {
          @Override
          protected void append(ILoggingEvent event) {
            throw new IllegalStateException("output blocked");
          }
        };
    failing.setContext(context);
    failing.start();
    root.addAppender(failing);
    String correlationId = UUID.randomUUID().toString();
    HttpResponse<String> response;
    try {
      for (int i = 0; i < 5; i++) {
        LoggerFactory.getLogger("other").info("read before the write");
      }
      response =
          client.send(
              client
                  .requestAs("alice", "/v1/test/items/new", correlationId)
                  .POST(HttpRequest.BodyPublishers.ofString("x")));
    } finally {
      root.detachAppender(failing);
      failing.stop();
    }

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(accessEntries(output, correlationId)).hasSize(2);
  }

  // An error that escapes the module code is 500 in the audit entry
  @Test
  void writeRoute_whenModuleCodeThrowsAnError_shouldAuditStatus500(CapturedOutput output) {
    String correlationId = UUID.randomUUID().toString();

    HttpResponse<String> response =
        client.send(
            client
                .requestAs("alice", "/v1/test/fail", correlationId)
                .POST(HttpRequest.BodyPublishers.noBody()));

    assertThat(response.statusCode()).isEqualTo(500);
    assertThat(response.body()).doesNotContain("module code failed");
    assertThat(accessEntries(output, correlationId).getLast())
        .contains("\"result\":\"error\"")
        .contains("\"status\":500");
  }

  // A form with a bad escape or too many parameters gets 400 from the core
  @Test
  void writeRoute_whenFormInvalid_shouldAnswer400WithoutModuleCall() {
    String tooMany = formWithParameters(1001);

    for (String body : List.of("name=%GG", "name=%", "name=ok&other=%zz", tooMany)) {
      HttpResponse<String> response =
          client.send(
              client
                  .requestAs("alice", "/v1/test/form")
                  .header("Content-Type", "application/x-www-form-urlencoded")
                  .POST(HttpRequest.BodyPublishers.ofString(body)));

      assertThat(response.statusCode()).isEqualTo(400);
      assertThat(response.body()).contains("urn:civitas:error:invalid-form");
    }
    assertThat(calls.count()).isZero();
  }

  // C6-2: the limit counts the pairs in the charset of the request, not the byte 0x26
  @Test
  void putForm_whenCharsetEncodesTheAmpersandOtherwise_shouldStillCountThePairs() {
    org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.charset.Charset.isSupported("IBM037"));
    byte[] body = formWithParameters(1001).getBytes(java.nio.charset.Charset.forName("IBM037"));

    HttpResponse<String> response =
        client.send(
            client
                .request("/v1/test/form-put")
                .header("X-Userinfo", GatewayClient.userinfo("alice"))
                .header("Content-Type", "application/x-www-form-urlencoded;charset=IBM037")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(body)));

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.body()).contains("urn:civitas:error:invalid-form");
    assertThat(calls.count()).isZero();
  }

  // Empty segments ("&&") are no parameters and do not count against the limit
  @Test
  void postForm_whenManyEmptySegments_shouldNotCountThem() {
    HttpResponse<String> response =
        client.send(
            client
                .request("/v1/test/form")
                .header("X-Userinfo", GatewayClient.userinfo("alice"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("&".repeat(2000) + "name=x")));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"name\":\"x\"");
  }

  // R-1, R-8: forms of PUT are checked by the core before Spring parses them
  @Test
  void putForm_whenInvalid_shouldAnswer400AndWhenValidReachTheModule() {
    String tooMany = formWithParameters(1001);

    for (String[] form :
        List.of(
            new String[] {"application/x-www-form-urlencoded", tooMany},
            new String[] {"application/x-www-form-urlencoded", "name=%GG"},
            new String[] {"application/x-www-form-urlencoded;charset=foo", "name=x"})) {
      HttpResponse<String> response = putForm(form[0], form[1]);
      String testCase = form[0] + " " + form[1].substring(0, Math.min(10, form[1].length()));

      assertThat(response.statusCode()).as(testCase).isEqualTo(400);
      assertThat(response.body()).as(testCase).contains("urn:civitas:error:invalid-form");
    }
    assertThat(calls.count()).isZero();
    HttpResponse<String> valid = putForm("application/x-www-form-urlencoded", "name=Gr%C3%BCn");
    assertThat(valid.statusCode()).isEqualTo(200);
    assertThat(valid.body()).contains("\"name\":\"Grün\"");
  }

  // R-2: the limit counts the values of the query and of the form together
  @Test
  void postForm_whenQueryAndFormTogetherAboveTheLimit_shouldAnswer400() {
    String query = IntStream.range(0, 1000).mapToObj(i -> "a=1").collect(Collectors.joining("&"));

    HttpResponse<String> response =
        client.send(
            client
                .request("/v1/test/form?" + query)
                .header("X-Userinfo", GatewayClient.userinfo("alice"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("name=x")));

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(calls.count()).isZero();
  }

  // R-6: MDC keys of a module do not remove the access log entry
  @Test
  void accessLog_whenModuleSetsMdcKeysWithFieldNames_shouldStillWriteTheEntry(
      CapturedOutput output) {
    String correlationId = UUID.randomUUID().toString();

    HttpResponse<String> response =
        client.send(client.requestAs("alice", "/v1/test/mdc", correlationId).GET());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(accessEntries(output, correlationId))
        .singleElement()
        .asString()
        .contains("\"route\":\"/v1/test/mdc\"")
        .contains("\"caller\":\"alice\"");
  }

  // R-5: liveness is down while stdout fails, so Kubernetes restarts the pod
  @Test
  void liveness_whenStdoutFails_shouldBeDown() {
    HttpResponse<String> liveness =
        withFailingStdout(
            () -> {
              client.postAs("alice", "/v1/test/items/new", "x".getBytes(StandardCharsets.UTF_8));
              return new GatewayClient(managementPort).get("/actuator/health/liveness");
            });

    assertThat(liveness.statusCode()).isEqualTo(503);
    assertThat(new GatewayClient(managementPort).get("/actuator/health/liveness").statusCode())
        .isEqualTo(200);
  }

  // AC-18: access mode optional
  @Test
  void optionalRoute_shouldTakeTheCallerOrAnonymousAndFilterWithTheScopes(CapturedOutput output) {
    client.scopesOf("alice", "A", "C");
    client.scopesOf("anonymous", "A");
    String anonymousRead = UUID.randomUUID().toString();

    HttpResponse<String> withCaller = client.getAs("alice", "/v1/test/optional/items");
    HttpResponse<String> anonymous =
        client.send(
            client.request("/v1/test/optional/items").header("X-Request-Id", anonymousRead).GET());
    HttpResponse<String> malformed =
        client.send(client.request("/v1/test/optional/items").header("X-Userinfo", "%%%").GET());
    client.scopes("anonymous", null);
    client.scopes("alice", null);
    HttpResponse<String> anonymousWithoutScopes = client.get("/v1/test/optional/items");
    HttpResponse<String> callerWithoutScopes = client.getAs("alice", "/v1/test/optional/items");
    // #2806: OPA gives a pool and an empty scope header, APISIX forwards only the pool header
    HttpResponse<String> callerWithPoolOnly =
        client.send(
            client
                .requestAs("alice", "/v1/test/optional/items")
                .header(AllowedScopes.POOL_HEADER, TestItem.POOL_B.toString())
                .GET());

    assertThat(withCaller.body()).contains("\"caller\":\"alice\"").contains("[\"A\",\"C\"]");
    assertThat(anonymous.statusCode()).isEqualTo(200);
    assertThat(anonymous.body()).contains("\"caller\":\"anonymous\"").contains("[\"A\"]");
    assertThat(malformed.statusCode()).isEqualTo(401);
    // Without a scope header, anonymous and a caller get empty scopes on an optional route (#2806);
    // a caller keeps the Data pools of its pool header.
    assertThat(anonymousWithoutScopes.statusCode()).isEqualTo(200);
    assertThat(anonymousWithoutScopes.body()).contains("\"items\":[]");
    assertThat(callerWithoutScopes.statusCode()).isEqualTo(200);
    assertThat(callerWithoutScopes.body())
        .contains("\"caller\":\"alice\"")
        .contains("\"items\":[]");
    assertThat(callerWithPoolOnly.statusCode()).isEqualTo(200);
    assertThat(callerWithPoolOnly.body()).contains("\"items\":[\"B\"]");
    assertThat(calls.count()).isEqualTo(5);
    // C4-6: an anonymous request gets an entry because its module read the scopes.
    assertThat(accessEntries(output, anonymousRead))
        .singleElement()
        .asString()
        .contains("\"caller\":\"anonymous\"")
        .contains("\"scopes\":\"1\"");
  }

  // AC-20: a POST declared as a read
  @Test
  void postRead_shouldBeAReadWithoutAuditButWithTheBodyLimit(CapturedOutput output) {
    client.scopesOf("alice", "B");
    String correlationId = UUID.randomUUID().toString();

    HttpResponse<String> search =
        client.send(
            client
                .requestAs("alice", "/v1/test/search", correlationId)
                .POST(HttpRequest.BodyPublishers.ofString("query")));
    HttpResponse<String> withoutLog =
        withFailingStdout(
            () -> client.postAs("alice", "/v1/test/search", "q".getBytes(StandardCharsets.UTF_8)));
    HttpResponse<String> tooLarge =
        client.postAs(
            "alice",
            "/v1/test/search",
            new byte[(int) TestModuleConfiguration.ITEMS_BODY_LIMIT + 1]);

    assertThat(search.statusCode()).isEqualTo(200);
    assertThat(search.body()).contains("[\"B\"]");
    assertThat(accessEntries(output, correlationId))
        .singleElement()
        .asString()
        .contains("\"operation\":\"read\"")
        .doesNotContain("\"result\":\"started\"");
    assertThat(withoutLog.statusCode()).isEqualTo(200);
    assertThat(tooLarge.statusCode()).isEqualTo(413);
  }

  // AC-21: settings per module; a required dependency of a module controls the readiness
  @Test
  void moduleSettings_shouldReachTheModuleAndItsDependencyTheReadiness() {
    GatewayClient management = new GatewayClient(managementPort);

    HttpResponse<String> settings = client.getAs("alice", "/v1/test/settings");
    testDependency.up(false);
    HttpResponse<String> notReady = management.get("/actuator/health/readiness");
    HttpResponse<String> health = client.get("/health");
    testDependency.up(true);
    HttpResponse<String> ready = management.get("/actuator/health/readiness");

    assertThat(settings.body()).contains("\"greeting\":\"hello\"");
    assertThat(notReady.statusCode()).isEqualTo(503);
    assertThat(health.statusCode()).isEqualTo(503);
    assertThat(health.body()).contains("\"test-db\":\"DOWN\"");
    assertThat(ready.statusCode()).isEqualTo(200);
  }

  // AC-23: the error renderer of a route
  @Test
  void renderedRoute_shouldAnswerErrorsInTheFormatOfItsRenderer() {
    HttpResponse<String> unauthenticated = client.get("/v1/test/rendered");
    HttpResponse<String> method =
        client.send(
            client
                .requestAs("alice", "/v1/test/rendered")
                .POST(HttpRequest.BodyPublishers.noBody()));
    HttpResponse<String> tooLarge =
        client.send(
            client
                .requestAs("alice", "/v1/test/rendered")
                .method("GET", HttpRequest.BodyPublishers.ofByteArray(new byte[1024 * 1024 + 1])));
    HttpResponse<String> noScopes = client.getAs("alice", "/v1/test/rendered");
    HttpResponse<String> container =
        client.send(
            client
                .requestAs("alice", "/v1/test/rendered")
                .header("X-Large", "a".repeat(300_000))
                .GET());

    assertRendered(unauthenticated, 401, "unauthenticated");
    assertRendered(method, 405, "method-not-allowed");
    assertRendered(tooLarge, 413, "content-too-large");
    assertRendered(noScopes, 403, "scopes-missing");
    assertRendered(container, 400, "http-400");
  }

  // AC-23: a renderer that fails, and a route without renderer, answer in RFC 9457
  @Test
  void brokenRenderer_shouldFallBackToRfc9457() {
    HttpResponse<String> broken = client.get("/v1/test/rendered-broken");
    HttpResponse<String> error = client.get("/v1/test/rendered-error");
    HttpResponse<String> other = client.get("/v1/test/caller");

    for (HttpResponse<String> response : List.of(broken, error, other)) {
      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(response.headers().firstValue("Content-Type").orElseThrow())
          .startsWith("application/problem+json");
    }
  }

  // Q-12: Prometheus endpoint on the management port
  @Test
  void prometheus_shouldAnswerOnTheManagementPort() {
    HttpResponse<String> response = new GatewayClient(managementPort).get("/actuator/prometheus");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("jvm_memory");
    // C4-5: only health and prometheus on the management port
    assertThat(new GatewayClient(managementPort).get("/actuator/metrics").statusCode())
        .isEqualTo(404);
  }

  private static void assertRendered(HttpResponse<String> response, int status, String code) {
    assertThat(response.statusCode()).as(code).isEqualTo(status);
    assertThat(response.headers().firstValue("Content-Type").orElseThrow())
        .as(code)
        .startsWith(TestModuleConfiguration.RENDERED_TYPE);
    assertThat(response.body())
        .as(code)
        .contains("status=\"" + status + "\"")
        .contains("code=\"" + code + "\"")
        .contains("correlationId=\"");
  }

  private static String formWithParameters(int count) {
    return IntStream.range(0, count).mapToObj(i -> "p" + i + "=1").collect(Collectors.joining("&"));
  }

  // C5-2, C6-1: a renderer with an invalid or a wildcard content type falls back to RFC 9457 and
  // keeps the status
  @ParameterizedTest
  @ValueSource(strings = {"/v1/test/rendered-badtype", "/v1/test/rendered-wildcard"})
  void renderer_whenContentTypeInvalid_shouldKeepTheStatusInRfc9457(String path) {
    HttpResponse<String> noScopes = client.getAs("alice", path);
    HttpResponse<String> unauthenticated = client.get(path);

    assertThat(noScopes.statusCode()).isEqualTo(403);
    assertThat(unauthenticated.statusCode()).isEqualTo(401);
    for (HttpResponse<String> response : List.of(noScopes, unauthenticated)) {
      assertThat(response.headers().firstValue("Content-Type").orElseThrow())
          .startsWith("application/problem+json");
    }
  }

  // C7-1: the rules of one route never apply to the handler of another route
  @Test
  void mappingCondition_whenSpringFallsBackToAnotherHandler_shouldAnswer404WithoutModuleCall() {
    HttpResponse<String> withCondition = client.get("/v1/test/cond/open?format=json");
    HttpResponse<String> fallback = client.get("/v1/test/cond/open");

    assertThat(withCondition.statusCode()).isEqualTo(200);
    assertThat(withCondition.body()).contains("\"caller\":\"anonymous\"");
    assertThat(fallback.statusCode()).isEqualTo(404);
    assertThat(fallback.body()).contains("urn:civitas:error:not-found");
    assertThat(calls.count()).isEqualTo(1);
  }

  // X4-2: the default body limit is 64 KB
  @Test
  void anyRoute_whenBodyAtAndAboveTheDefaultLimitOf64Kb_shouldAcceptAndThenAnswer413() {
    HttpResponse<String> atLimit = getWithBody("/v1/test/caller", 64 * 1024);
    HttpResponse<String> aboveLimit = getWithBody("/v1/test/caller", 64 * 1024 + 1);

    assertThat(atLimit.statusCode()).isEqualTo(200);
    assertThat(aboveLimit.statusCode()).isEqualTo(413);
  }

  // X4-1: HEAD is allowed from a CORS origin where GET is
  @Test
  void cors_whenHeadFromAllowedOrigin_shouldBeAllowed() {
    HttpResponse<String> head =
        client.send(
            client
                .request("/v1/test/cors")
                .header("X-Userinfo", GatewayClient.userinfo("alice"))
                .header("Origin", "https://allowed.example")
                .method("HEAD", HttpRequest.BodyPublishers.noBody()));

    assertThat(head.statusCode()).isEqualTo(200);
    assertThat(head.headers().firstValue("Access-Control-Allow-Origin"))
        .hasValue("https://allowed.example");
  }

  // C4-2: a claim with the value null is a missing claim, not an error
  @Test
  void caller_whenAClaimIsNull_shouldStillBeTheCaller() {
    String userinfo =
        Base64.getEncoder()
            .encodeToString("{\"sub\":\"alice\",\"email\":null}".getBytes(StandardCharsets.UTF_8));

    HttpResponse<String> response =
        client.send(client.request("/v1/test/caller").header("X-Userinfo", userinfo).GET());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"caller\":\"alice\"");
  }

  private HttpResponse<String> getWithBody(String path, int size) {
    return client.send(
        client
            .request(path)
            .header("X-Userinfo", GatewayClient.userinfo("alice"))
            .method("GET", HttpRequest.BodyPublishers.ofByteArray(new byte[size])));
  }

  private HttpResponse<String> putForm(String contentType, String body) {
    return client.send(
        client
            .requestAs("alice", "/v1/test/form-put")
            .header("Content-Type", contentType)
            .PUT(HttpRequest.BodyPublishers.ofString(body)));
  }

  // AC-8: framework errors carry the type and the correlation id of the core
  @Test
  void writeRoute_whenParameterMissing_shouldAnswer400AsProblemOfTheCore() {
    HttpResponse<String> response =
        client.send(
            client
                .requestAs("alice", "/v1/test/form")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("other=1")));

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(response.body())
        .contains("urn:civitas:error:http-400")
        .contains("correlationId")
        .contains("urn:civitas:request:")
        .doesNotContain("/v1/test/form")
        .doesNotContain("name");
  }

  // Decision of 2026-11-10: an anonymous write is audited like every write
  @Test
  void anonymousWrite_shouldHaveTheAuditEntriesWithCallerAnonymous(CapturedOutput output) {
    String correlationId = UUID.randomUUID().toString();

    HttpResponse<String> response =
        client.send(
            client
                .request("/v1/test/public/new")
                .header("X-Request-Id", correlationId)
                .POST(HttpRequest.BodyPublishers.ofString("x")));

    assertThat(response.statusCode()).isEqualTo(200);
    List<String> entries = accessEntries(output, correlationId);
    assertThat(entries).hasSize(2);
    assertThat(entries.getFirst())
        .contains("\"caller\":\"anonymous\"")
        .contains("\"operation\":\"write\"")
        .contains("\"result\":\"started\"");
    assertThat(entries.getLast())
        .contains("\"caller\":\"anonymous\"")
        .contains("\"result\":\"ok\"");
  }

  @Test
  void anonymousWrite_whenAccessLogCannotBeWritten_shouldAnswer503WithoutModuleCall() {
    HttpResponse<String> response =
        withFailingStdout(
            () ->
                client.send(
                    client
                        .request("/v1/test/public/new")
                        .POST(HttpRequest.BodyPublishers.ofString("x"))));
    assertThat(response.statusCode()).isEqualTo(503);
    assertThat(calls.count()).isZero();
  }

  // AC-8: the limit applies to every request with a body
  @Test
  void readRoute_whenBodyAboveDefaultLimit_shouldAnswer413() {
    byte[] body = new byte[1024 * 1024 + 1];

    HttpResponse<String> response =
        client.send(
            client
                .requestAs("alice", "/v1/test/caller")
                .method("GET", HttpRequest.BodyPublishers.ofByteArray(body)));

    assertThat(response.statusCode()).isEqualTo(413);
    assertThat(calls.count()).isZero();
  }

  // A form POST reaches the module with its parameters
  @Test
  void writeRoute_whenFormBody_shouldGiveTheParametersToTheModule() {
    HttpResponse<String> response =
        client.send(
            client
                .requestAs("alice", "/v1/test/form")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("name=Gr%C3%BCn+gelb")));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"name\":\"Grün gelb\"");
  }

  // L-4: a parser message can contain body text
  @Test
  void xmlRoute_whenMalformed_shouldNotLogBodyText(CapturedOutput output) {
    String secret = "BODYSECRET" + UUID.randomUUID().toString().replace("-", "");

    HttpResponse<String> response =
        client.postAs(
            "alice",
            "/v1/test/xml",
            ("<" + secret + "></mismatch>").getBytes(StandardCharsets.UTF_8));

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(output.getAll()).contains("XML rejected").doesNotContain(secret);
  }

  // AC-8: errors that Tomcat or Spring answer are RFC 9457 problems
  @Test
  void anyRoute_whenContainerRejectsTheRequest_shouldAnswerWithAProblem() {
    HttpResponse<String> trace =
        client.send(client.request("/health").method("TRACE", HttpRequest.BodyPublishers.noBody()));
    HttpResponse<String> encodedSlash = client.getAs("alice", "/v1/test%2Fcaller");
    HttpResponse<String> largeHeader =
        client.send(client.request("/health").header("X-Large", "a".repeat(300_000)).GET());
    HttpResponse<String> lowerCaseMethod =
        client.send(client.request("/health").method("get", HttpRequest.BodyPublishers.noBody()));
    HttpResponse<String> badParameter = client.getAs("alice", "/v1/test/items?pageSize=abc123xyz");

    for (HttpResponse<String> response :
        List.of(trace, encodedSlash, largeHeader, lowerCaseMethod, badParameter)) {
      assertThat(response.statusCode()).isBetween(400, 499);
      assertThat(response.headers().firstValue("Content-Type").orElseThrow())
          .startsWith("application/problem+json");
      assertThat(response.body())
          .contains("urn:civitas:error:")
          .contains("urn:civitas:request:")
          .contains("correlationId")
          .doesNotContain("Tomcat")
          .doesNotContain("abc123xyz");
    }
    assertThat(trace.statusCode()).isEqualTo(405);
    assertThat(lowerCaseMethod.statusCode()).isEqualTo(405);
    assertThat(lowerCaseMethod.headers().firstValue("Allow")).hasValue("GET, HEAD");
  }

  // AC-13: a request from another origin gets a problem, not plain text
  @Test
  void cors_whenRequestFromOtherOrigin_shouldAnswer403AsProblem() {
    HttpResponse<String> response =
        client.send(
            client
                .requestAs("alice", "/v1/test/cors")
                .header("Origin", "https://other.example")
                .GET());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.body()).contains("urn:civitas:error:cors-not-allowed");
    assertThat(calls.count()).isZero();
  }

  // AC-12: requests that the core rejects also get an entry
  @Test
  void accessLog_whenMethodOrOriginRejected_shouldHaveAnEntry(CapturedOutput output) {
    String method = UUID.randomUUID().toString();
    String origin = UUID.randomUUID().toString();

    client.send(
        client
            .requestAs("alice", "/v1/test/caller", method)
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody()));
    client.send(
        client
            .requestAs("alice", "/v1/test/cors", origin)
            .header("Origin", "https://other.example")
            .GET());

    assertThat(accessEntries(output, method))
        .singleElement()
        .asString()
        .contains("\"caller\":\"alice\"")
        .contains("\"result\":\"rejected\"")
        .contains("\"status\":405");
    assertThat(accessEntries(output, origin))
        .singleElement()
        .asString()
        .contains("\"result\":\"rejected\"")
        .contains("\"status\":403");
  }

  private HttpResponse<String> preflight(String path, String origin) {
    return client.send(
        client
            .request(path)
            .header("Origin", origin)
            .header("Access-Control-Request-Method", "GET")
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody()));
  }

  /** Runs a request while stdout fails, as a broken log pipe does. */
  private static HttpResponse<String> withFailingStdout(Supplier<HttpResponse<String>> request) {
    PrintStream original = System.out;
    System.setOut(
        new PrintStream(
            new OutputStream() {
              @Override
              public void write(int b) throws IOException {
                throw new IOException("stdout closed");
              }
            },
            true));
    try {
      return request.get();
    } finally {
      System.setOut(original);
    }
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
