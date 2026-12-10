package de.civitascore.portal.controller;

import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.input.DataStructureVersionCreateInputDTO;
import de.civitascore.portal.model.input.DataStructureVersionInputDTO;
import de.civitascore.portal.model.input.DataStructureVersionMetaInputDTO;
import de.civitascore.portal.model.input.DataStructureVersionNumberInputDTO;
import de.civitascore.portal.model.output.DataStructureVersionOutputDTO;
import de.civitascore.portal.model.output.assembler.DataStructureVersionAssembler;
import de.civitascore.portal.problem.ProblemType;
import de.civitascore.portal.problem.Problems;
import de.civitascore.portal.service.DataStructureVersionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tools.jackson.databind.JsonNode;

/**
 * REST controller for managing data structure version resources nested under a parent data
 * structure.
 *
 * <p>Versions support a release/unrelease lifecycle. The model (a JSON Schema document) is
 * persisted directly on the version and returned as-is.
 */
@RestController
@RequestMapping("/datastructures/{dataStructureId}/versions")
@RequiredArgsConstructor
@Tag(name = "Data structure versions", description = "Data structure version management endpoints")
public class DataStructureVersionController {

  private final DataStructureVersionService dataStructureVersionService;
  private final DataStructureVersionAssembler dataStructureVersionAssembler;
  private final JsonMergePatch jsonMergePatch;

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Create a new data structure version",
      description =
          "Creates a DRAFT version with the given model, or an empty model, numbered as"
              + " versionIncrement says. A new data structure has version 1.0.0 already.")
  @Problems({
    ProblemType.VALIDATION_FAILED,
    ProblemType.INVALID_INPUT,
    ProblemType.NOT_FOUND,
    ProblemType.UNIQUE_CONSTRAINT_VIOLATION,
    ProblemType.MODEL_REFERENCE_NOT_AVAILABLE,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public ResponseEntity<DataStructureVersionOutputDTO> createDataStructureVersion(
      @PathVariable UUID dataStructureId,
      @Valid @RequestBody DataStructureVersionCreateInputDTO input) {
    DataStructureVersion created = dataStructureVersionService.create(dataStructureId, input);
    return ResponseEntity.created(Locations.ofCreated(created.getId()))
        .body(dataStructureVersionAssembler.toOutput(created));
  }

  @GetMapping("/{versionId}")
  @Operation(summary = "Get data structure version by ID")
  @Problems(ProblemType.NOT_FOUND)
  public DataStructureVersionOutputDTO getDataStructureVersion(
      @PathVariable UUID dataStructureId, @PathVariable UUID versionId) {
    return dataStructureVersionAssembler.toOutput(
        dataStructureVersionService.findOwned(dataStructureId, versionId));
  }

  @PutMapping("/{versionId}")
  @Operation(summary = "Replace a data structure version")
  @Problems({
    ProblemType.NOT_FOUND,
    ProblemType.UNIQUE_CONSTRAINT_VIOLATION,
    ProblemType.MODEL_REFERENCE_NOT_AVAILABLE,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public DataStructureVersionOutputDTO updateDataStructureVersion(
      @PathVariable UUID dataStructureId,
      @PathVariable UUID versionId,
      @Valid @RequestBody DataStructureVersionInputDTO input) {
    return dataStructureVersionAssembler.toOutput(
        dataStructureVersionService.update(dataStructureId, versionId, input));
  }

  @PatchMapping("/{versionId}")
  @Operation(
      summary = "Partially update a data structure version",
      description = JsonMergePatch.OPERATION_DESCRIPTION)
  @Problems({
    ProblemType.NOT_FOUND,
    ProblemType.UNIQUE_CONSTRAINT_VIOLATION,
    ProblemType.MODEL_REFERENCE_NOT_AVAILABLE,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public DataStructureVersionOutputDTO patchDataStructureVersion(
      @PathVariable UUID dataStructureId,
      @PathVariable UUID versionId,
      @RequestBody JsonNode updates) {
    DataStructureVersionInputDTO current =
        dataStructureVersionAssembler.toInput(
            dataStructureVersionService.findOwned(dataStructureId, versionId));
    DataStructureVersionInputDTO patched = jsonMergePatch.apply(current, updates, versionId);
    return dataStructureVersionAssembler.toOutput(
        dataStructureVersionService.update(dataStructureId, versionId, patched));
  }

  @DeleteMapping("/{versionId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Delete a data structure version",
      description =
          "Deletes a DRAFT or AVAILABLE version that nothing uses, and its model version from the"
              + " model registry. Other versions stay. A deleted major's number is given out again"
              + " when no higher version remains, a deleted minor's when no higher version remains"
              + " in its major. The data structure stays, also without versions.")
  @Problems({
    ProblemType.NOT_FOUND,
    ProblemType.RESOURCE_IN_USE,
    ProblemType.FOREIGN_KEY_VIOLATION,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public void deleteDataStructureVersion(
      @PathVariable UUID dataStructureId, @PathVariable UUID versionId) {
    dataStructureVersionService.delete(dataStructureId, versionId);
  }

  @PatchMapping("/{versionId}/released/meta")
  @Operation(
      summary = "Update metadata of a released data structure version",
      description =
          "Applies a JSON merge patch to the description of a released data structure version"
              + " (AVAILABLE status). An omitted field keeps its value. The description is the only"
              + " field of a released version that can change; a request that contains any other"
              + " field answers 400. For DRAFT versions, use PATCH"
              + " /datastructures/{dataStructureId}/versions/{versionId} instead.")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content = @Content(schema = @Schema(implementation = DataStructureVersionMetaInputDTO.class)))
  @Problems(ProblemType.NOT_FOUND)
  public DataStructureVersionOutputDTO updateDataStructureVersionReleasedMeta(
      @PathVariable UUID dataStructureId,
      @PathVariable UUID versionId,
      @RequestBody JsonNode updates) {
    DataStructureVersionMetaInputDTO current =
        dataStructureVersionService.toMetaInput(
            dataStructureVersionService.findOwned(dataStructureId, versionId));
    DataStructureVersion updated =
        dataStructureVersionService.updateReleasedMeta(
            dataStructureId, versionId, jsonMergePatch.apply(current, updates, versionId));
    return dataStructureVersionAssembler.toOutput(updated);
  }

  @PostMapping("/{versionId}/release")
  @Operation(
      summary = "Release a data structure version",
      description =
          "Releases a data structure version by setting status to AVAILABLE. Requires a model"
              + " (JSON schema) with exactly one root Element that reaches every other member.")
  @Problems({
    ProblemType.NOT_FOUND,
    ProblemType.MODEL_ROOT_MISSING,
    ProblemType.MODEL_MEMBER_UNREACHABLE,
    ProblemType.MODEL_MISSING,
    ProblemType.MODEL_REFERENCE_NOT_AVAILABLE,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public DataStructureVersionOutputDTO releaseDataStructureVersion(
      @PathVariable UUID dataStructureId, @PathVariable UUID versionId) {
    DataStructureVersion released = dataStructureVersionService.release(dataStructureId, versionId);
    return dataStructureVersionAssembler.toOutput(released);
  }

  @PostMapping("/{versionId}/unrelease")
  @Operation(
      summary = "Unrelease a data structure version",
      description = "Unreleases a data structure version by setting status back to DRAFT.")
  @Problems({ProblemType.NOT_FOUND, ProblemType.RESOURCE_IN_USE})
  public DataStructureVersionOutputDTO unreleaseDataStructureVersion(
      @PathVariable UUID dataStructureId, @PathVariable UUID versionId) {
    DataStructureVersion unreleased =
        dataStructureVersionService.unrelease(dataStructureId, versionId);
    return dataStructureVersionAssembler.toOutput(unreleased);
  }

  @PostMapping("/{versionId}/duplicate")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Duplicate a data structure version",
      description =
          "Creates a new DRAFT version with the description, model name and imported structures"
              + " of the source version. The model registry copies the source's model with its"
              + " styles and references to the next major after the highest version, or to the next"
              + " minor in the major of baseVersionId, by default the source's. Any version can be"
              + " duplicated.")
  @Problems({
    ProblemType.VALIDATION_FAILED,
    ProblemType.INVALID_INPUT,
    ProblemType.NOT_FOUND,
    ProblemType.MODEL_REFERENCE_NOT_AVAILABLE,
    ProblemType.MODEL_MISSING,
    ProblemType.UNIQUE_CONSTRAINT_VIOLATION,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public ResponseEntity<DataStructureVersionOutputDTO> duplicateDataStructureVersion(
      @PathVariable UUID dataStructureId,
      @PathVariable UUID versionId,
      @Valid @RequestBody DataStructureVersionNumberInputDTO input) {
    DataStructureVersion duplicated =
        dataStructureVersionService.duplicate(dataStructureId, versionId, input);
    URI location =
        ServletUriComponentsBuilder.fromCurrentContextPath()
            .path("/datastructures/{dataStructureId}/versions/{id}")
            .buildAndExpand(dataStructureId, duplicated.getId())
            .toUri();
    return ResponseEntity.created(location)
        .body(dataStructureVersionAssembler.toOutput(duplicated));
  }
}
