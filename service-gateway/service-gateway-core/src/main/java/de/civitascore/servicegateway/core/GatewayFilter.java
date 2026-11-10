package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.AccessMode;
import de.civitascore.servicegateway.api.Caller;
import de.civitascore.servicegateway.api.Operation;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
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
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Enforces the route table before the module code runs (spec 2649, section 11). In this order:
 * correlation id, token in the URL (401), unknown path or switched-off module (404), CORS, method
 * (405), caller (401), body size (413), access log for a write (503). After the module code, it
 * writes the access log entry of a route with a caller.
 */
final class GatewayFilter extends OncePerRequestFilter {

  /** Header of the correlation id, set by the APISIX plugin {@code request-id}. */
  static final String REQUEST_ID = "X-Request-Id";

  /** MDC key of the correlation id. */
  static final String MDC_CORRELATION_ID = "correlationId";

  private static final Pattern UUID_PATTERN =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
  private static final Pattern TOKEN_PARAMETER =
      Pattern.compile("(^|&)access_token(=|&|$)", Pattern.CASE_INSENSITIVE);
  private static final Set<String> METHODS_WITH_BODY = Set.of("POST", "PUT", "PATCH", "DELETE");

  private final Supplier<RouteTable> routes;
  private final CallerParser callerParser;
  private final AccessLog accessLog;
  private final JsonMapper jsonMapper;
  private final DefaultCorsProcessor corsProcessor = new DefaultCorsProcessor();

