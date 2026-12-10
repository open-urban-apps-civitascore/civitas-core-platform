package de.civitascore.portal.controller;

import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.input.DataSinkTableInputDTO;
import de.civitascore.portal.model.output.DataSinkTableOutputDTO;
import de.civitascore.portal.model.output.assembler.DataSinkAssembler;
import de.civitascore.portal.problem.ProblemType;
import de.civitascore.portal.problem.Problems;
import de.civitascore.portal.service.DataSinkTableService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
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
 * REST controller for the tables of a Geospatial (POSTGIS) Data storage. A sink node selects a
 * table by its name and writes with the table's Data structure version.
 */
@RestController
@RequestMapping("/datasets/{dataSetId}/datasinks/{dataSinkId}/tables")
@RequiredArgsConstructor
@Tag(name = "DataSinks", description = "Data storages of a dataset, one per type")
public class DataSinkTableController {

  private final DataSinkTableService dataSinkTableService;
  private final DataSinkAssembler dataSinkAssembler;

  @GetMapping
  @Operation(
      summary = "List the tables of a Geospatial Data storage",
      description = "Lists every table with its status, sorted by name.")
  @Problems(ProblemType.NOT_FOUND)
  public List<DataSinkTableOutputDTO> listTables(
      @PathVariable UUID dataSetId, @PathVariable UUID dataSinkId) {
    List<DataSinkTable> tables = dataSinkTableService.findAll(dataSetId, dataSinkId);
    return tables.isEmpty()
        ? List.of()
        : dataSinkAssembler.toOutput(tables.getFirst().getDataSink(), tables);
  }

  @GetMapping("/{tableId}")
  @Operation(summary = "Get a table of a Geospatial Data storage")
  @Problems(ProblemType.NOT_FOUND)
  public DataSinkTableOutputDTO getTable(
      @PathVariable UUID dataSetId, @PathVariable UUID dataSinkId, @PathVariable UUID tableId) {
    return dataSinkAssembler.toOutput(
        dataSinkTableService.findOwned(dataSetId, dataSinkId, tableId));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Add a table to a Geospatial Data storage",
      description =
          "Adds a table with a name and a fixed Data structure version. Table names are unique in"
              + " the dataset, ignoring case, also against a table that is scheduled for deletion."
              + " Adding a table does not change any saved Pipeline.")
  @Problems({
    ProblemType.INVALID_INPUT,
    ProblemType.NOT_FOUND,
    ProblemType.DATASET_NOT_EDITABLE,
    ProblemType.SAGA_IN_FLIGHT,
    ProblemType.UNIQUE_CONSTRAINT_VIOLATION,
    ProblemType.RESOURCE_IN_USE,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public ResponseEntity<DataSinkTableOutputDTO> createTable(
      @PathVariable UUID dataSetId,
      @PathVariable UUID dataSinkId,
      @Valid @RequestBody DataSinkTableInputDTO input) {
    DataSinkTable created = dataSinkTableService.create(dataSetId, dataSinkId, input);
    return ResponseEntity.created(Locations.ofCreated(created.getId()))
        .body(dataSinkAssembler.toOutput(created));
  }

  @PutMapping("/{tableId}")
  @Operation(
      summary = "Replace a table of a Geospatial Data storage",
      description =
          "Changes the name or the Data structure version of a table that is not provisioned. On a"
              + " provisioned table a change answers 409 RESOURCE_IN_USE. A table that a sink node"
              + " selects cannot be renamed.")
  @Problems({
    ProblemType.INVALID_INPUT,
    ProblemType.NOT_FOUND,
    ProblemType.DATASET_NOT_EDITABLE,
    ProblemType.SAGA_IN_FLIGHT,
    ProblemType.UNIQUE_CONSTRAINT_VIOLATION,
    ProblemType.RESOURCE_IN_USE,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public DataSinkTableOutputDTO updateTable(
      @PathVariable UUID dataSetId,
      @PathVariable UUID dataSinkId,
      @PathVariable UUID tableId,
      @Valid @RequestBody DataSinkTableInputDTO input) {
    return dataSinkAssembler.toOutput(
        dataSinkTableService.update(dataSetId, dataSinkId, tableId, input));
  }

  @DeleteMapping("/{tableId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Delete a table of a Geospatial Data storage",
      description =
          "A table that a sink node selects answers 409 RESOURCE_IN_USE and nothing changes."
              + " Otherwise its Layers are deleted. A table that was never provisioned is deleted"
              + " at once; a provisioned table is scheduled for deletion and keeps its data until"
              + " the next release.")
  @Problems({
    ProblemType.NOT_FOUND,
    ProblemType.DATASET_NOT_EDITABLE,
    ProblemType.SAGA_IN_FLIGHT,
    ProblemType.RESOURCE_IN_USE,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public void deleteTable(
      @PathVariable UUID dataSetId, @PathVariable UUID dataSinkId, @PathVariable UUID tableId) {
    dataSinkTableService.delete(dataSetId, dataSinkId, tableId);
  }
}
