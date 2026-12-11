package de.civitascore.portal.controller;

import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.model.output.DataSinkOutputDTO;
import de.civitascore.portal.model.output.assembler.DataSinkAssembler;
import de.civitascore.portal.problem.ProblemType;
import de.civitascore.portal.problem.Problems;
import de.civitascore.portal.repository.specification.DataSinkSpec;
import de.civitascore.portal.service.DataSinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for the Data storages (DataSinks) of a dataset: at most one per type. A sink node
 * of a Pipeline refers to a storage by its {@code configurationUrn} with the version {@code
 * latest}.
 */
@RestController
@RequestMapping("/datasets/{dataSetId}/datasinks")
@RequiredArgsConstructor
@Tag(name = "DataSinks", description = "Data storages of a dataset, one per type")
public class DataSinkController {

  private static final String CONFIRM_DATA_LOSS_DESCRIPTION =
      "Must be true when the request removes a provisioned Data storage or table: its stored"
          + " data is deleted at the next release. Layers and APIs that the request removes need no"
          + " confirmation.";

  private final DataSinkService dataSinkService;
  private final DataSinkAssembler dataSinkAssembler;

  @GetMapping
  @Operation(
      summary = "List the Data storages of a dataset",
      description =
          "Lists every Data storage with its status, including one that is scheduled for"
              + " deletion at the next release.")
  public Page<DataSinkOutputDTO> listDataSinks(
      @PathVariable UUID dataSetId,
      @ParameterObject DataSinkSpec spec,
      @ParameterObject
          @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable) {
    return dataSinkAssembler.toOutput(dataSinkService.findAll(dataSetId, spec, pageable));
  }

  @GetMapping("/{dataSinkId}")
  @Operation(summary = "Get a Data storage by ID")
  @Problems(ProblemType.NOT_FOUND)
  public DataSinkOutputDTO getDataSink(
      @PathVariable UUID dataSetId, @PathVariable UUID dataSinkId) {
    return dataSinkAssembler.toOutput(dataSinkService.findOwned(dataSetId, dataSinkId));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Create a Data storage",
      description =
          "Creates the Data storage of one type without a Pipeline, optionally with its tables or"
              + " entity types. A second Data storage of the same type in the dataset answers 409,"
              + " also while the first one is scheduled for deletion.")
  @Problems({
    ProblemType.INVALID_INPUT,
    ProblemType.NOT_FOUND,
    ProblemType.DATASET_NOT_EDITABLE,
    ProblemType.SAGA_IN_FLIGHT,
    ProblemType.UNIQUE_CONSTRAINT_VIOLATION,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public ResponseEntity<DataSinkOutputDTO> createDataSink(
      @PathVariable UUID dataSetId, @Valid @RequestBody DataSinkInputDTO input) {
    DataSink created = dataSinkService.create(dataSetId, input);
    return ResponseEntity.created(Locations.ofCreated(created.getId()))
        .body(dataSinkAssembler.toOutput(created));
  }

  @PutMapping("/{dataSinkId}")
  @Operation(
      summary = "Replace a Data storage",
      description =
          "Replaces the configuration of the Data storage; the type cannot change. In the list of"
              + " tables, an entry with an id keeps that table, an entry without an id adds one,"
              + " and a table the list leaves out is removed: its Layers at once, the table itself"
              + " at once if it was never provisioned, otherwise with its data at the next release."
              + " Leave out tables scheduled for deletion. The name and Data structure version of"
              + " a provisioned table cannot change, and a table that a sink node selects cannot"
              + " be removed (409). Removing a provisioned table needs confirmDataLoss=true."
              + " An entity type cannot change or go.")
  @Problems({
    ProblemType.INVALID_INPUT,
    ProblemType.NOT_FOUND,
    ProblemType.DATASET_NOT_EDITABLE,
    ProblemType.SAGA_IN_FLIGHT,
    ProblemType.RESOURCE_IN_USE,
    ProblemType.UNIQUE_CONSTRAINT_VIOLATION,
    ProblemType.REMOVAL_NOT_CONFIRMED,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public DataSinkOutputDTO updateDataSink(
      @PathVariable UUID dataSetId,
      @PathVariable UUID dataSinkId,
      @Valid @RequestBody DataSinkInputDTO input,
      @Parameter(description = CONFIRM_DATA_LOSS_DESCRIPTION) @RequestParam(defaultValue = "false")
          boolean confirmDataLoss) {
    input.setConfirmDataLoss(confirmDataLoss);
    return dataSinkAssembler.toOutput(dataSinkService.update(dataSetId, dataSinkId, input));
  }

  @DeleteMapping("/{dataSinkId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Delete a Data storage",
      description =
          "A Data storage that a Pipeline links in its dataSinkIds answers 409 RESOURCE_IN_USE"
              + " and nothing changes; remove it from its Pipelines first. Its Layers and the APIs"
              + " it is the last backing storage of are removed at once. A storage that was never"
              + " provisioned is deleted at once; a provisioned storage is scheduled for deletion"
              + " and keeps its data until the next release removes it.")
  @Problems({
    ProblemType.NOT_FOUND,
    ProblemType.DATASET_NOT_EDITABLE,
    ProblemType.SAGA_IN_FLIGHT,
    ProblemType.RESOURCE_IN_USE,
    ProblemType.REMOVAL_NOT_CONFIRMED,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public void deleteDataSink(
      @PathVariable UUID dataSetId,
      @PathVariable UUID dataSinkId,
      @Parameter(description = CONFIRM_DATA_LOSS_DESCRIPTION) @RequestParam(defaultValue = "false")
          boolean confirmDataLoss) {
    dataSinkService.delete(dataSetId, dataSinkId, confirmDataLoss);
  }
}
