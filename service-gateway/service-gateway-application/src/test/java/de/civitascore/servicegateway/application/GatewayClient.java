package de.civitascore.servicegateway.application;

import de.civitascore.servicegateway.api.AllowedScopes;
import de.civitascore.servicegateway.module.test.TestItem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Small HTTP client for the tests. Talks to the gateway as APISIX would. */
final class GatewayClient {

  private final HttpClient client = HttpClient.newHttpClient();
  private final String base;
  private final Map<String, String> scopes = new HashMap<>();

  GatewayClient(int port) {
    this.base = "http://127.0.0.1:" + port;
  }

  static String userinfo(String sub) {
    String json = "{\"sub\":\"" + sub + "\",\"preferred_username\":\"" + sub + "\"}";
    return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Sets the scope header that APISIX would give the caller, as OPA sets it.
   *
   * @param sub the caller, or {@code anonymous}
   * @param value the value of {@code X-Allowed-Scope-Ids}, or {@code null} for no header
   */
  void scopes(String sub, String value) {
    if (value == null) {
      scopes.remove(sub);
    } else {
      scopes.put(sub, value);
    }
  }

  /**
   * Sets the scopes of the entries of the test module that the caller may see.
   *
   * @param sub the caller, or {@code anonymous}
   * @param items names of the entries, "A", "B" or "C"
   */
  void scopesOf(String sub, String... items) {
    scopes(
        sub,
        Stream.of(items)
            .map(
                item ->
                    switch (item) {
                      case "A" -> TestItem.SCOPE_A;
                      case "B" -> TestItem.SCOPE_B;
                      case "C" -> TestItem.SCOPE_C;
                      default -> throw new IllegalArgumentException(item);
                    })
            .map(UUID::toString)
            .collect(Collectors.joining(",")));
  }

  /** A request without a caller; with the scopes of {@code anonymous} when they are set. */
  HttpRequest.Builder request(String path) {
    return withScopes(HttpRequest.newBuilder(URI.create(base + path)), "anonymous");
  }

  HttpRequest.Builder requestAs(String sub, String path) {
    return withScopes(HttpRequest.newBuilder(URI.create(base + path)), sub)
        .header("X-Userinfo", userinfo(sub));
  }

  private HttpRequest.Builder withScopes(HttpRequest.Builder builder, String sub) {
    String value = scopes.get(sub);
    return value == null ? builder : builder.header(AllowedScopes.SCOPE_HEADER, value);
  }

  HttpRequest.Builder requestAs(String sub, String path, String correlationId) {
    return requestAs(sub, path).header("X-Request-Id", correlationId);
  }

  HttpResponse<String> send(HttpRequest.Builder request) {
    try {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      throw new IllegalStateException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  HttpResponse<String> get(String path) {
    return send(request(path).GET());
  }

  HttpResponse<String> getAs(String sub, String path) {
    return send(requestAs(sub, path).GET());
  }

  HttpResponse<String> postAs(String sub, String path, byte[] body) {
    return send(requestAs(sub, path).POST(HttpRequest.BodyPublishers.ofByteArray(body)));
  }

  /** POST without Content-Length (chunked). */
  HttpResponse<String> postChunkedAs(String sub, String path, byte[] body) {
    return send(
        requestAs(sub, path)
            .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body))));
  }
}
