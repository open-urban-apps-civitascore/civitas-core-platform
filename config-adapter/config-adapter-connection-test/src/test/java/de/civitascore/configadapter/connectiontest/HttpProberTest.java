/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.connectiontest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import de.civitascore.configadapter.model.connectiontest.ConnectionTestResult.Reason;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.http.HttpConnectTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The HTTP prober against an in-process server on the loopback interface. */
class HttpProberTest {

  private static HttpServer server;
  private static final List<HttpExchange> REQUESTS = new CopyOnWriteArrayList<>();

  /** Lets the {@code /slow} handler end with the test that started it. */
  private static volatile CountDownLatch slowRelease = new CountDownLatch(1);

  /** The Authorization header the echoing API received in this test. */
  private final AtomicReference<String> echoedAuthorization = new AtomicReference<>();

  /** Accepts every host: the server runs on the loopback interface the guard refuses. */
  private static final DestinationCheck ANY_HOST = host -> {};

  private final HttpProber prober = new HttpProber(ANY_HOST, Duration.ofSeconds(2));

  @BeforeAll
  static void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/stations", exchange -> respond(exchange, 200, "application/json", "[{\"id\":1}]"));
    server.createContext(
        "/echo-body",
        exchange ->
            respond(
                exchange,
                200,
                "application/json",
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
    server.createContext(
        "/secured", exchange -> respond(exchange, 401, "text/plain", "login first"));
    server.createContext(
        "/moved",
        exchange -> {
          exchange.getResponseHeaders().add("Location", "/stations");
          respond(exchange, 302, "text/plain", "");
        });
    server.createContext(
        "/large", exchange -> respond(exchange, 200, "text/plain", "ä".repeat(10_000)));
    server.createContext(
        "/archive",
        exchange -> {
          exchange.getResponseHeaders().add("Content-Type", "application/zip");
          byte[] bytes = new byte[] {0x50, 0x4b, 0x03, 0x04, 0, 0, 0};
          exchange.sendResponseHeaders(200, bytes.length);
          try (OutputStream body = exchange.getResponseBody()) {
            body.write(bytes);
          }
        });
    server.createContext(
        "/sheet",
        exchange -> {
          exchange
              .getResponseHeaders()
              .add(
                  "Content-Type",
                  "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
          byte[] bytes = new byte[] {0x50, 0x4b, 0x03, 0x04, 0x14, 0, 0, 0};
          exchange.sendResponseHeaders(200, bytes.length);
          try (OutputStream body = exchange.getResponseBody()) {
            body.write(bytes);
          }
        });
    server.createContext(
        "/not-gzip",
        exchange -> {
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.getResponseHeaders().add("Content-Encoding", "gzip");
          byte[] bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, bytes.length);
          try (OutputStream body = exchange.getResponseBody()) {
            body.write(bytes);
          }
        });
    server.createContext("/empty", exchange -> respond(exchange, 204, "", null));
    server.createContext(
        "/scalars", exchange -> respond(exchange, 200, "application/json", "[1, 2, 3]"));
    server.createContext(
        "/gzipped",
        exchange -> {
          ByteArrayOutputStream compressed = new ByteArrayOutputStream();
          try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
            gzip.write("{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
          }
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.getResponseHeaders().add("Content-Encoding", "gzip");
          exchange.sendResponseHeaders(200, compressed.size());
          try (OutputStream body = exchange.getResponseBody()) {
            body.write(compressed.toByteArray());
          }
        });
    server.createContext(
        "/deflated",
        exchange -> {
          ByteArrayOutputStream compressed = new ByteArrayOutputStream();
          try (DeflaterOutputStream deflate = new DeflaterOutputStream(compressed)) {
            deflate.write("{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
          }
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.getResponseHeaders().add("Content-Encoding", "deflate");
          exchange.sendResponseHeaders(200, compressed.size());
          try (OutputStream body = exchange.getResponseBody()) {
            body.write(compressed.toByteArray());
          }
        });
    server.createContext(
        "/untyped-binary",
        exchange -> {
          byte[] bytes = {0x50, 0x4b, 0x00, 0x01};
          exchange.sendResponseHeaders(200, bytes.length);
          try (OutputStream body = exchange.getResponseBody()) {
            body.write(bytes);
          }
        });
    server.createContext(
        "/brotli",
        exchange -> {
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.getResponseHeaders().add("Content-Encoding", "br");
          byte[] bytes = {0x1b, 0x0a, 0x00, 0x00};
          exchange.sendResponseHeaders(200, bytes.length);
          try (OutputStream body = exchange.getResponseBody()) {
            body.write(bytes);
          }
        });
    server.createContext(
        "/slow",
        exchange -> {
          // Records nothing: by the time it ends, another test may run.
          try {
            slowRelease.await(10, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          exchange.close();
        });
    server.createContext(
        "/latin1",
        exchange -> {
          exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=ISO-8859-1");
          byte[] bytes = "Grüße".getBytes(StandardCharsets.ISO_8859_1);
          exchange.sendResponseHeaders(200, bytes.length);
          try (OutputStream body = exchange.getResponseBody()) {
            body.write(bytes);
          }
        });
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.start();
  }

  @AfterAll
  static void stopServer() {
    server.stop(0);
  }

  @BeforeEach
  void clearRequests() {
    REQUESTS.clear();
  }

  @AfterEach
  void releaseSlowRequests() {
    slowRelease.countDown();
    slowRelease = new CountDownLatch(1);
  }

  @Test
  void returnsTheStatusAndBodyOfTheNamedApiCall() throws Exception {
    ProbeResult result = probe(call("stations", "/stations"), "stations");

    assertTrue(result.success());
    assertEquals(200, result.httpStatus());
    assertEquals("[{\"id\":1}]", result.preview());
    assertEquals("The API answered with HTTP 200.", result.message());
  }

  @Test
  void buildsTheRequestAsThePipelineDoes() throws Exception {
    Map<String, Object> call = call("stations", "/stations");
    call.put(
        "queryParameters",
        List.of(parameter("q", "a b&c=d+e/ä"), parameter("limit", "10"), parameter("empty", null)));
    call.put("headers", List.of(parameter("Accept", "application/json"), parameter("X-Key", "k")));
    Map<String, Object> connector = connector(call);
    connector.put("baseUrl", baseUrl() + "/");

    probe(connector, "stations");

    HttpExchange request = REQUESTS.get(0);
    assertEquals("GET", request.getRequestMethod());
    assertEquals(
        "/stations?q=a%20b%26c%3Dd%2Be%2F%C3%A4&limit=10&empty=",
        request.getRequestURI().getRawPath() + "?" + request.getRequestURI().getRawQuery());
    assertEquals("application/json", request.getRequestHeaders().getFirst("Accept"));
    assertEquals("k", request.getRequestHeaders().getFirst("X-Key"));
  }

  @Test
  void aStatusOutside2xxIsAFailureThatKeepsStatusAndBody() throws Exception {
    ProbeResult result = probe(call("secured", "/secured"), "secured");

    assertFalse(result.success());
    assertEquals(401, result.httpStatus());
    assertEquals("login first", result.preview());
  }

  @Test
  void doesNotFollowARedirect() throws Exception {
    ProbeResult result = probe(call("moved", "/moved"), "moved");

    assertFalse(result.success());
    assertEquals(302, result.httpStatus());
    assertTrue(result.message().contains("does not follow redirects"));
    assertEquals(1, REQUESTS.size(), "only the redirecting request was sent");
  }

  @Test
  void keepsTheStartOfALargeBodyAndSaysItIsTruncated() throws Exception {
    ProbeResult result = probe(call("large", "/large"), "large");

    assertTrue(result.truncated());
    // The preview and a 1 KB masking margin; the 8 KB cut is ResultText's.
    assertTrue(result.preview().getBytes(StandardCharsets.UTF_8).length <= 9216);
    assertTrue(result.preview().startsWith("ää"));
  }

  @Test
  void describesABinaryBodyInsteadOfShowingItAndFailsItAsThePipelineReadsJsonOnly()
      throws Exception {
    ProbeResult result = probe(call("archive", "/archive"), "archive");

    assertFalse(result.success());
    assertEquals(200, result.httpStatus());
    assertEquals(
        "The API answered with HTTP 200. The body is not JSON; the pipeline reads JSON only."
            + " It holds 7 bytes of application/zip, which the test does not show.",
        result.message());
    assertNull(result.preview());
  }

  @Test
  void describesAnOfficeDocumentInsteadOfShowingIt() throws Exception {
    ProbeResult result = probe(call("sheet", "/sheet"), "sheet");

    assertFalse(result.success());
    assertTrue(
        result
            .message()
            .endsWith(
                " It holds 8 bytes of"
                    + " application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,"
                    + " which the test does not show."),
        result.message());
    assertNull(result.preview());
  }

  @Test
  void keepsTheStatusOfABodyThatIsNotTheEncodingItNames() throws Exception {
    ProbeResult result = probe(call("not-gzip", "/not-gzip"), "not-gzip");

    assertFalse(result.success());
    assertEquals(200, result.httpStatus());
    assertEquals(
        "The API answered with HTTP 200. The body is compressed (gzip), which the pipeline does"
            + " not unpack. It is not valid gzip, so the test does not show it.",
        result.message());
    assertNull(result.preview());
  }

  @Test
  void jsonWithoutRecordsSucceedsAndSaysThePipelineReadsNothingFromIt() throws Exception {
    ProbeResult result = probe(call("scalars", "/scalars"), "scalars");

    assertTrue(result.success());
    assertTrue(result.message().contains("reads no record"), result.message());
  }

  @Test
  void anEmptyBodyHasNoPreview() throws Exception {
    ProbeResult result = probe(call("empty", "/empty"), "empty");

    assertTrue(result.success());
    assertEquals(204, result.httpStatus());
    assertNull(result.preview());
  }

  @Test
  void showsAGzipEncodedBodyButFailsItAsThePipelineDoesNotUnpackIt() throws Exception {
    ProbeResult result = probe(call("gzipped", "/gzipped"), "gzipped");

    assertEquals("{\"ok\":true}", result.preview());
    assertFalse(result.success());
    assertTrue(result.message().contains("compressed (gzip)"), result.message());
  }

  @Test
  void showsADeflateEncodedBodyButFailsItAsThePipelineDoesNotUnpackIt() throws Exception {
    ProbeResult result = probe(call("deflated", "/deflated"), "deflated");

    assertEquals("{\"ok\":true}", result.preview());
    assertFalse(result.success());
    assertTrue(result.message().contains("compressed (deflate)"), result.message());
  }

  @Test
  void describesABodyWithANulByteAndNoContentTypeInsteadOfShowingIt() throws Exception {
    ProbeResult result = probe(call("untyped-binary", "/untyped-binary"), "untyped-binary");

    assertFalse(result.success());
    assertTrue(
        result
            .message()
            .endsWith(" It holds 4 bytes of binary data, which the test does not show."),
        result.message());
    assertNull(result.preview());
  }

  @Test
  void describesABodyInAnEncodingItCannotDecode() throws Exception {
    ProbeResult result = probe(call("brotli", "/brotli"), "brotli");

    assertTrue(
        result.message().endsWith(" It holds 4 bytes encoded as br, which the test does not show."),
        result.message());
    assertNull(result.preview());
    assertFalse(result.success());
  }

  @Test
  void masksTheBasicCredentialAnEchoingApiReturns(@TempDir Path dir) throws Exception {
    ProbeResult result = probeEchoingApi(dir, "");

    assertTrue(result.success(), result.message());
    assertEquals("Basic dXNlcjpzM2NyZXQ=", echoedAuthorization.get());
    assertEquals("{\"pad\": \"\", \"Authorization\": \"Basic ********\"}", result.preview());
  }

  @Test
  void masksAnEchoedCredentialWithJsonEscapedSlashes(@TempDir Path dir) throws Exception {
    // PHP's json_encode writes "/" as "\/" by default; this credential is dXNlcjpzM2NyZXQ/.
    ProbeResult result = probeEchoingApi(dir, "", "s3cret?", true);

    assertTrue(result.success(), result.message());
    assertEquals("{\"pad\": \"\", \"Authorization\": \"Basic ********\"}", result.preview());
  }

  /**
   * The credential starts 10 bytes before the preview limit, so a cut there leaves "Basic dXNl".
   */
  @Test
  void masksAnEchoedCredentialThatCrossesThePreviewLimit(@TempDir Path dir) throws Exception {
    int before = "{\"pad\": \"".length() + "\", \"Authorization\": \"".length();
    String pad = "x".repeat(ResultText.MAX_PREVIEW_BYTES - 10 - before);

    ProbeResult result = probeEchoingApi(dir, pad);

    assertTrue(
        result.preview().contains("\"Authorization\": \"Basic ********\""), result.preview());
    assertFalse(result.preview().contains("dXNl"));
  }

  @Test
  void basicAuthenticationAcceptsAnUpperCaseHttpsScheme() throws IOException {
    int closedPort;
    try (ServerSocket socket = new ServerSocket(0)) {
      closedPort = socket.getLocalPort();
    }
    Map<String, Object> connector = connector(call("root", "/"));
    connector.put(
        "baseUrl",
        "HTTPS://" + InetAddress.getLoopbackAddress().getHostAddress() + ":" + closedPort);
    connector.put("authentication", Map.of("type", "BASIC", "username", "u", "password", "p"));

    ConnectionTestFailure failure =
        assertThrows(
            ConnectionTestFailure.class, () -> prober.probe(connector, "root", new Cancellation()));

    assertEquals(Reason.SOURCE_ERROR, failure.reason(), failure.getMessage());
  }

  /** Probes an HTTPS API that answers with the Authorization header it received. */
  private ProbeResult probeEchoingApi(Path dir, String pad) throws Exception {
    return probeEchoingApi(dir, pad, "s3cret", false);
  }

  /**
   * @param escapeSlashes whether the API writes each {@code /} of the header as {@code \/}
   */
  private ProbeResult probeEchoingApi(Path dir, String pad, String password, boolean escapeSlashes)
      throws Exception {
    SSLContext tls = selfSignedTls(dir);
    HttpsServer echo =
        HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    echo.setHttpsConfigurator(new HttpsConfigurator(tls));
    echo.createContext(
        "/headers",
        exchange -> {
          String authorization = exchange.getRequestHeaders().getFirst("Authorization");
          echoedAuthorization.set(authorization);
          respond(
              exchange,
              200,
              "application/json",
              "{\"pad\": \""
                  + pad
                  + "\", \"Authorization\": \""
                  + echoed(authorization, escapeSlashes)
                  + "\"}");
        });
    echo.start();
    Map<String, Object> connector = connector(call("headers", "/headers"));
    connector.put(
        "baseUrl",
        "https://"
            + InetAddress.getLoopbackAddress().getHostAddress()
            + ":"
            + echo.getAddress().getPort());
    connector.put(
        "authentication", Map.of("type", "BASIC", "username", "user", "password", password));
    SSLContext jvmDefault = SSLContext.getDefault();
    // The prober trusts the JVM's default context, so the test certificate must be in it.
    SSLContext.setDefault(tls);
    try {
      return prober.probe(connector, "headers", new Cancellation());
    } finally {
      SSLContext.setDefault(jvmDefault);
      echo.stop(0);
    }
  }

  private static String echoed(String header, boolean escapeSlashes) {
    return escapeSlashes ? header.replace("/", "\\/") : header;
  }

  @Test
  void decodesTheBodyInItsDeclaredCharset() throws Exception {
    ProbeResult result = probe(call("latin1", "/latin1"), "latin1");

    assertEquals("Grüße", result.preview());
    assertTrue(result.message().contains("not JSON"), result.message());
  }

  @Test
  void aSlowApiEndsAtTheClientTimeout() {
    long begin = System.nanoTime();

    ConnectionTestFailure failure =
        assertThrows(ConnectionTestFailure.class, () -> probe(call("slow", "/slow"), "slow"));

    // Either the outer deadline or the JDK request timeout can expire first.
    assertTrue(
        List.of(
                "The API did not answer in time.",
                "The API did not answer: The connection timed out.")
            .contains(failure.getMessage()),
        failure.getMessage());
    assertEquals(Reason.TIMEOUT, failure.reason());
    assertTrue(Duration.ofNanos(System.nanoTime() - begin).toSeconds() < 5);
  }

  @Test
  void sendsAPostWithItsBodyAsThePipelineDoes() throws Exception {
    Map<String, Object> call = call("search", "/echo-body");
    call.put("method", "POST");
    call.put("headers", List.of(parameter("Content-Type", "application/json")));
    call.put("body", "{\"city\":\"Münster\"}");

    ProbeResult result = probe(call, "search");

    HttpExchange request = REQUESTS.get(0);
    assertEquals("POST", request.getRequestMethod());
    assertEquals("application/json", request.getRequestHeaders().getFirst("Content-Type"));
    assertEquals("{\"city\":\"Münster\"}", result.preview());
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", " "})
  void sendsAGetWithoutAMethodAndABlankBodyWithoutABody(String method) throws Exception {
    Map<String, Object> call = call("search", "/echo-body");
    call.put("method", method);
    call.put("body", " ");

    ProbeResult result = probe(call, "search");

    assertEquals("GET", REQUESTS.get(0).getRequestMethod());
    assertEquals(200, result.httpStatus());
    assertTrue(result.preview() == null || result.preview().isEmpty(), result.preview());
  }

  @ParameterizedTest
  @ValueSource(strings = {"PUT", "PATCH"})
  void sendsAPutOrPatchWithItsBody(String method) throws Exception {
    Map<String, Object> call = call("update", "/echo-body");
    call.put("method", method);
    call.put("headers", List.of(parameter("Content-Type", "text/plain")));
    call.put("body", "status=active");

    ProbeResult result = probe(call, "update");

    assertEquals(method, REQUESTS.get(0).getRequestMethod());
    assertEquals("status=active", result.preview());
  }

  @Test
  void sendsADeleteWithoutABody() throws Exception {
    Map<String, Object> call = call("remove", "/echo-body");
    call.put("method", "DELETE");

    ProbeResult result = probe(call, "remove");

    assertEquals("DELETE", REQUESTS.get(0).getRequestMethod());
    assertEquals(200, result.httpStatus());
    assertTrue(result.preview() == null || result.preview().isEmpty(), result.preview());
  }

  @ParameterizedTest
  @CsvSource({
    "HEAD, Method 'HEAD' cannot be tested.",
    "GET, 'The API call has a body, which GET never sends.'",
    "DELETE, 'The API call has a body, which DELETE never sends.'"
  })
  void refusesAnUnknownMethodAndABodyWithGetOrDelete(String method, String message) {
    Map<String, Object> call = call("stations", "/stations");
    call.put("method", method);
    call.put("body", "x");

    ConnectionTestFailure failure =
        assertThrows(ConnectionTestFailure.class, () -> probe(call, "stations"));

    assertEquals(message, failure.getMessage());
    assertEquals(Reason.INVALID_CONNECTOR, failure.reason());
    assertTrue(REQUESTS.isEmpty());
  }

  @Test
  void refusesAuthenticationOverHttp() {
    Map<String, Object> connector = connector(call("stations", "/stations"));
    connector.put("authentication", Map.of("type", "BASIC", "username", "u", "password", "secret"));

    ConnectionTestFailure failure =
        assertThrows(ConnectionTestFailure.class, () -> probe(connector, "stations"));

    assertEquals("Authentication needs an https base URL.", failure.getMessage());
    assertEquals(Reason.INVALID_CONNECTOR, failure.reason());
    assertTrue(REQUESTS.isEmpty());
  }

  @Test
  void refusesAHeaderTheClientCannotSendWithoutQuotingIt() {
    Map<String, Object> call = call("stations", "/stations");
    call.put("headers", List.of(parameter("Bad Header", "secret-value")));

    ConnectionTestFailure failure =
        assertThrows(ConnectionTestFailure.class, () -> probe(connector(call), "stations"));

    assertEquals("The API call has a header that cannot be sent.", failure.getMessage());
  }

  @Test
  void refusesAnUnknownOrMissingApiCall() {
    ConnectionTestFailure unknown =
        assertThrows(
            ConnectionTestFailure.class, () -> probe(call("stations", "/stations"), "other"));
    ConnectionTestFailure missing =
        assertThrows(ConnectionTestFailure.class, () -> probe(call("stations", "/stations"), null));

    assertEquals("The connector has no API call named 'other'.", unknown.getMessage());
    assertEquals("The test names no API call.", missing.getMessage());
  }

  @Test
  void refusesABaseUrlThatIsNotHttp() {
    Map<String, Object> connector = connector(call("stations", "/stations"));
    connector.put("baseUrl", "ftp://example.org");

    ConnectionTestFailure failure =
        assertThrows(ConnectionTestFailure.class, () -> probe(connector, "stations"));

    assertEquals("The base URL must be an http or https URL with a host.", failure.getMessage());
  }

  @Test
  void asksTheDestinationCheckBeforeConnecting() {
    HttpProber guarded =
        new HttpProber(
            host -> {
              throw new ConnectionTestFailure("refused " + host);
            },
            Duration.ofSeconds(2));

    ConnectionTestFailure failure =
        assertThrows(
            ConnectionTestFailure.class,
            () ->
                guarded.probe(
                    connector(call("stations", "/stations")), "stations", new Cancellation()));

    assertEquals(
        "refused " + InetAddress.getLoopbackAddress().getHostAddress(), failure.getMessage());
    assertTrue(REQUESTS.isEmpty());
  }

  @Test
  void namesARefusedConnectionWithoutTheClientText() throws IOException {
    int closedPort;
    try (ServerSocket socket = new ServerSocket(0)) {
      closedPort = socket.getLocalPort();
    }
    Map<String, Object> connector = connector(call("root", "/"));
    connector.put(
        "baseUrl",
        "http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":" + closedPort);

    ConnectionTestFailure failure =
        assertThrows(ConnectionTestFailure.class, () -> probe(connector, "root"));

    assertEquals("The API did not answer: The connection was refused.", failure.getMessage());
  }

  /** The chain the JDK's HTTP client builds for a connect timeout. */
  @Test
  void aConnectTimeoutOfTheClientIsATimeout() {
    HttpConnectTimeoutException timeout = new HttpConnectTimeoutException("HTTP connect timed out");
    timeout.initCause(new ConnectException("HTTP connect timed out"));

    ConnectionTestFailure failure = HttpProber.failure("The API", new ExecutionException(timeout));

    assertEquals(Reason.TIMEOUT, failure.reason());
    assertEquals("The API did not answer: The connection timed out.", failure.getMessage());
  }

  @Test
  void namesAnUntrustedCertificateWithoutTheClientText(@TempDir Path dir) throws Exception {
    HttpsServer untrusted =
        HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    untrusted.setHttpsConfigurator(new HttpsConfigurator(selfSignedTls(dir)));
    untrusted.start();
    try {
      Map<String, Object> connector = connector(call("root", "/"));
      connector.put(
          "baseUrl",
          "https://"
              + InetAddress.getLoopbackAddress().getHostAddress()
              + ":"
              + untrusted.getAddress().getPort());

      ConnectionTestFailure failure =
          assertThrows(ConnectionTestFailure.class, () -> probe(connector, "root"));

      assertEquals(
          "The API did not answer: The server's certificate is not issued by a trusted"
              + " certificate authority.",
          failure.getMessage());
    } finally {
      untrusted.stop(0);
    }
  }

  private ProbeResult probe(Map<String, Object> callOrConnector, String apiCall)
      throws ConnectionTestFailure {
    Map<String, Object> connector =
        callOrConnector.containsKey("apiCalls") ? callOrConnector : connector(callOrConnector);
    return prober.probe(connector, apiCall, new Cancellation());
  }

  private static Map<String, Object> connector(Map<String, Object> call) {
    Map<String, Object> connector = new HashMap<>();
    connector.put("connectionType", "http");
    connector.put("baseUrl", baseUrl());
    connector.put("authentication", Map.of("type", "NONE"));
    connector.put("apiCalls", new ArrayList<>(List.of(call)));
    return connector;
  }

  private static Map<String, Object> call(String name, String path) {
    Map<String, Object> call = new HashMap<>();
    call.put("name", name);
    call.put("method", "GET");
    call.put("path", path);
    return call;
  }

  private static Map<String, Object> parameter(String name, String value) {
    Map<String, Object> parameter = new HashMap<>();
    parameter.put("name", name);
    parameter.put("value", value);
    return parameter;
  }

  /** A context that serves and trusts one self-signed certificate for the loopback address. */
  private static SSLContext selfSignedTls(Path dir) throws Exception {
    Path keystore = dir.resolve("echo.p12");
    char[] password = "changeit".toCharArray();
    Process keytool =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair",
                "-alias",
                "echo",
                "-keyalg",
                "EC",
                "-dname",
                "CN=localhost",
                "-ext",
                "SAN=ip:127.0.0.1,ip:::1",
                "-validity",
                "1",
                "-storetype",
                "PKCS12",
                "-keystore",
                keystore.toString(),
                "-storepass",
                new String(password))
            .redirectErrorStream(true)
            .start();
    String output = new String(keytool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertEquals(0, keytool.waitFor(), output);
    KeyStore store = KeyStore.getInstance("PKCS12");
    try (InputStream in = Files.newInputStream(keystore)) {
      store.load(in, password);
    }
    KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    keys.init(store, password);
    TrustManagerFactory trust =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    trust.init(store);
    SSLContext tls = SSLContext.getInstance("TLS");
    tls.init(keys.getKeyManagers(), trust.getTrustManagers(), null);
    return tls;
  }

  private static String baseUrl() {
    return "http://"
        + InetAddress.getLoopbackAddress().getHostAddress()
        + ":"
        + server.getAddress().getPort();
  }

  private static void respond(HttpExchange exchange, int status, String type, String body)
      throws IOException {
    REQUESTS.add(exchange);
    if (!type.isEmpty()) {
      exchange.getResponseHeaders().add("Content-Type", type);
    }
    byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }
}
