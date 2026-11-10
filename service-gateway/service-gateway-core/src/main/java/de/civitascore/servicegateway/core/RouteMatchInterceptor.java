package de.civitascore.servicegateway.core;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Stops a request when Spring MVC chose the handler of another route than the one whose rules the
 * core applied. The core chooses the route by its path pattern only; Spring MVC also checks the
 * conditions of a mapping ({@code params}, {@code consumes}, {@code headers}, {@code produces}) and
 * can fall back to a less specific handler. Without this check, the rules of one route (for example
 * {@code public}) would apply to the code of another (for example one that needs a caller).
 */
final class RouteMatchInterceptor implements HandlerInterceptor {

  private static final Logger LOG = LoggerFactory.getLogger(RouteMatchInterceptor.class);

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    Object chosen = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    if (chosen != null
        && request.getAttribute(GatewayFilter.ROUTE_ATTRIBUTE) instanceof ResolvedRoute route
        && !route.pattern().getPatternString().equals(chosen.toString())) {
      LOG.warn(
          "Request for {} reached the handler of {}; the core stops it",
          route.pattern().getPatternString(),
          chosen);
      throw new RouteMismatchException();
    }
    return true;
  }

  /** The handler of Spring MVC belongs to another route than the rules of the core. */
  static final class RouteMismatchException extends RuntimeException {
    RouteMismatchException() {
      super("Handler of another route", null, false, false);
    }
  }
}
