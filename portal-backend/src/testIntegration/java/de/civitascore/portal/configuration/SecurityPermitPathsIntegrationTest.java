package de.civitascore.portal.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.security.AllowedScopesFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

@DisplayName("Security permit paths")
class SecurityPermitPathsIntegrationTest extends BaseKeycloakIntegrationTest {

  /** A context ID of the removed internal endpoint {@code /v1/contexts/{id}} (C10). */
  private static final String CONTEXT_ID =
      "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0:WeatherObserved";

  @Autowired private SecurityProperties securityProperties;

  @Test
  @DisplayName("security properties are loaded from YAML configuration")
  void securityProperties_shouldBeLoaded() {
    assertThat(securityProperties.permitPaths()).isNotEmpty();
    assertThat(securityProperties.permitPaths()).contains("/actuator/health/**", "/actuator/info");
  }

  @Test
  @DisplayName("protected endpoint returns 401 without authentication")
  void protectedEndpoint_shouldRequireAuthentication() {
    ResponseEntity<String> response =
        send("/datasets", HttpMethod.GET, HttpEntity.EMPTY, String.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  @DisplayName("unknown endpoint returns 401 without authentication, not 404")
  void unknownEndpoint_shouldRequireAuthenticationBeforeReturning404() {
    ResponseEntity<String> response =
        send("/nonexistent", HttpMethod.GET, HttpEntity.EMPTY, String.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  @DisplayName("the removed context endpoint needs authentication like any unknown path (C10)")
  void contextEndpoint_withoutAuthentication_returns401() {
    ResponseEntity<String> response =
        send("/contexts/" + CONTEXT_ID, HttpMethod.GET, HttpEntity.EMPTY, String.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(response.getBody()).doesNotContain("@context");
  }

  @Test
  @DisplayName("the removed context endpoint is not served to an authenticated caller (C10)")
  void contextEndpoint_withAuthentication_returns404() {
    HttpHeaders headers = new HttpHeaders();
    headers.setBearerAuth(getValidAccessToken());
    headers.set(AllowedScopesFilter.HEADER_NAME, "*");

    ResponseEntity<String> response =
        send("/contexts/" + CONTEXT_ID, HttpMethod.GET, new HttpEntity<>(headers), String.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(response.getBody()).doesNotContain("@context");
  }
}
