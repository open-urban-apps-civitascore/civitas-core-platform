package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.ErrorRenderer;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.json.JsonMapper;

/**
 * RFC 9457 problem answers with the type {@code urn:civitas:error:<CODE>}, as the portal backend.
 * No stack trace, class name or version.
 */
final class Problems {

  private static final Logger LOG = LoggerFactory.getLogger(Problems.class);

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
    identify(problem, correlationId);
    return problem;
  }

  /** Identifies the request without including its path in the answer. */
  static void identify(ProblemDetail problem, String correlationId) {
    if (correlationId != null) {
      problem.setProperty(CORRELATION_ID, correlationId);
    }
    problem.setInstance(instance(correlationId));
  }

  /**
   * The {@code instance} of a problem: the correlation id as a URN. Without it, Spring would set
   * the request path.
   *
   * @param correlationId correlation id, or {@code null}
   * @return the URN, or {@code null}
   */
  static URI instance(String correlationId) {
    return correlationId == null ? null : URI.create("urn:civitas:request:" + correlationId);
  }

  /**
   * A generic text for a status, for errors whose own text can repeat the input.
   *
   * @param status HTTP status
   * @return the text
   */
  static String genericDetail(int status) {
    HttpStatus resolved = HttpStatus.resolve(status);
    return resolved == null ? "The request could not be processed." : resolved.getReasonPhrase();
  }

  /**
   * Writes a problem into a response that no controller handles, in the format of the renderer of
   * the route, or in RFC 9457.
   *
   * @param response the response
   * @param problem the problem
   * @param jsonMapper JSON mapper
   * @param renderer renderer of the route, or {@code null}
   * @throws IOException when the response cannot be written
   */
  static void write(
      HttpServletResponse response,
      ProblemDetail problem,
      JsonMapper jsonMapper,
      ErrorRenderer renderer)
      throws IOException {
    response.setStatus(problem.getStatus());
    ErrorRenderer.Rendered rendered = render(renderer, problem);
    if (rendered != null) {
      response.setContentType(rendered.contentType());
      response.getOutputStream().write(rendered.body());
      response.flushBuffer();
      return;
    }
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setCharacterEncoding("UTF-8");
    response.getWriter().write(jsonMapper.writeValueAsString(problem));
    response.flushBuffer();
  }

  /**
   * Renders a problem with the renderer of a route. The renderer gets only status, code, the
   * generic text and the correlation id.
   *
   * @param renderer the renderer, or {@code null}
   * @param problem the problem
   * @return the rendered answer, or {@code null} for RFC 9457 (no renderer, or it failed)
   */
  static ErrorRenderer.Rendered render(ErrorRenderer renderer, ProblemDetail problem) {
    if (renderer == null) {
      return null;
    }
    try {
      String type = problem.getType() == null ? "" : problem.getType().toString();
      String code = type.startsWith(URN_PREFIX) ? type.substring(URN_PREFIX.length()) : "error";
      Object correlationId =
          problem.getProperties() == null ? null : problem.getProperties().get(CORRELATION_ID);
      ErrorRenderer.Rendered rendered =
          renderer.render(
              new ErrorRenderer.Error(
                  problem.getStatus(),
                  code,
                  problem.getDetail(),
                  correlationId == null ? null : correlationId.toString()));
      if (rendered == null || rendered.contentType() == null || rendered.body() == null) {
        return null;
      }
      // An invalid content type must not change the status: RFC 9457 instead. A wildcard type
      // (for example application/*) is not a valid Content-Type of a response (C6-1).
      MediaType mediaType = MediaType.parseMediaType(rendered.contentType());
      if (mediaType.isWildcardType() || mediaType.isWildcardSubtype()) {
        LOG.warn("Error renderer gave a wildcard content type, answer in RFC 9457");
        return null;
      }
      return rendered;
    } catch (VirtualMachineError e) {
      throw e;
    } catch (Throwable e) {
      // Also an Error of the renderer (for example an AssertionError) must not empty the answer.
      LOG.warn("Error renderer failed, answer in RFC 9457: {}", e.getClass().getSimpleName());
      return null;
    }
  }
}
