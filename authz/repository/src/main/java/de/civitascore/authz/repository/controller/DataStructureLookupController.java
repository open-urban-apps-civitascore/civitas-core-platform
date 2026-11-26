package de.civitascore.authz.repository.controller;

import de.civitascore.authz.repository.model.dto.DataSourceStructureResponse;
import de.civitascore.authz.repository.model.dto.StructureVersionResponse;
import de.civitascore.authz.repository.service.DataStructureLookupService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller exposing the data structure lookups OPA needs for data source writes: the version
 * a data source is bound to, and the data structure of a version. 404 when the id does not exist.
 *
 * <p>Like {@link UserContextController}, this endpoint has no application-level authentication —
 * security is enforced via network policies and Linkerd mTLS (see deployment docs).
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Validated
public class DataStructureLookupController {

  private static final String UUID_PATTERN =
      "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";

  private final DataStructureLookupService dataStructureLookupService;

  @GetMapping("/datasource-structure-version/{dataSourceId}")
  public ResponseEntity<DataSourceStructureResponse> getDataSourceStructureVersion(
      @PathVariable
          @NotBlank
          @Pattern(regexp = UUID_PATTERN, message = "dataSourceId must be a valid UUID")
          String dataSourceId) {
    return dataStructureLookupService
        .getDataSourceStructureVersion(UUID.fromString(dataSourceId))
        .map(ResponseEntity::ok)
        .orElse(ResponseEntity.notFound().build());
  }

  @GetMapping("/structure-version/{versionId}")
  public ResponseEntity<StructureVersionResponse> getStructureOfVersion(
      @PathVariable
          @NotBlank
          @Pattern(regexp = UUID_PATTERN, message = "versionId must be a valid UUID")
          String versionId) {
    return dataStructureLookupService
        .getStructureOfVersion(UUID.fromString(versionId))
        .map(ResponseEntity::ok)
        .orElse(ResponseEntity.notFound().build());
  }
}
