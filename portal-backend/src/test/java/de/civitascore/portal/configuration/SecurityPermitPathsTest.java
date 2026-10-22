package de.civitascore.portal.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * The permit paths that portal-backend ships. The integration tests use their own list, so this
 * test reads the shipped configuration files.
 */
class SecurityPermitPathsTest {

  private static List<String> permitPaths(String file) throws IOException {
    List<PropertySource<?>> sources =
        new YamlPropertySourceLoader().load(file, new ClassPathResource(file));
    return new Binder(ConfigurationPropertySources.from(sources))
        .bind("security.permit-paths", Bindable.listOf(String.class))
        .orElse(List.of());
  }

  @ParameterizedTest
  @ValueSource(strings = {"application.yaml", "application-local.yaml"})
  void permitPaths_doNotOpenTheRemovedContextEndpoint(String file) throws IOException {
    // C10 is removed (design 11.11): the context backend serves the @context documents.
    assertThat(permitPaths(file))
        .isNotEmpty()
        .noneMatch(path -> path.startsWith("/contexts"))
        .contains("/actuator/health/**");
  }
}
