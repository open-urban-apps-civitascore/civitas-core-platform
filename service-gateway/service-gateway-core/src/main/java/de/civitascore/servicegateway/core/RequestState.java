package de.civitascore.servicegateway.core;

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
  private String listRule;
  private Integer listSize;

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

  void recordListQuery(String rule, Integer size) {
    this.listRule = rule;
    this.listSize = size;
  }

  String listRule() {
    return listRule;
  }

  Integer listSize() {
    return listSize;
  }
}
