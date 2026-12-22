package de.civitascore.servicegateway.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.pattern.PathPattern;

/**
 * Builds the route table when all beans exist, from the controller mappings and the module
 * declarations. A wrong module set stops the start here.
 */
final class RouteTableHolder implements SmartInitializingSingleton {

  private static final Logger LOG = LoggerFactory.getLogger("civitas.gateway");

  private final ModuleRegistry registry;
  private final RequestMappingHandlerMapping handlerMapping;
  private final long defaultBodyLimitBytes;
  private final ModuleSettings settings;
  private final long bodyBudgetBytes;
  private volatile RouteTable table;

  RouteTableHolder(
      ModuleRegistry registry,
      RequestMappingHandlerMapping handlerMapping,
      long defaultBodyLimit,
      ModuleSettings settings,
      long bodyBudgetBytes) {
    this.registry = registry;
    this.handlerMapping = handlerMapping;
    this.defaultBodyLimitBytes = defaultBodyLimit;
    this.settings = settings;
    this.bodyBudgetBytes = bodyBudgetBytes;
  }

  @Override
  public void afterSingletonsInstantiated() {
    table =
        RouteTable.build(
            registry,
            mappings(handlerMapping.getHandlerMethods()),
            defaultBodyLimitBytes,
            settings);
    // A body above the whole budget could never be read; such a limit is a mistake.
    for (ResolvedRoute route : table.routes()) {
      if (route.bodyLimitBytes() > bodyBudgetBytes) {
        throw new GatewayStartException(
            "The body limit "
                + route.bodyLimitBytes()
                + " of "
                + route.pattern().getPatternString()
                + " is above gateway.limits.buffered-bodies ("
                + bodyBudgetBytes
                + ")");
      }
    }
    LOG.info("Service gateway modules active: {}", String.join(", ", registry.activeNames()));
    for (String name : registry.disabledNames()) {
      LOG.info("Service gateway module {} is off", name);
    }
  }

  /**
   * The table, or {@code null} before the start is complete (for the error valve of Tomcat).
   *
   * @return the table or {@code null}
   */
  RouteTable getIfBuilt() {
    return table;
  }

  RouteTable get() {
    RouteTable current = table;
    if (current == null) {
      throw new IllegalStateException("The route table is not built yet");
    }
    return current;
  }

  /**
   * The return types that make Spring MVC answer after the filter of the core has ended. Then the
   * audit entries, the correlation id and the body budget would be wrong (spec 2649, contract 1: no
   * async handlers).
   */
  private static final List<Class<?>> ASYNC_TYPES =
      List.of(
          java.util.concurrent.Callable.class,
          java.util.concurrent.CompletionStage.class,
          java.util.concurrent.Future.class,
          org.springframework.web.context.request.async.DeferredResult.class,
          org.springframework.web.context.request.async.WebAsyncTask.class,
          org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody.class,
          org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.class);

  /** Stops the start when a module handler is async, also inside a {@code ResponseEntity}. */
  private static void checkNotAsync(HandlerMethod handler) {
    org.springframework.core.ResolvableType type =
        org.springframework.core.ResolvableType.forMethodReturnType(
            handler.getMethod(), handler.getBeanType());
    if (org.springframework.http.HttpEntity.class.isAssignableFrom(type.toClass())) {
      type = type.as(org.springframework.http.HttpEntity.class).getGeneric(0);
    }
    Class<?> returned = type.toClass();
    for (Class<?> async : ASYNC_TYPES) {
      if (async.isAssignableFrom(returned)) {
        throw new GatewayStartException(
            "Controller "
                + handler
                + " is async ("
                + returned.getSimpleName()
                + "); a module handler must answer before the core ends the request");
      }
    }
  }

  private static Collection<RouteTable.Mapping> mappings(
      Map<RequestMappingInfo, HandlerMethod> methods) {
    List<RouteTable.Mapping> mappings = new ArrayList<>();
    for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : methods.entrySet()) {
      HandlerMethod handler = entry.getValue();
      if (handler.getBeanType().getName().startsWith("org.springframework.")) {
        continue;
      }
      checkNotAsync(handler);
      RequestMappingInfo info = entry.getKey();
      Set<String> httpMethods =
          info.getMethodsCondition().getMethods().stream()
              .map(RequestMethod::name)
              .collect(Collectors.toSet());
      if (info.getPathPatternsCondition() == null) {
        continue;
      }
      for (PathPattern pattern : info.getPathPatternsCondition().getPatterns()) {
        mappings.add(
            new RouteTable.Mapping(pattern.getPatternString(), httpMethods, handler.toString()));
      }
    }
    return mappings;
  }
}
