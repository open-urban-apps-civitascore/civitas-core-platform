package de.civitascore.portal.controller;

import de.civitascore.portal.service.NgsiLdContextService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The JSON-LD {@code @context} documents of the NGSI-LD entity types of the published data
 * structure versions, which the NGSI-LD storage resolves to expand entity types and attributes.
 * This endpoint is internal: only the platform components in the cluster (the NGSI-LD storage, NiFi
 * and the gateway guard plugin) use it, and the gateway blocks it. It needs no authentication: a
 * context carries only the attribute names of a published data structure. Clients load a context
 * through the {@code …/ngsi-ld/v1/jsonldContexts/{id}} path of a named NGSI-LD API, where the
 * gateway applies the access rules of the dataset.
 */
@RestController
@RequestMapping("/contexts")
@RequiredArgsConstructor
@Tag(name = "NGSI-LD contexts", description = "JSON-LD contexts of published data structures")
public class NgsiLdContextController {

  /** The media type of a JSON-LD document. */
  public static final MediaType JSON_LD = MediaType.parseMediaType("application/ld+json");

  /** A context of a published version never changes. */
  private static final Duration MAX_AGE = Duration.ofDays(1);

  private final NgsiLdContextService ngsiLdContextService;

  @GetMapping("/{id}")
  @Operation(
      operationId = "getNgsiLdContext",
      summary = "Get the JSON-LD @context of an entity type of a published data structure version",
      description =
          "Internal endpoint for the platform components (NGSI-LD storage, NiFi, gateway guard"
              + " plugin), without authentication. The gateway blocks it. Clients use"
              + " .../ngsi-ld/v1/jsonldContexts/{id} of a named NGSI-LD API. The ID is <element URN>:<entity"
              + " type>. Serves only data structure versions in status AVAILABLE. The response can be"
              + " cached privately.")
  @ApiResponse(responseCode = "200", description = "The JSON-LD @context document")
  @ApiResponse(
      responseCode = "404",
      description = "The ID is not valid or names no AVAILABLE data structure version")
  public ResponseEntity<Map<String, Object>> context(
      @Parameter(
              description =
                  "Versioned CORE URN of the data structure version's model, a colon and the"
                      + " entity type",
              example =
                  "urn:core:platform:civitas:element:common:4efe004c-2dcb-8c11-b006-ca19ac540baf:1.0.0:ParkingSpot")
          @PathVariable
          String id) {
    return ngsiLdContextService
        .context(id)
        .map(
            context ->
                ResponseEntity.ok()
                    .contentType(JSON_LD)
                    .cacheControl(CacheControl.maxAge(MAX_AGE).cachePrivate())
                    .body(context))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }
}
