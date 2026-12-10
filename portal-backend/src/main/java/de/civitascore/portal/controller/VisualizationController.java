package de.civitascore.portal.controller;

import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.input.DashboardInputDTO;
import de.civitascore.portal.model.output.DashboardOutputDTO;
import de.civitascore.portal.model.output.assembler.DashboardAssembler;
import de.civitascore.portal.problem.ProblemType;
import de.civitascore.portal.problem.Problems;
import de.civitascore.portal.repository.specification.VisualizationSpec;
import de.civitascore.portal.security.DashboardVisibility;
import de.civitascore.portal.service.DashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for the visualizations (dashboards) of a dataset. Visualizations are
 * replace-only: there is no PATCH operation.
 */
@RestController
@RequestMapping("/datasets/{dataSetId}/visualizations")
@RequiredArgsConstructor
@Tag(name = VisualizationController.TAG, description = VisualizationController.TAG_DESCRIPTION)
public class VisualizationController {

  static final String TAG = "Visualizations";
  static final String TAG_DESCRIPTION = "Dataset visualization (dashboard) endpoints";

  private static final String DATA_SET_ID_DESCRIPTION = "UUID of the dataset";
  private static final String VISUALIZATION_ID_DESCRIPTION = "UUID of the visualization";
  private static final int UUID_LENGTH = 36;

  private final DashboardService dashboardService;
  private final DashboardAssembler dashboardAssembler;
  private final DashboardVisibility dashboardVisibility;

  @GetMapping
  @Operation(
      summary = "List visualizations for a dataset",
      description =
          "Returns a paginated list of the visualizations of the dataset. Unpublished"
              + " visualizations are listed only for callers who may edit them.")
  public Page<DashboardOutputDTO> listVisualizations(
      @Parameter(
              description = DATA_SET_ID_DESCRIPTION,
              schema = @Schema(format = "uuid", maxLength = UUID_LENGTH))
          @PathVariable
          UUID dataSetId,
      @ParameterObject VisualizationSpec spec,
      @ParameterObject
          @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable) {
    return dashboardAssembler.toOutput(
        dashboardService.findAll(dashboardVisibility.visible(spec), pageable));
  }

  @GetMapping("/{id}")
  @Operation(
      summary = "Get visualization by id",
      description =
          "Returns one visualization of the dataset by its UUID. An unpublished visualization"
              + " is found only by callers who may edit it.")
  @Problems(ProblemType.NOT_FOUND)
  public DashboardOutputDTO getVisualization(
      @Parameter(
              description = DATA_SET_ID_DESCRIPTION,
              schema = @Schema(format = "uuid", maxLength = UUID_LENGTH))
          @PathVariable
          UUID dataSetId,
      @Parameter(
              description = VISUALIZATION_ID_DESCRIPTION,
              schema = @Schema(format = "uuid", maxLength = UUID_LENGTH))
          @PathVariable
          UUID id) {
    return dashboardAssembler.toOutput(
        dashboardVisibility.requireVisible(
            dashboardService.findByIdAndDataSetOrThrow(id, dataSetId)));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Create a visualization",
      description = "Creates a visualization for the dataset and returns it.")
  @Problems({ProblemType.NOT_FOUND, ProblemType.INVALID_INPUT, ProblemType.RESOURCE_IN_USE})
  public ResponseEntity<DashboardOutputDTO> createVisualization(
      @Parameter(
              description = DATA_SET_ID_DESCRIPTION,
              schema = @Schema(format = "uuid", maxLength = UUID_LENGTH))
          @PathVariable
          UUID dataSetId,
      @Valid @RequestBody DashboardInputDTO input) {
    input.setDataSetId(dataSetId);
    Dashboard created = dashboardService.create(input);
    return ResponseEntity.created(Locations.ofCreated(created.getId()))
        .body(dashboardAssembler.toOutput(created));
  }

  @PutMapping("/{id}")
  @Operation(
      summary = "Replace a visualization",
      description = "Fully replaces a visualization of the dataset with the provided input.")
  @Problems({ProblemType.NOT_FOUND, ProblemType.INVALID_INPUT, ProblemType.RESOURCE_IN_USE})
  public DashboardOutputDTO updateVisualization(
      @Parameter(
              description = DATA_SET_ID_DESCRIPTION,
              schema = @Schema(format = "uuid", maxLength = UUID_LENGTH))
          @PathVariable
          UUID dataSetId,
      @Parameter(
              description = VISUALIZATION_ID_DESCRIPTION,
              schema = @Schema(format = "uuid", maxLength = UUID_LENGTH))
          @PathVariable
          UUID id,
      @Valid @RequestBody DashboardInputDTO input) {
    dashboardService.findByIdAndDataSetOrThrow(id, dataSetId);
    input.setDataSetId(dataSetId);
    return dashboardAssembler.toOutput(dashboardService.update(id, input));
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Delete a visualization",
      description = "Permanently deletes a visualization of the dataset by its UUID.")
  @Problems({ProblemType.NOT_FOUND, ProblemType.RESOURCE_IN_USE})
  public void deleteVisualization(
      @Parameter(
              description = DATA_SET_ID_DESCRIPTION,
              schema = @Schema(format = "uuid", maxLength = UUID_LENGTH))
          @PathVariable
          UUID dataSetId,
      @Parameter(
              description = VISUALIZATION_ID_DESCRIPTION,
              schema = @Schema(format = "uuid", maxLength = UUID_LENGTH))
          @PathVariable
          UUID id) {
    dashboardService.findByIdAndDataSetOrThrow(id, dataSetId);
    dashboardService.deleteById(id);
  }
}
