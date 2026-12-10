package de.civitascore.portal.configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.ExternalDocumentation;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.Discriminator;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.security.OAuthFlow;
import io.swagger.v3.oas.models.security.OAuthFlows;
import io.swagger.v3.oas.models.security.Scopes;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.ArrayList;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/**
 * Completes the OpenAPI description that springdoc builds from the controllers: the OAuth2 security
 * scheme, the relative server URL, the request body schema of each PATCH operation and the
 * visualization discriminated union. The error responses come from {@link
 * de.civitascore.portal.configuration.openapi.ProblemResponsesCustomizer}.
 */
@Configuration
public class OpenApiConfig {

  private final KeycloakProperties keycloakProperties;
  private final OpenApiProperties openApiProperties;

  public OpenApiConfig(
      final KeycloakProperties keycloakProperties, final OpenApiProperties openApiProperties) {
    this.keycloakProperties = keycloakProperties;
    this.openApiProperties = openApiProperties;
  }

  private static final String APPLICATION_JSON = "application/json";

  /**
   * Creates the base OpenAPI definition with info metadata, license, contact, external docs, and
   * OAuth2 security scheme derived from Keycloak configuration. The scheme uses {@code
   * openapi.oauth-server-url} as the Keycloak base URL when it is set, else {@code
   * keycloak.auth-server-url}.
   *
   * @return the configured OpenAPI specification object
   */
  @Bean
  public OpenAPI customOpenAPI() {
    OpenAPI openAPI =
        new OpenAPI()
            .info(
                new Info()
                    .title("CIVITAS/CORE Data Management API")
                    .summary("Smart city data management REST API")
                    .version("2.0.0")
                    .description(
                        "REST API for the CIVITAS/CORE smart city data management platform. "
                            + "Manages datasets, data sources, data structures, users, groups, "
                            + "roles, and permissions.")
                    .license(new License().name("EUPL-1.2").url("https://eupl.eu/1.2/en/"))
                    .contact(
                        new Contact()
                            .name("CIVITAS Connect")
                            .url("https://civitasconnect.digital")))
            .externalDocs(
                new ExternalDocumentation()
                    .description("CIVITAS/CORE Developer Documentation")
                    .url("https://docs.core.civitasconnect.digital/docs_v2/Development/intro"));

    String authServerUrl =
        openApiProperties.oauthServerUrl() != null && !openApiProperties.oauthServerUrl().isBlank()
            ? openApiProperties.oauthServerUrl()
            : keycloakProperties.authServerUrl();
    String realm = keycloakProperties.realm();
    if (authServerUrl != null && !authServerUrl.isBlank() && realm != null && !realm.isBlank()) {
      String authUrl = authServerUrl + "/realms/" + realm + "/protocol/openid-connect/auth";
      String tokenUrl = authServerUrl + "/realms/" + realm + "/protocol/openid-connect/token";

      openAPI
          .components(
              new Components()
                  .addSecuritySchemes(
                      "oauth2",
                      new SecurityScheme()
                          .type(SecurityScheme.Type.OAUTH2)
                          .description("Keycloak OAuth2 Authorization Code with PKCE")
                          .flows(
                              new OAuthFlows()
                                  .authorizationCode(
                                      new OAuthFlow()
                                          .authorizationUrl(authUrl)
                                          .tokenUrl(tokenUrl)
                                          .scopes(new Scopes())))))
          .addSecurityItem(new SecurityRequirement().addList("oauth2"));
    }

    return openAPI;
  }

  /** Replace auto-generated localhost URL with a relative base path. */
  @Bean
  public OpenApiCustomizer relativeServerUrlCustomizer() {
    return openApi ->
        openApi.setServers(List.of(new io.swagger.v3.oas.models.servers.Server().url("/v1")));
  }

  /**
   * Replaces the request body of PATCH endpoints with a copy of the InputDTO schema that has all
   * fields optional (no {@code required} array). The InputDTO is the one used by PUT on the same
   * path, or, without a PUT, the one the PATCH declares itself.
   */
  @Bean
  public OpenApiCustomizer patchSchemaCustomizer() {
    return openApi -> {
      openApi.getPaths().values().forEach(pathItem -> derivePatchSchema(openApi, pathItem));
      // Remove the now-unused JsonNode schema
      if (openApi.getComponents().getSchemas() != null) {
        openApi.getComponents().getSchemas().remove("JsonNode");
      }
    };
  }

  private void derivePatchSchema(OpenAPI openApi, PathItem pathItem) {
    var opsMap = pathItem.readOperationsMap();
    var putOp = opsMap.get(PathItem.HttpMethod.PUT);
    var patchOp = opsMap.get(PathItem.HttpMethod.PATCH);
    if (patchOp == null || patchOp.getRequestBody() == null) return;

    var sourceOp = putOp != null && putOp.getRequestBody() != null ? putOp : patchOp;
    String sourceRef = extractSchemaRef(sourceOp);
    if (sourceRef == null) return;

    String inputName = sourceRef.substring(sourceRef.lastIndexOf('/') + 1);
    if (inputName.equals("JsonNode")) return;
    String patchName = "Patch" + inputName;

    Schema<?> originalSchema = openApi.getComponents().getSchemas().get(inputName);
    if (originalSchema == null) return;

    // Clone the schema: same properties, no required → all fields optional
    Schema<?> patchSchema = new Schema<>();
    patchSchema.setType(originalSchema.getType());
    patchSchema.setProperties(originalSchema.getProperties());
    patchSchema.setDescription(
        originalSchema.getDescription() != null
            ? originalSchema.getDescription()
            : "Partial update — only provided fields are modified.");

    openApi.getComponents().addSchemas(patchName, patchSchema);

    Schema<?> ref = new Schema<>().$ref("#/components/schemas/" + patchName);
    patchOp
        .getRequestBody()
        .setContent(new Content().addMediaType(APPLICATION_JSON, new MediaType().schema(ref)));
  }

