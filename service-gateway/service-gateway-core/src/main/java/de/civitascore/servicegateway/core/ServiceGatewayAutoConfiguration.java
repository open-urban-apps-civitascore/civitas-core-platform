package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.PageLimits;
import de.civitascore.servicegateway.api.RequestContext;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

/** Core of the service gateway. Each module adds its {@link ModuleDescriptor} bean. */
@AutoConfiguration
@EnableConfigurationProperties(GatewayProperties.class)
@Import(GatewayExceptionHandler.class)
public class ServiceGatewayAutoConfiguration {

  @Bean
  ModuleRegistry serviceGatewayModuleRegistry(
      List<ModuleDescriptor> descriptors, GatewayProperties properties) {
    return ModuleRegistry.of(descriptors, properties.modules().disabled());
  }

  @Bean
  RouteTableHolder serviceGatewayRouteTable(
      ModuleRegistry registry,
      @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping,
      GatewayProperties properties) {
    return new RouteTableHolder(registry, handlerMapping, properties.limits().bodySize().toBytes());
  }

  @Bean
  AccessLog serviceGatewayAccessLog() {
    return new AccessLog();
  }

  /**
   * The OPA client is also the {@link de.civitascore.servicegateway.api.OpaListQuery} of the
   * modules.
   */
  @Bean
  OpaClient serviceGatewayOpaClient(GatewayProperties properties) {
    return new OpaClient(properties.opa().url(), properties.opa().timeout());
  }

  @Bean
  RequestContext serviceGatewayRequestContext() {
    return new DefaultRequestContext();
  }

  @Bean
  PageLimits serviceGatewayPageLimits(GatewayProperties properties) {
    int max = properties.limits().maxPageSize();
    return () -> max;
  }

  @Bean
  DefaultGatewayStatus serviceGatewayStatus(OpaClient opaClient, ModuleRegistry registry) {
    return new DefaultGatewayStatus(opaClient, registry);
  }

  /** Readiness: not ready while a required dependency of a module does not answer. */
  @Bean
  HealthIndicator moduleDependencies(DefaultGatewayStatus status) {
    return () -> status.requiredUp() ? Health.up().build() : Health.outOfService().build();
  }

  @Bean
  FilterRegistrationBean<GatewayFilter> serviceGatewayFilter(
      RouteTableHolder routeTable, AccessLog accessLog, JsonMapper jsonMapper) {
    GatewayFilter filter =
        new GatewayFilter(routeTable::get, new CallerParser(jsonMapper), accessLog, jsonMapper);
    FilterRegistrationBean<GatewayFilter> registration = new FilterRegistrationBean<>(filter);
    registration.setName("serviceGatewayFilter");
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
    return registration;
  }
}
