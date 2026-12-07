package de.civitascore.modelforge.persistence.postgres;

import de.civitascore.modelforge.contract.VersionBump;
import de.civitascore.modelforge.urn.UrnParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Migration V5 on documents stored before it: the registry stores them directly, so no write path
 * keys them, and the script then runs as Flyway runs it.
 */
class ApiCallIdMigrationDatabaseTest extends AbstractRegistryDatabaseTest {

    private static final String SCRIPT = "/db/model-forge/migration/V5__identify_api_calls.sql";
    private static final String UUID_PATTERN = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$";

    @Test
    @DisplayName("API calls get ids, and source nodes name the call by id, or name none when the name matches none")
    void apiCallsGetIdsAndSourceNodesNameThemById() throws IOException {
        String source = UrnParser.logicalUrn(registry.storeDataSource(urns.urn("datasource", UUID.randomUUID()),
            mapper.readTree("""
                {"connectionType": "http", "apiCalls": [
                  {"name": "Forecast", "path": "/forecast"},
                  {"name": "Archive", "path": "/archive"}]}
                """), VersionBump.PATCH));
        String pipeline = UrnParser.logicalUrn(registry.storePipeline(urns.urn("pipeline", UUID.randomUUID()),
            mapper.readTree("""
                {"nodes": [
                  {"id": "archive", "kind": "source", "sourceRef": "%1$s:latest", "apiCallName": "Archive"},
                  {"id": "gone", "kind": "source", "sourceRef": "%1$s:1.0.0", "apiCallName": "Stations"},
                  {"id": "sink", "kind": "sink", "sinkRef": "%1$s"}],
                 "edges": []}
                """.formatted(source)), VersionBump.PATCH));
        String hashBefore = hashOf(pipeline);

        migrate();

        JsonNode calls = stored(source).path("apiCalls");
        assertThat(calls.path(0).path("id").asText()).matches(UUID_PATTERN);
        assertThat(calls.path(1).path("id").asText()).matches(UUID_PATTERN).isNotEqualTo(calls.path(0).path("id").asText());
        JsonNode nodes = stored(pipeline).path("nodes");
        assertThat(nodes.path(0).path("apiCallId").asText()).isEqualTo(calls.path(1).path("id").asText());
        assertThat(nodes.path(0).has("apiCallName")).isFalse();
        assertThat(nodes.path(1).has("apiCallName")).isFalse();
        assertThat(nodes.path(1).has("apiCallId")).isFalse();
        assertThat(nodes.path(2).path("sinkRef").asText()).isEqualTo(source);
        assertThat(hashOf(pipeline)).isNotEqualTo(hashBefore);
    }

    @Test
    @DisplayName("A second run changes nothing")
    void aSecondRunChangesNothing() throws IOException {
        registry.storeDataSource(urns.urn("datasource", UUID.randomUUID()), mapper.readTree("""
            {"connectionType": "http", "apiCalls": [{"name": "Forecast", "path": "/forecast"}]}
            """), VersionBump.PATCH);
        migrate();
        var before = snapshot();

        migrate();

        assertThat(snapshot()).isEqualTo(before);
    }

    private void migrate() throws IOException {
        try (InputStream script = getClass().getResourceAsStream(SCRIPT)) {
            new JdbcTemplate(dataSource).execute(new String(script.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private JsonNode stored(String logicalUrn) {
        return mapper.readTree(storedContent(logicalUrn, "1.0.0"));
    }

    private String hashOf(String logicalUrn) {
        return jdbc.sql("""
                select r.content_hash
                  from model_forge.artifact_representation r
                  join model_forge.artifact_version v on v.id = r.version_id
                  join model_forge.artifact a on a.id = v.artifact_id
                 where a.logical_urn = :urn and r.generation = 'stored'
                """)
            .param("urn", logicalUrn)
            .query(String.class)
            .single();
    }
}
