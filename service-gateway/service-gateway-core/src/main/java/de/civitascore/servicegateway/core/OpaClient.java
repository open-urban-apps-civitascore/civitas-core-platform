package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.DependencyCheck;
import de.civitascore.servicegateway.api.OpaListQuery;
import de.civitascore.servicegateway.api.OpaUnavailableException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpRequest;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Client for the OPA data API. The gateway asks OPA only for result lists (ADR proposal
 * civitas-connect/civitas-core/documentation#203); APISIX checks the call. No retry and no cache,
 * so a revoked Assignment takes effect at once. Every failure is an {@link
 * OpaUnavailableException}: the caller gets 503, never an unfiltered result.
 */
final class OpaClient implements OpaListQuery, DependencyCheck {

  /** Start of the message for an answer that is not 2xx. */
  static final String STATUS_MESSAGE = "OPA answered with HTTP ";

  private static final Pattern RULE = Pattern.compile("[a-z][a-z0-9_]*");

  private final RestClient restClient;

  OpaClient(URI baseUrl, Duration timeout) {
    if (baseUrl == null) {
      throw new GatewayStartException("gateway.opa.url is not set");
    }
    HttpClient httpClient =
        HttpClient.newBuilder()
            .connectTimeout(timeout)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
    factory.setReadTimeout(timeout);
    this.restClient =
        RestClient.builder().baseUrl(baseUrl.toString()).requestFactory(factory).build();
  }

  @Override
  public Object query(String rule) {
    if (rule == null || !RULE.matcher(rule).matches()) {
      throw new IllegalArgumentException("Rule name must be lower case with underscores: " + rule);
    }
    RequestState state = RequestState.current();
    if (state == null) {
      throw new IllegalStateException("A list query needs a request of a module route");
    }
    ResolvedRoute route = state.route();
    String method = currentMethod();
    Map<String, Object> input = input(state, method);

    // A package path segment of Rego cannot contain '-': module "metadata-csw" is
    // civitas/gateway/metadata_csw.
    String path = "/v1/data/civitas/gateway/" + route.module().replace('-', '_') + "/" + rule;
    // Record the rule before the call, so that the access log entry of a failed query names it.
    state.recordListQuery(rule, null);
    Map<?, ?> response;
    try {
      response =
          restClient
              .post()
              .uri(path)
              .contentType(MediaType.APPLICATION_JSON)
              .body(Map.of("input", input))
              .retrieve()
              .onStatus(status -> !status.is2xxSuccessful(), OpaClient::rejectStatus)
              .body(Map.class);
    } catch (RestClientException | IllegalStateException e) {
      throw new OpaUnavailableException("OPA list query " + path + " failed", e);
    }
    if (response == null || !response.containsKey("result")) {
      throw new OpaUnavailableException("OPA list query " + path + " has an undefined result");
    }
    Object result = response.get("result");
    state.recordListQuery(rule, result instanceof List<?> list ? list.size() : null);
    return result;
  }

  private static Map<String, Object> input(RequestState state, String method) {
    ResolvedRoute route = state.route();
    Map<String, Object> caller = new LinkedHashMap<>();
    caller.put("id", state.caller().id());
    caller.put("claims", state.caller().claims());
    Map<String, Object> input = new LinkedHashMap<>();
    input.put("caller", caller);
    input.put("module", route.module());
    input.put("route", route.pattern().getPatternString());
    input.put("operation", route.operation(method).name().toLowerCase(Locale.ROOT));
    input.put("method", method);
    input.put("pathParameters", pathParameters());
    input.put("correlationId", state.correlationId());

    return input;
  }

  @Override
  public String name() {
    return "opa";
  }

  @Override
  public boolean required() {
    return false;
  }

  @Override
  public boolean isUp() {
    try {
      restClient
          .get()
          .uri("/health")
          .retrieve()
          .onStatus(status -> !status.is2xxSuccessful(), OpaClient::rejectStatus)
          .toBodilessEntity();
      return true;
    } catch (RestClientException | IllegalStateException e) {
      return false;
    }
  }

  /**
   * Only a 2xx answer of OPA counts. {@code retrieve()} treats only 4xx and 5xx as errors, so a 3xx
   * answer with a body would otherwise count as a decision.
   */
  private static void rejectStatus(HttpRequest request, ClientHttpResponse response)
      throws IOException {
    throw new RestClientException(STATUS_MESSAGE + response.getStatusCode().value());
  }

  private static String currentMethod() {
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet) {
      return servlet.getRequest().getMethod();
    }
    return "GET";
  }

  private static Map<?, ?> pathParameters() {
    RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
    if (attributes != null
        && attributes.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST)
            instanceof Map<?, ?> variables) {
      return variables;
    }
    return Map.of();
  }
}
