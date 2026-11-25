package de.civitascore.portal.model.output;

import de.civitascore.portal.model.output.summary.DataStructureVersionSummaryDTO;
import io.swagger.v3.oas.annotations.media.Schema;

/** The Data structure version of one API call of an HTTP/REST Data source. */
@Schema(description = "The Data structure version of one API call of an HTTP/REST Data source")
public record ApiCallDataStructureVersionDTO(
    @Schema(
            description = "Identifier of the API call in the connector",
            example = "5b0f2a4e-6a1d-4c39-9a51-1d1c33a0b0aa")
        String apiCallId,
    DataStructureVersionSummaryDTO dataStructureVersion) {}
