package de.civitascore.portal.controller;

import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.input.DataSinkEntityTypeInputDTO;
import de.civitascore.portal.model.output.DataSinkEntityTypeOutputDTO;
import de.civitascore.portal.model.output.assembler.DataSinkAssembler;
import de.civitascore.portal.problem.ProblemType;
import de.civitascore.portal.problem.Problems;
import de.civitascore.portal.service.DataSinkEntityTypeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for the entity types of an NGSI-LD Data storage. A sink node selects an entity
 * type and writes with its Data structure version.
 */
@RestController
@RequestMapping("/datasets/{dataSetId}/datasinks/{dataSinkId}/entity-types")
@RequiredArgsConstructor
@Tag(name = "DataSinks", description = "Data storages of a dataset, one per type")
public class DataSinkEntityTypeController {

  private final DataSinkEntityTypeService dataSinkEntityTypeService;
  private final DataSinkAssembler dataSinkAssembler;

  @GetMapping
  @Operation(
      summary = "List the entity types of an NGSI-LD Data storage",
      description = "Lists every entity type with its status, sorted by name.")
  @Problems(ProblemType.NOT_FOUND)
  public List<DataSinkEntityTypeOutputDTO> listEntityTypes(
      @PathVariable UUID dataSetId, @PathVariable UUID dataSinkId) {
    List<DataSinkEntityType> types = dataSinkEntityTypeService.findAll(dataSetId, dataSinkId);
    return types.isEmpty()
        ? List.of()
        : dataSinkAssembler.toEntityTypeOutput(types.getFirst().getDataSink(), types);
  }

  @GetMapping("/{entityTypeId}")
  @Operation(summary = "Get an entity type of an NGSI-LD Data storage")
  @Problems(ProblemType.NOT_FOUND)
  public DataSinkEntityTypeOutputDTO getEntityType(
      @PathVariable UUID dataSetId,
      @PathVariable UUID dataSinkId,
      @PathVariable UUID entityTypeId) {
    DataSinkEntityType type =
        dataSinkEntityTypeService.findOwned(dataSetId, dataSinkId, entityTypeId);
    return dataSinkAssembler.toEntityTypeOutput(type.getDataSink(), List.of(type)).getFirst();
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Add an entity type to an NGSI-LD Data storage",
      description =
          "Adds an entity type with a fixed Data structure version, also without a Pipeline. A"
              + " Data storage has each entity type once; a second one answers 409. A sink node"
              + " that selects an entity type the storage does not have yet adds it when its"
              + " Pipeline is saved.")
  @Problems({
    ProblemType.INVALID_INPUT,
    ProblemType.NOT_FOUND,
    ProblemType.DATASET_NOT_EDITABLE,
    ProblemType.SAGA_IN_FLIGHT,
    ProblemType.UNIQUE_CONSTRAINT_VIOLATION,
    ProblemType.RESOURCE_IN_USE,
    ProblemType.REGISTRY_UNAVAILABLE
  })
  public ResponseEntity<DataSinkEntityTypeOutputDTO> createEntityType(
      @PathVariable UUID dataSetId,
      @PathVariable UUID dataSinkId,
      @Valid @RequestBody DataSinkEntityTypeInputDTO input) {
    DataSinkEntityType created = dataSinkEntityTypeService.create(dataSetId, dataSinkId, input);
    return ResponseEntity.created(Locations.ofCreated(created.getId()))
        .body(
            dataSinkAssembler
                .toEntityTypeOutput(created.getDataSink(), List.of(created))
                .getFirst());
  }
}
