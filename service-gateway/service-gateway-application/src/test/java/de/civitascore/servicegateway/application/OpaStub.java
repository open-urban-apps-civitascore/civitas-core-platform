package de.civitascore.servicegateway.application;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stand-in for the OPA data API, for tests that need a slow, failing or undefined answer. The list
 * rule {@code readable_items} of the module {@code test} gives the list that the test sets for the
 * caller id; an unknown caller gets an undefined result.
 */
final class OpaStub implements AutoCloseable {

  private static final Pattern CALLER_ID = Pattern.compile("\"caller\":\\{\"id\":\"([^\"]+)\"");

  private final HttpServer server;
  private final Map<String, List<String>> lists = new ConcurrentHashMap<>();
  private volatile boolean healthy = true;
  private volatile Duration delay = Duration.ZERO;
  private volatile int status = 200;
  private volatile String lastInput = "";

  private OpaStub(HttpServer server) {
    this.server = server;
  }

  static OpaStub start() {
    try {
      HttpServer server =
          HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      OpaStub stub = new OpaStub(server);
      server.createContext("/health", stub::health);
      server.createContext("/v1/data/civitas/gateway/test/readable_items", stub::readableItems);
      server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
      server.start();
      return stub;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  String url() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  void reset() {
    healthy = true;
    delay = Duration.ZERO;
    status = 200;
    lists.clear();
    lastInput = "";
  }

  void healthy(boolean value) {
    healthy = value;
  }

  /** HTTP status of every answer, for example 302 with the body of a valid answer. */
  void status(int value) {
    status = value;
  }

  void delay(Duration value) {
    delay = value;
  }

  void list(String callerId, List<String> items) {
    lists.put(callerId, items);
  }

  String lastInput() {
    return lastInput;
  }

  private void health(HttpExchange exchange) throws IOException {
    respond(exchange, healthy ? status : 500, "{}");
  }

  private void readableItems(HttpExchange exchange) throws IOException {
    String input = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    lastInput = input;
    try {
      Thread.sleep(delay);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    Matcher matcher = CALLER_ID.matcher(input);
    List<String> items = matcher.find() ? lists.get(matcher.group(1)) : null;
    if (items == null) {
      respond(exchange, 200, "{}");
      return;
    }
    String json =
        items.stream()
            .map(item -> "\"" + item + "\"")
            .reduce((a, b) -> a + "," + b)
            .map(joined -> "{\"result\":[" + joined + "]}")
            .orElse("{\"result\":[]}");
    respond(exchange, status, json);
  }

  private static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    try {
      exchange.sendResponseHeaders(status, bytes.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(bytes);
      }
    } catch (IOException clientGone) {
      // The gateway gave up after its timeout.
    } finally {
      exchange.close();
    }
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
