package de.civitascore.servicegateway.api;

/** What the core knows about the current request. Inject it into a controller. */
public interface RequestContext {

  /**
   * The caller of the current request.
   *
   * @return the caller from APISIX, or an anonymous caller on an optional route without a token
   */
  Caller caller();

  /**
   * The correlation id of the current request, also in the response header and in each log entry.
   *
   * @return a UUID
   */
  String correlationId();
}
