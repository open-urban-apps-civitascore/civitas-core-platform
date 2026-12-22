package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.AllowedScopes;
import de.civitascore.servicegateway.api.ModuleDescriptor;
import de.civitascore.servicegateway.api.PageLimits;
import de.civitascore.servicegateway.api.RequestContext;
import java.util.List;
import java.util.function.Supplier;
import org.apache.catalina.Valve;
import org.apache.catalina.core.StandardHost;
import org.apache.catalina.valves.ErrorReportValve;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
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

  /** Checks the names under {@code gateway.modules} and reads the CORS origins per module. */
  @Bean
  ModuleSettings serviceGatewayModuleSettings(Environment environment, ModuleRegistry registry) {
    return ModuleSettings.of(environment, registry);
  }

  @Bean
  RouteTableHolder serviceGatewayRouteTable(
      ModuleRegistry registry,
      @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping,
      GatewayProperties properties,
      ModuleSettings settings) {
    return new RouteTableHolder(
        registry,
        handlerMapping,
        properties.limits().bodySize().toBytes(),
        settings,
        properties.limits().bufferedBodies().toBytes());
  }

  /** Stops the start when the access log cannot write (no structured log format). */
  @Bean
  AccessLog serviceGatewayAccessLog(Environment environment) {
    AccessLog accessLog = new AccessLog();
    accessLog.start(environment);
    return accessLog;
  }

  /** Liveness: down when stdout fails, so that Kubernetes restarts the pod (writes get 503). */
  @Bean
  HealthIndicator accessLog(AccessLog accessLog) {
    return () -> accessLog.failed() ? Health.down().build() : Health.up().build();
  }

  @Bean
  BodyBudget serviceGatewayBodyBudget(GatewayProperties properties) {
    return new BodyBudget(properties.limits().bufferedBodies().toBytes());
  }

  /** The allowed scopes from the headers of APISIX (contract 3). */
  @Bean
  AllowedScopes serviceGatewayAllowedScopes() {
    return new HeaderAllowedScopes();
  }

  @Bean
  RequestContext serviceGatewayRequestContext() {
    return new DefaultRequestContext();
  }

  @Bean
  PageLimits serviceGatewayPageLimits(GatewayProperties properties) {
    int max = properties.limits().maxPageSize();
    if (max < 1) {
      throw new GatewayStartException(
          "gateway.limits.max-page-size must be at least 1, but is " + max);
    }
    return () -> max;
  }

  @Bean
  DefaultGatewayStatus serviceGatewayStatus(ModuleRegistry registry) {
    return new DefaultGatewayStatus(registry);
  }

  /** Readiness: not ready while a required dependency of a module does not answer. */
  @Bean
  HealthIndicator moduleDependencies(DefaultGatewayStatus status) {
    return () -> status.requiredUp() ? Health.up().build() : Health.outOfService().build();
  }

  /**
   * Errors that Tomcat answers itself use the route renderer or RFC 9457 (AC-8). Replaces the valve
   * that Spring Boot adds; the application turns off the error page of Spring Boot, so that every
   * error reaches this valve.
   */
  @Bean
  WebServerFactoryCustomizer<TomcatServletWebServerFactory> serviceGatewayErrorValve(
      ObjectProvider<RouteTableHolder> routeTable) {
    // The route table is built after the web server starts; the valve asks for it per error.
    Supplier<RouteTable> routes =
        () -> {
          RouteTableHolder holder = routeTable.getIfAvailable();
          return holder == null ? null : holder.getIfBuilt();
        };
    return factory ->
        factory.addContextCustomizers(
            context -> {
              if (context.getParent() instanceof StandardHost host) {
                for (Valve valve : host.getPipeline().getValves()) {
                  if (valve.getClass() == ErrorReportValve.class) {
                    host.getPipeline().removeValve(valve);
                  }
                }
                // An instance with the route table; the class name stops Tomcat from adding its
                // own.
                host.getPipeline().addValve(new ProblemErrorReportValve(routes));
                host.setErrorReportValveClass(ProblemErrorReportValve.class.getName());
              }
            });
  }

  /** Stops a request whose Spring MVC handler belongs to another route than the core chose. */
  @Bean
  WebMvcConfigurer serviceGatewayRouteMatch() {
    return new WebMvcConfigurer() {
      @Override
      public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RouteMatchInterceptor());
      }
    };
  }

  @Bean
  FilterRegistrationBean<GatewayFilter> serviceGatewayFilter(
      RouteTableHolder routeTable,
      AccessLog accessLog,
      BodyBudget bodyBudget,
      JsonMapper jsonMapper) {
    GatewayFilter filter =
        new GatewayFilter(
            routeTable::get, new CallerParser(jsonMapper), accessLog, bodyBudget, jsonMapper);
    FilterRegistrationBean<GatewayFilter> registration = new FilterRegistrationBean<>(filter);
    registration.setName("serviceGatewayFilter");
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
    return registration;
  }
}
