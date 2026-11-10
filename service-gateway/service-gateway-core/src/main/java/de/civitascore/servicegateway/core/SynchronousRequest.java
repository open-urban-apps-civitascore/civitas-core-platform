package de.civitascore.servicegateway.core;

import jakarta.servlet.AsyncContext;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * The request that the module code gets: async processing is not possible. The core writes the
 * audit entries, the correlation id and the body budget around a request that ends in its filter
 * (spec 2649, contract 1: no async handlers). The start check finds the declared async return
 * types; this wrapper also stops the other ways (a handler that returns {@code Object}, a generic
 * type, {@code request.startAsync()}, {@code WebAsyncManager}). Spring MVC then answers with an
 * error, synchronously, and the module code that would run later does not run.
 */
final class SynchronousRequest extends HttpServletRequestWrapper {

  private static final String MESSAGE =
      "The service gateway does not support async module handlers (contract 1)";

  SynchronousRequest(HttpServletRequest request) {
    super(request);
  }

  @Override
  public boolean isAsyncSupported() {
    return false;
  }

  @Override
  public AsyncContext startAsync() {
    throw new IllegalStateException(MESSAGE);
  }

  @Override
  public AsyncContext startAsync(ServletRequest request, ServletResponse response) {
    throw new IllegalStateException(MESSAGE);
  }
}