  private String extractSchemaRef(io.swagger.v3.oas.models.Operation operation) {
    Content content = operation.getRequestBody().getContent();
    if (content == null) return null;
    MediaType json = content.get(APPLICATION_JSON);
    if (json == null || json.getSchema() == null) return null;
    return json.getSchema().get$ref();
  }

  private static final String VISUALIZATION_TAG = "Visualizations";
  private static final String SCHEMAS_PREFIX = "#/components/schemas/";
  private static final String DASHBOARD_INPUT_REF = SCHEMAS_PREFIX + "DashboardInputDTO";
  private static final String DASHBOARD_OUTPUT_REF = SCHEMAS_PREFIX + "DashboardOutputDTO";
  private static final String VISUALIZATION_INPUT_REF = SCHEMAS_PREFIX + "VisualizationInputDTO";
  private static final String VISUALIZATION_OUTPUT_REF = SCHEMAS_PREFIX + "VisualizationOutputDTO";

  /**
   * Documents the visualization endpoints against the discriminated union ({@code
   * VisualizationInputDTO}/{@code VisualizationOutputDTO}) rather than the concrete {@code
   * Dashboard*DTO} members. The controller is typed to the concrete members because the generic
   * CRUD stack can't instantiate the sealed union base, so springdoc never emits the union on its
   * own — this rebuilds it as {@code oneOf} + {@code discriminator} and repoints the visualization
   * operation and page-item refs at it. Runs late ({@code @Order(10)}) so it post-processes a fully
   * built model.
   */
  @Bean
  @Order(10)
  public OpenApiCustomizer visualizationUnionCustomizer() {
    return openApi -> {
      if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
        return;
      }
      var schemas = openApi.getComponents().getSchemas();

      schemas.put(
          "VisualizationInputDTO",
          unionSchema(
              DASHBOARD_INPUT_REF,
              "Visualization write payload. Structure depends on visualizationType."));
      schemas.put(
          "VisualizationOutputDTO",
          unionSchema(
              DASHBOARD_OUTPUT_REF,
              "Visualization read payload. Structure depends on visualizationType."));

      // OpenAPI 3.1 requires the discriminator property to be required on each union member.
      addRequired(schemas.get("DashboardInputDTO"), "visualizationType");
      addRequired(schemas.get("DashboardOutputDTO"), "visualizationType");

      // Repoint the visualization operations' request/response refs at the union.
      openApi
          .getPaths()
          .values()
          .forEach(pathItem ->
              pathItem
                  .readOperations()
                  .forEach(operation -> {
                    if (operation.getTags() == null
                        || !operation.getTags().contains(VISUALIZATION_TAG)) {
                      return;
                    }
                    rewriteRequestBodyRef(operation, DASHBOARD_INPUT_REF, VISUALIZATION_INPUT_REF);
                    rewriteResponseRefs(operation, DASHBOARD_OUTPUT_REF, VISUALIZATION_OUTPUT_REF);
                  }));

      // The list endpoint wraps results in PageDashboardOutputDTO, whose item ref lives in a
      // component schema (not on an operation), so repoint it explicitly.
      Schema<?> page = schemas.get("PageDashboardOutputDTO");
      if (page != null && page.getProperties() != null) {
        Schema<?> content = page.getProperties().get("content");
        if (content != null
            && content.getItems() != null
            && DASHBOARD_OUTPUT_REF.equals(content.getItems().get$ref())) {
          content.getItems().set$ref(VISUALIZATION_OUTPUT_REF);
        }
      }
    };
  }

  /**
   * Builds a {@code oneOf} union schema with a {@code visualizationType} discriminator. The mapping
   * is explicit because the discriminator value is the enum name ({@code DASHBOARD}), which would
   * otherwise not resolve against the differently-named member schema.
   */
  private Schema<?> unionSchema(String memberRef, String description) {
    return new Schema<>()
        .description(description)
        .oneOf(List.of(new Schema<>().$ref(memberRef)))
        .discriminator(
            new Discriminator().propertyName("visualizationType").mapping("DASHBOARD", memberRef));
  }

  private void addRequired(Schema<?> schema, String property) {
    if (schema == null) return;
    if (schema.getRequired() == null) {
      schema.setRequired(new ArrayList<>(List.of(property)));
    } else if (!schema.getRequired().contains(property)) {
      schema.getRequired().add(property);
    }
  }

  private void rewriteRequestBodyRef(
      io.swagger.v3.oas.models.Operation operation, String fromRef, String toRef) {
    if (operation.getRequestBody() == null || operation.getRequestBody().getContent() == null) {
      return;
    }
    MediaType json = operation.getRequestBody().getContent().get(APPLICATION_JSON);
    if (json != null && json.getSchema() != null && fromRef.equals(json.getSchema().get$ref())) {
      json.getSchema().set$ref(toRef);
    }
  }

  private void rewriteResponseRefs(
      io.swagger.v3.oas.models.Operation operation, String fromRef, String toRef) {
    if (operation.getResponses() == null) return;
    operation
        .getResponses()
        .values()
        .forEach(response -> {
          if (response.getContent() == null) return;
          MediaType json = response.getContent().get(APPLICATION_JSON);
          if (json != null
              && json.getSchema() != null
              && fromRef.equals(json.getSchema().get$ref())) {
            json.getSchema().set$ref(toRef);
          }
        });
  }
}