  GatewayFilter(
      Supplier<RouteTable> routes,
      CallerParser callerParser,
      AccessLog accessLog,
      JsonMapper json) {
    this.routes = routes;
    this.callerParser = callerParser;
    this.accessLog = accessLog;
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
    String method = request.getMethod().toUpperCase(Locale.ROOT);
    ResolvedRoute route = routes.get().match(request.getRequestURI());

    if (hasTokenInUrl(request.getQueryString())) {
      if (route != null && route.accessMode() == AccessMode.AUTHENTICATED && !route.disabled()) {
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
          response,
          HttpStatus.UNAUTHORIZED,
          "token-in-url",
          "A token in the URL is not accepted.",
          correlationId);
      return;
    }
    if (route == null || route.disabled()) {
      problem(
          response, HttpStatus.NOT_FOUND, "not-found", "No resource at this path.", correlationId);
      return;
    }
    if (CorsUtils.isPreFlightRequest(request)) {
      preflight(request, response, route, correlationId);
      return;
    }
    if (!route.allows(method)) {
      response.setHeader(HttpHeaders.ALLOW, allowHeader(route));
      problem(
          response,
          HttpStatus.METHOD_NOT_ALLOWED,
          "method-not-allowed",
          "The method is not allowed on this path.",
          correlationId);
      return;
    }
    if (CorsUtils.isCorsRequest(request) && route.cors() != null) {
      if (!corsProcessor.processRequest(route.cors(), request, response)) {
        return;
      }
    }

    Caller caller = Caller.anonymous();
    if (route.accessMode() == AccessMode.AUTHENTICATED) {
      caller = callerParser.parse(request.getHeader(CallerParser.HEADER));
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
            response,
            HttpStatus.UNAUTHORIZED,
            "unauthenticated",
            "The request has no valid caller.",
            correlationId);
        return;
      }
    }

    HttpServletRequest forwarded = request;
    if (METHODS_WITH_BODY.contains(method)) {
      forwarded = limitBody(request, route.bodyLimitBytes());
      if (forwarded == null) {
        if (route.accessMode() == AccessMode.AUTHENTICATED) {
          log(route, method, caller, correlationId, null, AccessLog.Result.ERROR, 413, start);
        }
        problem(
            response,
            HttpStatus.CONTENT_TOO_LARGE,
            "content-too-large",
            "The request body is larger than the limit of this path.",
            correlationId);
        return;
      }
    }

    if (route.accessMode() == AccessMode.AUTHENTICATED
        && route.operation(method) == Operation.WRITE
        && !accessLog.canWrite()) {
      problem(
          response,
          HttpStatus.SERVICE_UNAVAILABLE,
          "audit-unavailable",
          "The request cannot be recorded now.",
          correlationId);
      return;
    }

    RequestState state = new RequestState(route, caller, correlationId);
    state.attach(forwarded);
    try {
      chain.doFilter(forwarded, response);
    } finally {
      if (route.accessMode() == AccessMode.AUTHENTICATED) {
        int status = response.getStatus();
        log(
            route,
            method,
            caller,
            correlationId,
            state,
            status >= 500 ? AccessLog.Result.ERROR : AccessLog.Result.OK,
            status,
            start);
      }
    }
  }

  private void preflight(
      HttpServletRequest request,
      HttpServletResponse response,
      ResolvedRoute route,
      String correlationId)
      throws IOException {
    if (route.cors() == null) {
      problem(
          response,
          HttpStatus.FORBIDDEN,
          "cors-not-allowed",
          "Cross-origin requests are not allowed on this path.",
          correlationId);
      return;
    }
    if (corsProcessor.processRequest(route.cors(), request, response)) {
      response.setStatus(HttpStatus.OK.value());
    }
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
        new AccessLog.Entry(
            correlationId,
            caller.id(),
            route.module(),
            route.pattern().getPatternString(),
            method,
            route.operation(method).name().toLowerCase(Locale.ROOT),
            state == null ? null : state.listRule(),
            state == null ? null : state.listSize(),
            result,
            status,
            (System.nanoTime() - start) / 1_000_000));
  }

  private void problem(
      HttpServletResponse response,
      HttpStatus status,
      String code,
      String detail,
      String correlationId)
      throws IOException {
    Problems.write(response, Problems.of(status, code, detail, correlationId), jsonMapper);
  }

  private static String correlationId(String header) {
    if (header != null && UUID_PATTERN.matcher(header).matches()) {
      return header.toLowerCase(Locale.ROOT);
    }
    return UUID.randomUUID().toString();
  }

  private static boolean hasTokenInUrl(String query) {
    return query != null && TOKEN_PARAMETER.matcher(query).find();
  }

  private static String allowHeader(ResolvedRoute route) {
    Set<String> allowed = new TreeSet<>(route.methods());
    if (allowed.contains(HttpMethod.GET.name())) {
      allowed.add(HttpMethod.HEAD.name());
    }
    return String.join(", ", allowed);
  }

  /**
   * Reads the body up to the limit, so that the module code never sees a body above it.
   *
   * @return a request with the buffered body, or {@code null} when the body is above the limit
   */
  private static HttpServletRequest limitBody(HttpServletRequest request, long limit)
      throws IOException {
    long declared = request.getContentLengthLong();
    if (declared > limit) {
      return null;
    }
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    try (InputStream in = request.getInputStream()) {
      byte[] chunk = new byte[8192];
      long total = 0;
      int read;
      while ((read = in.read(chunk)) != -1) {
        total += read;
        if (total > limit) {
          return null;
        }
        buffer.write(chunk, 0, read);
      }
    }
    return new BufferedBodyRequest(request, buffer.toByteArray());
  }

  /** A request whose body was read into memory within the limit. */
  private static final class BufferedBodyRequest extends HttpServletRequestWrapper {
    private final byte[] body;

    BufferedBodyRequest(HttpServletRequest request, byte[] body) {
      super(request);
      this.body = body;
    }

    @Override
    public ServletInputStream getInputStream() {
      ByteArrayInputStream in = new ByteArrayInputStream(body);
      return new ServletInputStream() {
        @Override
        public boolean isFinished() {
          return in.available() == 0;
        }

        @Override
        public boolean isReady() {
          return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
          throw new UnsupportedOperationException("Asynchronous read is not supported");
        }

        @Override
        public int read() {
          return in.read();
        }

        @Override
        public int read(byte[] b, int off, int len) {
          return in.read(b, off, len);
        }
      };
    }

    @Override
    public BufferedReader getReader() {
      String encoding = getCharacterEncoding();
      Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
      return new BufferedReader(new InputStreamReader(getInputStream(), charset));
    }

    @Override
    public int getContentLength() {
      return body.length;
    }

    @Override
    public long getContentLengthLong() {
      return body.length;
    }
  }
}
