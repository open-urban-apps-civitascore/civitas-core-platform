package de.civitascore.servicegateway.api;

/**
 * Format of the error answers of a route, for example {@code ows:ExceptionReport} for an OGC
 * service. Without a renderer, the core answers errors in RFC 9457. The core sets the status and
 * the content; the renderer only gives the format. When the renderer throws or gives nothing, the
 * core answers in RFC 9457.
 */
@FunctionalInterface
public interface ErrorRenderer {

  /**
   * Renders one error.
   *
   * @param error what the core tells about the error; never a message of an exception or input of
   *     the request
   * @return content type and body of the answer
   */
  Rendered render(Error error);

  /**
   * One error of the core.
   *
   * @param status HTTP status
   * @param code error code of the core, for example {@code unauthenticated}, {@code
   *     method-not-allowed}, {@code content-too-large}, {@code opa-unavailable}, {@code http-404}
   * @param title generic text
   * @param correlationId correlation id of the request
   */
  record Error(int status, String code, String title, String correlationId) {}

  /**
   * The rendered answer.
   *
   * @param contentType content type, for example {@code application/xml}
   * @param body body
   */
  record Rendered(String contentType, byte[] body) {}
}
