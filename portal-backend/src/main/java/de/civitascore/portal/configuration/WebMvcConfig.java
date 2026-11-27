package de.civitascore.portal.configuration;

import java.net.URI;
import java.util.List;
import lombok.RequiredArgsConstructor;
import net.kaczmarzyk.spring.data.jpa.web.SpecificationArgumentResolver;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpRequest;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponse;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Spring MVC configuration of portal-backend. */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

  /**
   * {@inheritDoc} Registers the {@link SpecificationArgumentResolver} for JPA Specification-based
   * controller parameters.
   */
  @Override
  public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
    resolvers.add(new SpecificationArgumentResolver());
  }

  /**
   * Sets the instance of every problem that a Spring MVC handler returns without one to the request
   * path.
   */
  @Override
  public void addErrorResponseInterceptors(List<ErrorResponse.Interceptor> interceptors) {
    interceptors.add(
        new ErrorResponse.Interceptor() {
          @Override
          public void handleError(ProblemDetail detail, ErrorResponse errorResponse) {
            // Spring MVC calls only the variant with the request.
          }

          @Override
          public void handleError(
              ProblemDetail detail, ErrorResponse errorResponse, HttpRequest request) {
            if (detail.getInstance() == null) {
              detail.setInstance(URI.create(request.getURI().getRawPath()));
            }
          }
        });
  }
}
