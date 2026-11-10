package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.ErrorRenderer;
import java.io.IOException;
import java.io.Writer;
import java.util.UUID;
import java.util.function.Supplier;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/**
 * Writes errors that Tomcat answers itself, for example a header above the limit, an encoded slash
 * in the path or {@code TRACE}. Uses the route renderer when available, else RFC 9457. It replaces
 * the HTML page of Tomcat and the error page of Spring Boot (AC-8). No stack trace, class name or
 * version.
 */
public final class ProblemErrorReportValve extends ErrorReportValve {

  private final Supplier<RouteTable> routes;

  /** Creates the valve without routes: every error in RFC 9457. */
  public ProblemErrorReportValve() {
    this(() -> null);
  }

  /**
   * Creates the valve.
   *
   * @param routes the route table, or a supplier that gives {@code null} before the start is done
   */
  ProblemErrorReportValve(Supplier<RouteTable> routes) {
    this.routes = routes;
    setShowReport(false);
    setShowServerInfo(false);
  }

  @Override
  protected void report(Request request, Response response, Throwable throwable) {
    int status = response.getStatus();
    if (status < 400 || response.getContentWritten() > 0 || !response.setErrorReported()) {
      return;
    }
    String correlationId = response.getHeader(GatewayFilter.REQUEST_ID);
    if (correlationId == null) {
      correlationId = UUID.randomUUID().toString();
      response.setHeader(GatewayFilter.REQUEST_ID, correlationId);
    }
    HttpStatus known = HttpStatus.resolve(status);
    ErrorRenderer.Rendered rendered =
        known == null
            ? null
            : Problems.render(
                renderer(request),
                Problems.of(
                    known, "http-" + status, Problems.genericDetail(status), correlationId));
    if (rendered != null) {
      try {
        response.setContentType(rendered.contentType());
        response.getOutputStream().write(rendered.body());
        response.finishResponse();
      } catch (IOException | IllegalStateException e) {
        // The connection is gone or the response is committed; nothing more can be sent.
      }
      return;
    }
    // Only fixed texts and a UUID: nothing from the request goes into the answer.
    String json =
        "{\"type\":\""
            + Problems.URN_PREFIX
            + "http-"
            + status
            + "\",\"title\":\""
            + Problems.genericDetail(status)
            + "\",\"status\":"
            + status
            + ",\"instance\":\""
            + Problems.instance(correlationId)
            + "\",\"detail\":\""
            + Problems.genericDetail(status)
            + "\",\""
            + Problems.CORRELATION_ID
            + "\":\""
            + correlationId
            + "\"}";
    try {
      response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
      response.setCharacterEncoding("UTF-8");
      Writer writer = response.getReporter();
      if (writer != null) {
        writer.write(json);
        response.finishResponse();
      }
    } catch (IOException | IllegalStateException e) {
      // The connection is gone or the response is committed; nothing more can be sent.
    }
  }

  /** The renderer of the route: from the filter, or from the path when the filter did not run. */
  private ErrorRenderer renderer(Request request) {
    try {
      if (request.getAttribute(GatewayFilter.ROUTE_ATTRIBUTE) instanceof ResolvedRoute route) {
        return route.errorRenderer();
      }
      RouteTable table = routes.get();
      String uri = request.getRequestURI();
      ResolvedRoute route = table == null || uri == null ? null : table.match(uri);
      return route == null || route.disabled() ? null : route.errorRenderer();
    } catch (RuntimeException e) {
      return null;
    }
  }
}
