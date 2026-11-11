package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.AllowedScopes;
import de.civitascore.servicegateway.api.Caller;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** What the core knows about the current request. Kept as a request attribute. */
final class RequestState {

  private static final String ATTRIBUTE = RequestState.class.getName();

  private final ResolvedRoute route;
  private final Caller caller;
  private final String correlationId;
  private AllowedScopes.Scopes scopes;
  private boolean scopesRejected;

  RequestState(ResolvedRoute route, Caller caller, String correlationId) {
    this.route = route;
    this.caller = caller;
    this.correlationId = correlationId;
  }

  void attach(HttpServletRequest request) {
    request.setAttribute(ATTRIBUTE, this);
  }

  /**
   * The state of the current request.
   *
   * @return the state, or {@code null} outside a request of a module route
   */
  static RequestState current() {
    RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
    if (attributes instanceof ServletRequestAttributes servlet) {
      return of(servlet.getRequest());
    }
    return null;
  }

  static RequestState of(HttpServletRequest request) {
    return request.getAttribute(ATTRIBUTE) instanceof RequestState state ? state : null;
  }

  ResolvedRoute route() {
    return route;
  }

  Caller caller() {
    return caller;
  }

  String correlationId() {
    return correlationId;
  }

  void recordScopes(AllowedScopes.Scopes scopes) {
    this.scopes = scopes;
  }

  void recordScopesRejected() {
    this.scopesRejected = true;
  }

  /**
   * The scopes that the module read.
   *
   * @return the scopes, or {@code null} when the module did not read them or they were rejected
   */
  AllowedScopes.Scopes scopes() {
    return scopes;
  }

  boolean scopesRejected() {
    return scopesRejected;
  }

  /** The module read the scopes, or tried to: the access log needs an entry (L-2). */
  boolean scopesUsed() {
    return scopes != null || scopesRejected;
  }
}
