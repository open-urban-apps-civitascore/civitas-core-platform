package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.Caller;
import de.civitascore.servicegateway.api.ErrorRenderer;
import de.civitascore.servicegateway.api.Operation;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Enforces the route table before the module code runs (spec 2649, section 11). In this order:
 * correlation id, token in the URL (401), unknown or disabled route (404), CORS preflight, method
 * (405), CORS origin, caller (401), body budget (503), body size (413), form (400), write audit
 * (503). After the module code, it logs authenticated requests, optional requests with a caller,
 * and every write.
 */
final class GatewayFilter extends OncePerRequestFilter {

  /** Header of the correlation id, set by the APISIX plugin {@code request-id}. */
  static final String REQUEST_ID = "X-Request-Id";

  /** Request attribute with the {@link ResolvedRoute}, for the error answers. */
  static final String ROUTE_ATTRIBUTE = GatewayFilter.class.getName() + ".route";

  /** MDC key of the correlation id. */
  static final String MDC_CORRELATION_ID = "correlationId";

  private static final Pattern UUID_PATTERN =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
  private static final String TOKEN_PARAMETER = "access_token";

  private final Supplier<RouteTable> routes;
  private final CallerResolver callers;
  private final AccessLog accessLog;
  private final BodyBudget bodyBudget;
  private final JsonMapper jsonMapper;
  private final DefaultCorsProcessor corsProcessor = new SilentCorsProcessor();

  GatewayFilter(
      Supplier<RouteTable> routes,
      CallerParser callerParser,
      AccessLog accessLog,
      BodyBudget bodyBudget,
      JsonMapper json) {
    this.routes = routes;
    this.callers = new CallerResolver(callerParser);
    this.accessLog = accessLog;
    this.bodyBudget = bodyBudget;
    this.jsonMapper = json;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    long start = System.nanoTime();
    String correlationId = correlationId(request.getHeader(REQUEST_ID));
    MDC.put(MDC_CORRELATION_ID, correlationId);
    response.setHeader(REQUEST_ID, correlationId);
    try {
      handle(request, response, chain, correlationId, start);
    } finally {
      MDC.remove(MDC_CORRELATION_ID);
    }
  }

  private void handle(
      HttpServletRequest request,
      HttpServletResponse response,
      FilterChain chain,
      String correlationId,
      long start)
      throws ServletException, IOException {
    // HTTP methods are case-sensitive (RFC 9110): "get" is not GET and gets 405.
    String method = request.getMethod();
    ResolvedRoute route = routes.get().match(request.getRequestURI());
    if (route != null && !route.disabled()) {
      // The error answers of the core, of Spring and of Tomcat use the renderer of the route.
      request.setAttribute(ROUTE_ATTRIBUTE, route);
    }

    if (hasTokenInUrl(request.getQueryString())) {
      if (route != null
          && !route.disabled()
          && AccessLog.required(route, method, callers.forLog(request))) {
        log(
            route,
            method,
            Caller.anonymous(),
            correlationId,
            null,
            AccessLog.Result.UNAUTHENTICATED,
            401,
            start);
      }
      problem(
          request,
          response,
          HttpStatus.UNAUTHORIZED,
          "token-in-url",
          "A token in the URL is not accepted.",
          correlationId);
      return;
    }
    if (route == null || route.disabled()) {
      problem(
          request,
          response,
          HttpStatus.NOT_FOUND,
          "not-found",
          "No resource at this path.",
          correlationId);
      return;
    }
    if (CorsUtils.isPreFlightRequest(request)) {
      boolean allowed = preflight(request, response, route, correlationId);
      logRejected(request, route, method, correlationId, allowed ? 200 : 403, start);
      return;
    }
    if (!route.allows(method)) {
      response.setHeader(HttpHeaders.ALLOW, allowHeader(route));
      problem(
          request,
          response,
          HttpStatus.METHOD_NOT_ALLOWED,
          "method-not-allowed",
          "The method is not allowed on this path.",
          correlationId);
      logRejected(request, route, method, correlationId, 405, start);
      return;
    }
    if (CorsUtils.isCorsRequest(request) && route.cors() != null) {
      if (!corsProcessor.processRequest(route.cors(), request, response)) {
        corsRejected(request, response, correlationId);
        logRejected(request, route, method, correlationId, 403, start);
        return;
      }
    }

    Caller caller = callers.resolve(request, route.accessMode());
    if (caller == null) {
      log(
          route,
          method,
          Caller.anonymous(),
          correlationId,
          null,
          AccessLog.Result.UNAUTHENTICATED,
          401,
          start);
      problem(
          request,
          response,
          HttpStatus.UNAUTHORIZED,
          "unauthenticated",
          "The request has no valid caller.",
          correlationId);
      return;
    }

    // A GET or HEAD can also carry a body; the limit applies to every request with a body.
    // Only a request that has a body takes memory; a DELETE without a body takes nothing.
    boolean withBody = hasBody(request);
    long reserved = withBody ? reservation(request, route.bodyLimitBytes()) : 0;
    if (!bodyBudget.reserve(reserved)) {
      if (AccessLog.required(route, method, caller)) {
        log(route, method, caller, correlationId, null, AccessLog.Result.ERROR, 503, start);
      }
      problem(
          request,
          response,
          HttpStatus.SERVICE_UNAVAILABLE,
          "busy",
          "The gateway is busy. Try again later.",
          correlationId);
      return;
    }
    try {
      handleBody(request, response, chain, route, method, caller, correlationId, start, withBody);
    } finally {
      bodyBudget.release(reserved);
    }
  }

