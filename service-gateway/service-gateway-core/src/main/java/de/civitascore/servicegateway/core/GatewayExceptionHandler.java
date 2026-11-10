package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.ErrorRenderer;
import de.civitascore.servicegateway.api.OpaUnavailableException;
import de.civitascore.servicegateway.api.XmlRejectedException;
import java.net.URI;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.xml.sax.SAXParseException;

/**
 * Errors of module code and Spring MVC as problems with the correlation id. A route renderer can
 * replace the RFC 9457 format. No stack trace, class name or message of an exception goes to the
 * caller.
 */
@RestControllerAdvice
class GatewayExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(GatewayExceptionHandler.class);

  /**
   * OPA gave no usable answer. Never an unfiltered result.
   *
   * @param e the exception
   * @return 503
   */
  @ExceptionHandler(OpaUnavailableException.class)
  ResponseEntity<Object> opaUnavailable(OpaUnavailableException e) {
    // The cause names the kind of failure (timeout, HTTP status, parse error), not the answer.
    LOG.warn("List query failed: {} ({})", e.getMessage(), cause(e));
    return problem(
        HttpStatus.SERVICE_UNAVAILABLE, "opa-unavailable", "The access data is not available now.");
  }

  /**
   * Spring MVC chose the handler of another route than the core (mapping conditions). Fail closed:
   * the module code does not run.
   *
   * @param e the exception
   * @return 404
   */
  @ExceptionHandler(RouteMatchInterceptor.RouteMismatchException.class)
  ResponseEntity<Object> routeMismatch(RouteMatchInterceptor.RouteMismatchException e) {
    return problem(HttpStatus.NOT_FOUND, "not-found", "No resource at this path.");
  }

  /**
   * The XML of the request was rejected by the hardened parser.
   *
   * @param e the exception
   * @return 400
   */
  @ExceptionHandler(XmlRejectedException.class)
  ResponseEntity<Object> xmlRejected(XmlRejectedException e) {
    // The parser message can contain text of the body (element names), so it is not logged.
    LOG.info("XML rejected: {}", position(e.getCause()));
    return problem(
        HttpStatus.BAD_REQUEST, "xml-rejected", "The XML of the request is not accepted.");
  }

  /**
   * More parameters than Tomcat allows ({@code maxParameterCount}).
   *
   * @param e the exception
   * @return 400
   */
  @ExceptionHandler(InvalidParameterException.class)
  ResponseEntity<Object> invalidParameters(InvalidParameterException e) {
    return problem(
        HttpStatus.BAD_REQUEST,
        "invalid-parameters",
        "The parameters of the request are not valid.");
  }

  /**
   * Any other error of module code.
   *
   * @param e the exception
   * @return 500
   */
  @ExceptionHandler(RuntimeException.class)
  ResponseEntity<Object> unexpected(RuntimeException e) {
    LOG.error("Unexpected error in module code", e);
    return problem(
        HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "The request could not be processed.");
  }

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    if (body == null && ex instanceof ErrorResponse errorResponse) {
      // For many framework errors the body is still empty here; the superclass fills it later.
      body = errorResponse.getBody();
    }
    if (body instanceof ProblemDetail problem) {
      problem.setType(URI.create(Problems.URN_PREFIX + "http-" + statusCode.value()));
      // The framework text can repeat the input (for example a parameter value).
      problem.setDetail(Problems.genericDetail(statusCode.value()));
      Problems.identify(problem, MDC.get(GatewayFilter.MDC_CORRELATION_ID));
    }
    ResponseEntity<Object> answer =
        super.handleExceptionInternal(ex, body, headers, statusCode, request);
    return answer != null && answer.getBody() instanceof ProblemDetail problem
        ? rendered(problem, answer.getHeaders())
        : answer;
  }

  private static String cause(Throwable e) {
    Throwable cause = e.getCause();
    if (cause == null) {
      return "no cause";
    }
    Throwable root = cause;
    while (root.getCause() != null && root.getCause() != root) {
      root = root.getCause();
    }
    // Only class names and the HTTP status: a parser message can repeat parts of the answer.
    String text = cause.getClass().getSimpleName();
    if (cause.getMessage() != null && cause.getMessage().startsWith(OpaClient.STATUS_MESSAGE)) {
      text = text + ": " + cause.getMessage();
    }
    return root == cause ? text : text + ", root " + root.getClass().getSimpleName();
  }

  private static String position(@Nullable Throwable cause) {
    if (cause instanceof SAXParseException parse) {
      return "parse error at line " + parse.getLineNumber() + ", column " + parse.getColumnNumber();
    }
    return cause == null ? "no cause" : cause.getClass().getSimpleName();
  }

  private static ResponseEntity<Object> problem(HttpStatus status, String code, String detail) {
    return rendered(
        Problems.of(status, code, detail, MDC.get(GatewayFilter.MDC_CORRELATION_ID)),
        HttpHeaders.EMPTY);
  }

  /** The problem in the format of the renderer of the route, or in RFC 9457. */
  private static ResponseEntity<Object> rendered(ProblemDetail problem, HttpHeaders headers) {
    ErrorRenderer.Rendered rendered = Problems.render(currentRenderer(), problem);
    HttpHeaders copy = new HttpHeaders();
    copy.putAll(headers);
    if (rendered == null) {
      return ResponseEntity.status(problem.getStatus()).headers(copy).body(problem);
    }
    copy.setContentType(MediaType.parseMediaType(rendered.contentType()));
    return ResponseEntity.status(problem.getStatus()).headers(copy).body(rendered.body());
  }

  private static ErrorRenderer currentRenderer() {
    RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
    return attributes != null
            && attributes.getAttribute(
                    GatewayFilter.ROUTE_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST)
                instanceof ResolvedRoute route
        ? route.errorRenderer()
        : null;
  }
}
