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
  private volatile RouteTable table;

  RouteTableHolder(
      ModuleRegistry registry, RequestMappingHandlerMapping handlerMapping, long defaultBodyLimit) {
    this.registry = registry;
    this.handlerMapping = handlerMapping;
    this.defaultBodyLimitBytes = defaultBodyLimit;
  }

  @Override
  public void afterSingletonsInstantiated() {
    table =
        RouteTable.build(
            registry, mappings(handlerMapping.getHandlerMethods()), defaultBodyLimitBytes);
    LOG.info("Service gateway modules active: {}", String.join(", ", registry.activeNames()));
    for (String name : registry.disabledNames()) {
      LOG.info("Service gateway module {} is off", name);
    }
  }

  RouteTable get() {
    RouteTable current = table;
    if (current == null) {
      throw new IllegalStateException("The route table is not built yet");
    }
    return current;
  }

  private static Collection<RouteTable.Mapping> mappings(
      Map<RequestMappingInfo, HandlerMethod> methods) {
    List<RouteTable.Mapping> mappings = new ArrayList<>();
    for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : methods.entrySet()) {
      HandlerMethod handler = entry.getValue();
      if (handler.getBeanType().getName().startsWith("org.springframework.")) {
        continue;
      }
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