  /** The part of a request after the caller check: body, audit, module code. */
  private void handleBody(
      HttpServletRequest request,
      HttpServletResponse response,
      FilterChain chain,
      ResolvedRoute route,
      String method,
      Caller caller,
      String correlationId,
      long start,
      boolean withBody)
      throws ServletException, IOException {
    HttpServletRequest forwarded = request;
    if (withBody) {
      forwarded = BufferedBodyRequest.read(request, route.bodyLimitBytes());
      if (forwarded == null) {
        if (AccessLog.required(route, method, caller)) {
          log(route, method, caller, correlationId, null, AccessLog.Result.ERROR, 413, start);
        }
        problem(
            request,
            response,
            HttpStatus.CONTENT_TOO_LARGE,
            "content-too-large",
            "The request body is larger than the limit of this path.",
            correlationId);
        return;
      }
      if (forwarded instanceof BufferedBodyRequest buffered && !buffered.formValid()) {
        if (AccessLog.required(route, method, caller)) {
          log(route, method, caller, correlationId, null, AccessLog.Result.ERROR, 400, start);
        }
        problem(
            request,
            response,
            HttpStatus.BAD_REQUEST,
            "invalid-form",
            "The form data of the request is not valid.",
            correlationId);
        return;
      }
    }

    // Every write is audited, also an anonymous one on a route with anonymous access.
    if (route.operation(method) == Operation.WRITE
        && !accessLog.writeStarted(
            AccessLog.entry(
                route, method, caller, correlationId, null, AccessLog.Result.STARTED, 0, start))) {
      problem(
          request,
          response,
          HttpStatus.SERVICE_UNAVAILABLE,
          "audit-unavailable",
          "The request cannot be recorded now.",
          correlationId);
      return;
    }

    // The module code answers synchronously; async processing is not possible (contract 1).
    forwarded = new SynchronousRequest(forwarded);
    RequestState state = new RequestState(route, caller, correlationId);
    state.attach(forwarded);
    boolean failed = true;
    try {
      chain.doFilter(forwarded, response);
      failed = false;
    } finally {
      // Also an anonymous request gets an entry when its module read the scopes (L-2).
      if (AccessLog.required(route, method, caller) || state.scopesUsed()) {
        // An error that escapes the module code becomes 500 later; the entry must say so.
        int status = failed ? 500 : response.getStatus();
        AccessLog.Result result;
        if (status >= 500) {
          result = AccessLog.Result.ERROR;
        } else if (state.scopesRejected()) {
          result = AccessLog.Result.REJECTED;
        } else {
          result = AccessLog.Result.OK;
        }
        log(route, method, caller, correlationId, state, result, status, start);
      }
    }
  }

