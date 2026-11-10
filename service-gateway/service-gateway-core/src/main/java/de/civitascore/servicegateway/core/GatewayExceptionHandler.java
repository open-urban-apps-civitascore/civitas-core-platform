package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.OpaUnavailableException;
import de.civitascore.servicegateway.api.XmlRejectedException;
import java.net.URI;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Errors of module code as RFC 9457 problems with the type {@code urn:civitas:error:<CODE>} and the
 * correlation id. No stack trace, class name or message of an exception goes to the caller.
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
  ResponseEntity<ProblemDetail> opaUnavailable(OpaUnavailableException e) {
    LOG.warn("List query failed: {}", e.getMessage());
    return problem(
        HttpStatus.SERVICE_UNAVAILABLE, "opa-unavailable", "The access data is not available now.");
  }

  /**
   * The XML of the request was rejected by the hardened parser.
   *
   * @param e the exception
   * @return 400
   */
  @ExceptionHandler(XmlRejectedException.class)
  ResponseEntity<ProblemDetail> xmlRejected(XmlRejectedException e) {
    LOG.info("XML rejected: {}", e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
    return problem(
        HttpStatus.BAD_REQUEST, "xml-rejected", "The XML of the request is not accepted.");
  }

  /**
   * Any other error of module code.
   *
   * @param e the exception
   * @return 500
   */
  @ExceptionHandler(RuntimeException.class)
  ResponseEntity<ProblemDetail> unexpected(RuntimeException e) {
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
    if (body instanceof ProblemDetail problem) {
      problem.setType(URI.create(Problems.URN_PREFIX + "http-" + statusCode.value()));
      problem.setInstance(null);
      String correlationId = MDC.get(GatewayFilter.MDC_CORRELATION_ID);
      if (correlationId != null) {
        problem.setProperty(Problems.CORRELATION_ID, correlationId);
      }
    }
    return super.handleExceptionInternal(ex, body, headers, statusCode, request);
  }

  private static ResponseEntity<ProblemDetail> problem(
      HttpStatus status, String code, String detail) {
    return ResponseEntity.status(status)
        .body(Problems.of(status, code, detail, MDC.get(GatewayFilter.MDC_CORRELATION_ID)));
  }
}
