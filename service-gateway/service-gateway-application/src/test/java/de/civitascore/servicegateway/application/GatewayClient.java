package de.civitascore.servicegateway.application;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Small HTTP client for the tests. Talks to the gateway as APISIX would. */
final class GatewayClient {

  private final HttpClient client = HttpClient.newHttpClient();
  private final String base;

  GatewayClient(int port) {
    this.base = "http://127.0.0.1:" + port;
  }

  static String userinfo(String sub) {
    String json = "{\"sub\":\"" + sub + "\",\"preferred_username\":\"" + sub + "\"}";
    return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
  }

  HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create(base + path));
  }

  HttpRequest.Builder requestAs(String sub, String path) {
    return request(path).header("X-Userinfo", userinfo(sub));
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
