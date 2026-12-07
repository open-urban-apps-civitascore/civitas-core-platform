package de.civitascore.portal.config;

import de.civitascore.portal.security.RequestFactPointers;
import de.civitascore.portal.security.RequestFactsVerifier;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.resttestclient.autoconfigure.RestTestClientBuilderCustomizer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.MissingNode;

/**
 * Sets the request facts header on test requests as the gateway plugin civitas-request-facts does,
 * so integration tests reach the backend in the shape it has behind APISIX. A test that sets the
 * header itself keeps its own value; {@link #OMIT} sends the request without the header.
 */
@TestConfiguration
public class GatewayRequestFactsConfiguration {

  /** Header value that makes the interceptor drop the header instead of computing it. */
  public static final String OMIT = "omit";

  private static final Set<HttpMethod> WRITE_METHODS =
      Set.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH);
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Bean
  RestTestClientBuilderCustomizer gatewayRequestFacts() {
    ClientHttpRequestInterceptor interceptor =
        (request, body, execution) -> {
          String own = request.getHeaders().getFirst(RequestFactsVerifier.HEADER_NAME);
          if (OMIT.equals(own)) {
            request.getHeaders().remove(RequestFactsVerifier.HEADER_NAME);
          } else if (own == null) {
            request
                .getHeaders()
                .set(
                    RequestFactsVerifier.HEADER_NAME,
                    encode(request.getMethod(), request.getHeaders().getContentType(), body));
          }
          return execution.execute(request, body);
        };
    return builder -> builder.requestInterceptor(interceptor);
  }

  /** Encodes facts like the plugin: status ok with the allow-listed fields, or the failure. */
  private static String encode(HttpMethod method, MediaType contentType, byte[] body) {
    if (!WRITE_METHODS.contains(method) || body == null || body.length == 0) {
      return document("no_body", Map.of());
    }
    if (contentType == null || !contentType.getSubtype().endsWith("json")) {
      return document("unsupported_type", Map.of());
    }
    JsonNode root;
    try {
      root = MAPPER.readTree(new String(body, StandardCharsets.UTF_8));
    } catch (JacksonException e) {
      return document("not_json", Map.of());
    }
    if (root == null || !root.isObject()) {
      return document("not_object", Map.of());
    }
    Map<String, JsonNode> facts = new LinkedHashMap<>();
    for (String pointer : RequestFactPointers.ALL) {
      JsonNode value = at(root, pointer);
      if (value.isMissingNode()) {
        continue;
      }
      if (!isIdentifier(value)) {
        return document("invalid_value", Map.of());
      }
      facts.put(pointer, value);
    }
    return document("ok", facts);
  }

  /** As {@link JsonNode#at}, with "*" collecting the rest over a list into its non-null values. */
  private static JsonNode at(JsonNode node, String pointer) {
    int star = pointer.indexOf("/*/");
    if (star < 0) {
      return node.at(pointer);
    }
    JsonNode list = node.at(pointer.substring(0, star));
    if (!list.isArray()) {
      return MissingNode.getInstance();
    }
    ArrayNode values = MAPPER.createArrayNode();
    for (JsonNode item : list) {
      JsonNode value = at(item, pointer.substring(star + 2));
      if (!value.isMissingNode() && !value.isNull()) {
        values.add(value);
      }
    }
    return values;
  }

  private static boolean isIdentifier(JsonNode value) {
    if (value.isNull() || value.isString()) {
      return true;
    }
    if (!value.isArray()) {
      return false;
    }
    for (JsonNode item : value) {
      if (!item.isString()) {
        return false;
      }
    }
    return true;
  }

  /** Encodes an explicit facts document, for tests that forge or tamper with the header. */
  public static String document(String status, Map<String, ?> facts) {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("v", 1);
    document.put("status", status);
    document.put("facts", facts);
    byte[] json = MAPPER.writeValueAsString(document).getBytes(StandardCharsets.UTF_8);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
  }
}
