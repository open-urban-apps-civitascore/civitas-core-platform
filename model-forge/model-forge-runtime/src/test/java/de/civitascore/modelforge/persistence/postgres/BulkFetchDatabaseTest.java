package de.civitascore.modelforge.persistence.postgres;

import de.civitascore.modelforge.contract.VersionBump;
import de.civitascore.modelforge.urn.UrnParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reading many artifacts at once gives exactly what reading each one gives. The bulk query
 * re-expresses the version rule of {@code fetch} in SQL, so every case compares the two answers.
 */
class BulkFetchDatabaseTest extends AbstractRegistryDatabaseTest {

    private String stationV1;
    private String stationV2;
    private String stationLogical;
    private String readingPin;

    @BeforeEach
    void storeTwoArtifactsOneOfThemVersioned() {
        stationV1 = registry.storeElement(schema("stationId"), Set.of());
        stationV2 = registry.storeElement(schema("stationId2"), Set.of(), Set.of(), null, VersionBump.MINOR);
        stationLogical = UrnParser.logicalUrn(stationV1);
        readingPin = registry.storeElement(schema("temperature"), Set.of());
    }

    @Test
    @DisplayName("every URN form reads what fetch reads")
    void fetchAll_everyUrnForm_matchesFetch() {
        List<String> probes = List.of(
            stationV1,
            stationV2,
            stationLogical,
            stationLogical + ":latest",
            stationLogical + ":9.9.9",
            readingPin,
            UrnParser.logicalUrn(readingPin),
            "urn:core:platform:civitas:element:common:71ed2279-6ded-8ac5-9d4f-b1c26fdf5db5");

        Map<String, JsonNode> fetched = registry.fetchAll(probes);

        for (String urn : probes) {
            assertThat(fetched.get(urn))
                .as("bulk and single read for %s", urn)
                .isEqualTo(registry.fetch(urn).orElse(null));
        }
    }

    @Test
    @DisplayName("an unknown version or artifact has no entry")
    void fetchAll_unknownUrns_noEntry() {
        Map<String, JsonNode> fetched = registry.fetchAll(List.of(
            stationLogical + ":9.9.9",
            "urn:core:platform:civitas:element:common:71ed2279-6ded-8ac5-9d4f-b1c26fdf5db5"));

        assertThat(fetched).isEmpty();
    }

    @Test
    @DisplayName("an empty input reads nothing")
    void fetchAll_emptyInput_emptyResult() {
        assertThat(registry.fetchAll(List.of())).isEmpty();
    }

    private JsonNode schema(String property) {
        return mapper.readTree("""
            {
              "$schema": "https://json-schema.org/draft/2020-12/schema",
              "type": "object",
              "properties": { "%s": { "type": "number" } }
            }
            """.formatted(property));
    }
}
