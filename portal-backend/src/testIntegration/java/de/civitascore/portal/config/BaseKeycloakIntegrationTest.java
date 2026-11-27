package de.civitascore.portal.config;

import dasniko.testcontainers.keycloak.KeycloakContainer;
import de.civitascore.portal.util.KeycloakTokenHelper;
import de.civitascore.portal.util.TestContainerImages;
import java.net.URI;
import lombok.AccessLevel;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.KeycloakBuilder;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.admin.client.resource.UsersResource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.http.server.LocalTestWebServer;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test-integration")
@AutoConfigureRestTestClient
@Testcontainers
@Import({
  PortalTestDataFactory.class,
  InfraTestDataFactory.class,
  OmitNullRequestFieldsConfiguration.class,
  GatewayRequestFactsConfiguration.class,
  AnswerRecordingConfiguration.class
})
@Slf4j(access = AccessLevel.PROTECTED)
public abstract class BaseKeycloakIntegrationTest {

  protected static final PostgreSQLContainer POSTGRES;
  protected static final KeycloakContainer KEYCLOAK;

  static {
    POSTGRES =
        new PostgreSQLContainer(TestContainerImages.POSTGRES)
            .withDatabaseName("iot_schema")
            .withUsername("iot")
            .withPassword("iot")
            .withReuse(true);

    KEYCLOAK =
        new KeycloakContainer(TestContainerImages.KEYCLOAK)
            .withRealmImportFile("keycloak/iot-realm.json")
            .withReuse(true);

    POSTGRES.start();
    KEYCLOAK.start();

    log.info("Test Containers Started");
    log.debug("PostgreSQL URL: " + POSTGRES.getJdbcUrl());
    log.debug("Keycloak URL: " + KEYCLOAK.getAuthServerUrl());
  }

  @Autowired protected RestTestClient client;
  @Autowired private ApplicationContext applicationContext;

  protected KeycloakTokenHelper tokenHelper;
  protected Keycloak keycloakAdminClient;
  protected static final String REALM_NAME = "iot";

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    // Register container properties after they're started
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");

    String authServerUrl = KEYCLOAK.getAuthServerUrl();
    String issuerUri = authServerUrl + "/realms/iot";
    String jwkSetUri = issuerUri + "/protocol/openid-connect/certs";

    registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> issuerUri);
    registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> jwkSetUri);

    // KeycloakProperties (@NotBlank authServerUrl/realm) is required at context load; wire it from
    // the started container so the Keycloak integration tests are self-contained locally.
    registry.add("keycloak.auth-server-url", KEYCLOAK::getAuthServerUrl);
    registry.add("keycloak.realm", () -> REALM_NAME);
  }

  @BeforeEach
  void baseSetUp() {
    if (!POSTGRES.isRunning() || !KEYCLOAK.isRunning()) {
      throw new IllegalStateException("Test containers stopped unexpectedly!");
    }

    tokenHelper = new KeycloakTokenHelper(KEYCLOAK);

    keycloakAdminClient =
        KeycloakBuilder.builder()
            .serverUrl(KEYCLOAK.getAuthServerUrl())
            .realm("master")
            .username(KEYCLOAK.getAdminUsername())
            .password(KEYCLOAK.getAdminPassword())
            .clientId("admin-cli")
            .build();

    log.info("PostgreSQL running at " + POSTGRES.getJdbcUrl());
    log.info("Keycloak running at " + KEYCLOAK.getAuthServerUrl());
  }

  @AfterEach
  void baseCleanup() {
    if (keycloakAdminClient != null) {
      try {
        keycloakAdminClient.close();
      } catch (Exception e) {
        log.warn("Failed to close Keycloak admin client: {}", e.getMessage());
      }
    }
  }

  @AfterAll
  static void tearDown() {
    log.info("Test Containers will be stopped automatically by Testcontainers");
  }

  protected <T> ResponseEntity<T> send(
      String uri, HttpMethod method, HttpEntity<?> request, Class<T> type) {
    return toResponseEntity(prepare(client.method(method).uri(uri), request).returnResult(type));
  }

  protected <T> ResponseEntity<T> send(
      String uri, HttpMethod method, HttpEntity<?> request, ParameterizedTypeReference<T> type) {
    return toResponseEntity(prepare(client.method(method).uri(uri), request).returnResult(type));
  }

  protected <T> ResponseEntity<T> send(
      URI uri, HttpMethod method, HttpEntity<?> request, Class<T> type) {
    return toResponseEntity(
        prepare(client.method(method).uri(onServer(uri)), request).returnResult(type));
  }

  protected <T> ResponseEntity<T> send(
      URI uri, HttpMethod method, HttpEntity<?> request, ParameterizedTypeReference<T> type) {
    return toResponseEntity(
        prepare(client.method(method).uri(onServer(uri)), request).returnResult(type));
  }

  /**
   * RestTestClient resolves a relative URI against the base URL, which drops the context path; the
   * URI is already encoded, so it must not pass through a URI template either.
   */
  private URI onServer(URI uri) {
    return uri.isAbsolute()
        ? uri
        : URI.create(LocalTestWebServer.obtain(applicationContext).uri() + uri);
  }

  private static RestTestClient.ResponseSpec prepare(
      RestTestClient.RequestBodySpec spec, HttpEntity<?> request) {
    spec.headers(headers -> headers.addAll(request.getHeaders()));
    return request.getBody() == null ? spec.exchange() : spec.body(request.getBody()).exchange();
  }

  private static <T> ResponseEntity<T> toResponseEntity(EntityExchangeResult<T> result) {
    return ResponseEntity.status(result.getStatus())
        .headers(result.getResponseHeaders())
        .body(result.getResponseBody());
  }

  protected String getValidAccessToken() {
    return tokenHelper.getAccessToken("testuser", "password");
  }

  protected String getValidAccessToken(String username, String password) {
    return tokenHelper.getAccessToken(username, password);
  }

  protected RealmResource getRealmResource() {
    return keycloakAdminClient.realm(REALM_NAME);
  }

  protected UsersResource getUsersResource() {
    return getRealmResource().users();
  }
}
