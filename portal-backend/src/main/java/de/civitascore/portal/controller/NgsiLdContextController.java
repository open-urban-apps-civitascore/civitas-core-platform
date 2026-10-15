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
 * The public JSON-LD {@code @context} documents of the published data structure versions, which
 * NGSI-LD clients and the NGSI-LD storage resolve to expand entity attributes. The endpoint needs
 * no authentication: a context carries only the attribute names of a published data structure, and
 * every NGSI-LD client must be able to read it.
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

  @GetMapping("/{urn}")
  @Operation(
      operationId = "getNgsiLdContext",
      summary = "Get the JSON-LD @context of a published data structure version",
      description =
          "Public, without authentication. Serves only data structure versions in status"
              + " AVAILABLE. The response can be cached.")
  @ApiResponse(responseCode = "200", description = "The JSON-LD @context document")
  @ApiResponse(
      responseCode = "404",
      description = "The URN names no AVAILABLE data structure version")
  public ResponseEntity<Map<String, Object>> context(
      @Parameter(
              description = "Versioned CORE URN of the data structure version's model",
              example =
                  "urn:core:platform:civitas:element:common:4efe004c-2dcb-8c11-b006-ca19ac540baf:1.0.0")
          @PathVariable
          String urn) {
    return ngsiLdContextService
        .context(urn)
        .map(
            context ->
                ResponseEntity.ok()
                    .contentType(JSON_LD)
                    .cacheControl(CacheControl.maxAge(MAX_AGE).cachePublic())
                    .body(context))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }
}
