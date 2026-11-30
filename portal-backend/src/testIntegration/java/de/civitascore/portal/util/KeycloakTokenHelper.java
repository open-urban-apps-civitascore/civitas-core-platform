package de.civitascore.portal.util;

import com.fasterxml.jackson.annotation.JsonProperty;
import dasniko.testcontainers.keycloak.KeycloakContainer;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

public class KeycloakTokenHelper {

  private static final String DEFAULT_REALM = "iot";
  private static final String DEFAULT_CLIENT_ID = "test-client";
  private static final String DEFAULT_CLIENT_SECRET = "test-secret";
  private static final RestClient REST_CLIENT = RestClient.create();

  private final KeycloakContainer keycloak;
  private final String realm;
  private final String clientId;
  private final String clientSecret;

  public KeycloakTokenHelper(KeycloakContainer keycloak) {
    this(keycloak, DEFAULT_REALM, DEFAULT_CLIENT_ID, DEFAULT_CLIENT_SECRET);
  }

  public KeycloakTokenHelper(
      KeycloakContainer keycloak, String realm, String clientId, String clientSecret) {
    this.keycloak = keycloak;
    this.realm = realm;
    this.clientId = clientId;
    this.clientSecret = clientSecret;
  }

  public String getAccessToken(String username, String password) {
    try {
      KeycloakTokenResponse response =
          REST_CLIENT
              .post()
              .uri(buildTokenUrl())
              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
              .body(createTokenForm(username, password))
              .retrieve()
              .body(KeycloakTokenResponse.class);

      if (response == null || response.accessToken() == null) {
        throw new IllegalStateException("Failed to obtain access token");
      }

      return response.accessToken();
    } catch (RestClientException e) {
      throw new IllegalStateException("Failed to authenticate with Keycloak", e);
    }
  }

  private String buildTokenUrl() {
    return keycloak.getAuthServerUrl() + "/realms/" + realm + "/protocol/openid-connect/token";
  }

  private MultiValueMap<String, String> createTokenForm(String username, String password) {
    MultiValueMap<String, String> formData = new LinkedMultiValueMap<>();
    formData.add("grant_type", "password");
    formData.add("client_id", clientId);
    formData.add("client_secret", clientSecret);
    formData.add("username", username);
    formData.add("password", password);

    return formData;
  }

  public record KeycloakTokenResponse(
      @JsonProperty("access_token") String accessToken,
      @JsonProperty("refresh_token") String refreshToken,
      @JsonProperty("token_type") String tokenType,
      @JsonProperty("expires_in") Integer expiresIn) {}
}