  /**
   * Answers a CORS preflight request.
   *
   * @return true when the origin and the method are allowed
   */
  private boolean preflight(
      HttpServletRequest request,
      HttpServletResponse response,
      ResolvedRoute route,
      String correlationId)
      throws IOException {
    if (route.cors() == null || !corsProcessor.processRequest(route.cors(), request, response)) {
      corsRejected(request, response, correlationId);
      return false;
    }
    response.setStatus(HttpStatus.OK.value());
    return true;
  }

  private void corsRejected(
      HttpServletRequest request, HttpServletResponse response, String correlationId)
      throws IOException {
    problem(
        request,
        response,
        HttpStatus.FORBIDDEN,
        "cors-not-allowed",
        "Cross-origin requests are not allowed from this origin on this path.",
        correlationId);
  }

  /**
   * Logs a request that the core answered without the module code (preflight, method, origin), on a
   * route that requires an access log entry. A valid caller is included; otherwise it is anonymous.
   */
  private void logRejected(
      HttpServletRequest request,
      ResolvedRoute route,
      String method,
      String correlationId,
      int status,
      long start) {
    Caller caller = callers.forLog(request);
    if (!AccessLog.required(route, method, caller)) {
      return;
    }
    log(
        route,
        method,
        caller,
        correlationId,
        null,
        status < 400 ? AccessLog.Result.OK : AccessLog.Result.REJECTED,
        status,
        start);
  }

  private void log(
      ResolvedRoute route,
      String method,
      Caller caller,
      String correlationId,
      RequestState state,
      AccessLog.Result result,
      int status,
      long start) {
    accessLog.write(
        AccessLog.entry(route, method, caller, correlationId, state, result, status, start));
  }

  private void problem(
      HttpServletRequest request,
      HttpServletResponse response,
      HttpStatus status,
      String code,
      String detail,
      String correlationId)
      throws IOException {
    ErrorRenderer renderer =
        request.getAttribute(ROUTE_ATTRIBUTE) instanceof ResolvedRoute route
            ? route.errorRenderer()
            : null;
    Problems.write(
        response, Problems.of(status, code, detail, correlationId), jsonMapper, renderer);
  }

  private static String correlationId(String header) {
    if (header != null && UUID_PATTERN.matcher(header).matches()) {
      return header.toLowerCase(Locale.ROOT);
    }
    return UUID.randomUUID().toString();
  }

  /**
   * Tells if the query has a parameter {@code access_token}. The names are decoded as the servlet
   * container decodes them, so {@code access%5Ftoken} also counts. The check reads the raw query
   * string and not {@code getParameterNames()}, because that would read a form body before its size
   * limit.
   */
  static boolean hasTokenInUrl(String query) {
    if (query == null) {
      return false;
    }
    for (String pair : query.split("&")) {
      int equals = pair.indexOf('=');
      String name = equals < 0 ? pair : pair.substring(0, equals);
      if (TOKEN_PARAMETER.equalsIgnoreCase(name)
          || TOKEN_PARAMETER.equalsIgnoreCase(decode(name))) {
        return true;
      }
    }
    return false;
  }

  private static String decode(String value) {
    try {
      return URLDecoder.decode(value, StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      return value;
    }
  }

  /**
   * The bytes that a body can take in memory: the declared length, or the limit of the route when
   * the length is not known (chunked).
   */
  private static long reservation(HttpServletRequest request, long limit) {
    long declared = request.getContentLengthLong();
    return declared >= 0 ? Math.min(declared, limit) : limit;
  }

  private static boolean hasBody(HttpServletRequest request) {
    return request.getContentLengthLong() > 0
        || request.getHeader(HttpHeaders.TRANSFER_ENCODING) != null;
  }

  private static String allowHeader(ResolvedRoute route) {
    Set<String> allowed = new TreeSet<>(route.methods());
    if (allowed.contains(HttpMethod.GET.name())) {
      allowed.add(HttpMethod.HEAD.name());
    }
    return String.join(", ", allowed);
  }

  /** Leaves the answer of a rejected CORS request to the core, which writes it as a problem. */
  private static final class SilentCorsProcessor extends DefaultCorsProcessor {
    @Override
    protected void rejectRequest(ServerHttpResponse response) {
      // No text body: the filter writes an RFC 9457 problem.
    }
  }
}
