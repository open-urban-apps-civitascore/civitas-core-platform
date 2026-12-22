package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.Caller;
import de.civitascore.servicegateway.api.RequestContext;

/** {@link RequestContext} on the request attributes that the gateway filter sets. */
final class DefaultRequestContext implements RequestContext {

  @Override
  public Caller caller() {
    return state().caller();
  }

  @Override
  public String correlationId() {
    return state().correlationId();
  }

  private static RequestState state() {
    RequestState state = RequestState.current();
    if (state == null) {
      throw new IllegalStateException("No request of a module route is in progress");
    }
    return state;
  }
}
