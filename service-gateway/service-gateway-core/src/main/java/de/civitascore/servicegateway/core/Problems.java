package de.civitascore.servicegateway.core;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.json.JsonMapper;

/**
 * RFC 9457 problem answers with the type {@code urn:civitas:error:<CODE>}, as the portal backend.
 * No stack trace, class name or version.
 */
final class Problems {

  static final String URN_PREFIX = "urn:civitas:error:";
  static final String CORRELATION_ID = "correlationId";

  private Problems() {}

  /**
   * Builds a problem.
   *
   * @param status HTTP status
   * @param code short code, for example {@code unauthenticated}
   * @param detail text for the caller, without internal details
   * @param correlationId correlation id
   * @return the problem
   */
  static ProblemDetail of(HttpStatus status, String code, String detail, String correlationId) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setType(URI.create(URN_PREFIX + code));
    if (correlationId != null) {
      problem.setProperty(CORRELATION_ID, correlationId);
    }
    return problem;
  }

  /**
   * Writes a problem into a response that no controller handles.
   *
   * @param response the response
   * @param problem the problem
   * @param jsonMapper JSON mapper
   * @throws IOException when the response cannot be written
   */
  static void write(HttpServletResponse response, ProblemDetail problem, JsonMapper jsonMapper)
      throws IOException {
    response.setStatus(problem.getStatus());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setCharacterEncoding("UTF-8");
    response.getWriter().write(jsonMapper.writeValueAsString(problem));
    response.flushBuffer();
  }
}
