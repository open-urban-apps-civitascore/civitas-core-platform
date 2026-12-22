package de.civitascore.modelforge.persistence.postgres;

import de.civitascore.modelforge.application.ElementCommandService;
import de.civitascore.modelforge.application.ElementQueryService;
import de.civitascore.modelforge.application.EmbeddedModelForgeOperations;
import de.civitascore.modelforge.application.ReferenceExistenceValidator;
import de.civitascore.modelforge.application.SchemaImportService;
import de.civitascore.modelforge.application.SmartDataModelsService;
import de.civitascore.modelforge.application.ViewService;
import de.civitascore.modelforge.application.XRepositoryService;
import de.civitascore.modelforge.contract.ArtifactId;
import de.civitascore.modelforge.contract.ArtifactKind;
import de.civitascore.modelforge.contract.CreateArtifactCommand;
import de.civitascore.modelforge.contract.DependencyQuery;
import de.civitascore.modelforge.contract.Diagnostic;
import de.civitascore.modelforge.contract.ImportSchemaCommand;
import de.civitascore.modelforge.contract.OverwriteVersionCommand;
import de.civitascore.modelforge.contract.SaveArtifactCommand;
import de.civitascore.modelforge.contract.ValidationFailedException;
import de.civitascore.modelforge.contract.VersionBump;
import de.civitascore.modelforge.core.port.RemoteSchemaRepository;
import de.civitascore.modelforge.facade.ModelForge;
import de.civitascore.modelforge.graph.DependencyGraphService;
import de.civitascore.modelforge.graph.SchemaRefExtractor;
import de.civitascore.modelforge.urn.UrnParser;
import de.civitascore.modelforge.validation.CoreSchemaValidator;
import de.civitascore.modelforge.validation.ModelValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;

/**
 * The API calls of a DataSource as keyed parts: Model Forge keys them, refuses a Pipeline that names
 * one that does not exist, and detaches a Pipeline's reference to one that a save removes.
 */
class PartReferencesDatabaseTest extends AbstractRegistryDatabaseTest {

    private ModelForge modelForge;
    private String element;

    @BeforeEach
    void wireTheFacade() {
        var graph = new DependencyGraphService(registry);
        var refExtractor = new SchemaRefExtractor();
        var validator = new ModelValidator();
        var coreSchemaValidator = new CoreSchemaValidator(mapper);
        var references = new ReferenceExistenceValidator(registry, refExtractor);
        var artifacts = new ElementCommandService(registry, graph, refExtractor, validator);
        modelForge = new EmbeddedModelForgeOperations(
            new SchemaImportService(validator, mapper, registry, urns, refExtractor, graph, references,
                mock(RemoteSchemaRepository.class), coreSchemaValidator, artifacts),
            new ElementQueryService(registry),
            artifacts,
            mock(ViewService.class),
            validator,
            coreSchemaValidator,
            references,
            graph,
            registry,
            mock(SmartDataModelsService.class),
            mock(XRepositoryService.class),
            urns);
    }

    @Test
    @DisplayName("Every API call without an id gets one, and a save that drops the ids keeps them by name")
    void apiCallsGetIdsThatSurviveASaveWithoutThem() {
        String source = createSource(calls("Forecast", "Archive"));
        List<String> ids = apiCallIds(source);

        modelForge.overwriteVersion(new OverwriteVersionCommand(
            new ArtifactId(source), ArtifactKind.DATA_SOURCE, httpSource(calls("Archive", "Forecast", "Stations")), null));

        assertThat(ids).hasSize(2).doesNotContainNull().doesNotHaveDuplicates();
        List<String> after = apiCallIds(source);
        assertThat(after.subList(0, 2)).containsExactly(ids.get(1), ids.get(0));
        assertThat(after.get(2)).isNotNull().isNotIn(ids);
    }

    @Test
    @DisplayName("Renaming an API call keeps its id, and the Pipeline keeps naming it")
    void renamingAnApiCallKeepsItsPipelineReference() {
        String source = createSource(calls("Forecast"));
        String id = apiCallIds(source).getFirst();
        String pipeline = createPipeline(source, id);

        modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(source), ArtifactKind.DATA_SOURCE,
            httpSource(call(id, "Forecast v2")), null));

        assertThat(apiCallIds(source)).containsExactly(id);
        JsonNode node = mapper.readTree(storedContent(UrnParser.logicalUrn(pipeline), "1.0.0")).path("nodes").path(0);
        assertThat(node.path("apiCallId").asText()).isEqualTo(id);
    }

    @Test
    @DisplayName("A new API call with the name of a removed one gets a new id when the save names the other ids")
    void newApiCallWithTheNameOfARemovedOneGetsANewId() {
        String source = createSource(calls("Forecast", "Archive"));
        List<String> ids = apiCallIds(source);
        String pipeline = createPipeline(source, ids.get(0));

        modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(source), ArtifactKind.DATA_SOURCE,
            httpSource(call(ids.get(1), "Archive") + "," + calls("Forecast")), null));

        List<String> after = apiCallIds(source);
        assertThat(after.get(0)).isEqualTo(ids.get(1));
        assertThat(after.get(1)).isNotIn(ids);
        JsonNode node = mapper.readTree(storedContent(UrnParser.logicalUrn(pipeline), "1.0.0")).path("nodes").path(0);
        assertThat(node.has("apiCallId")).isFalse();
    }

    @Test
    @DisplayName("The Data Structure of an API call is a dependency of the DataSource")
    void dataStructureOfAnApiCallIsADependency() {
        String structure = modelForge.importSchema(new ImportSchemaCommand(mapper.readTree("""
            {"title": "Station", "$ref": "#/$defs/Station", "$defs": {"Station": {"type": "object"}}}
            """), VersionBump.MAJOR, null, false, null, UUID.randomUUID())).rootArtifactId().value();
        String source = createSource(
            "{\"name\": \"Stations\", \"path\": \"/stations\", \"element\": \"" + structure + "\"}");

        assertThat(modelForge.dependencies(new DependencyQuery(new ArtifactId(source))).edges())
            .extracting(edge -> edge.target().value())
            .contains(structure);
    }

    @Test
    @DisplayName("An API call id that the stored DataSource does not have, or that two calls share, is refused")
    void unknownAndDuplicateApiCallIdsAreRefused() {
        String source = createSource(calls("Forecast"));
        String id = apiCallIds(source).getFirst();

        assertThatThrownBy(() -> modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(source),
                ArtifactKind.DATA_SOURCE, httpSource(call(UUID.randomUUID().toString(), "Forecast")), null)))
            .isInstanceOf(ValidationFailedException.class);
        assertThatThrownBy(() -> modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(source),
                ArtifactKind.DATA_SOURCE, httpSource(call(id, "Forecast") + "," + call(id, "Archive")), null)))
            .isInstanceOf(ValidationFailedException.class);
        assertThat(apiCallIds(source)).containsExactly(id);
    }

    @Test
    @DisplayName("An API call id that is not a text is refused, so it cannot detach a Pipeline")
    void nonTextApiCallIdIsRefused() {
        String source = createSource(calls("Forecast"));
        String id = apiCallIds(source).getFirst();

        assertThatThrownBy(() -> modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(source),
                ArtifactKind.DATA_SOURCE, httpSource("{\"id\": 17, \"name\": \"Forecast v2\", \"path\": \"/forecast\"}"),
                null)))
            .isInstanceOf(ValidationFailedException.class);
        assertThat(apiCallIds(source)).containsExactly(id);
    }

    @Test
    @DisplayName("A Pipeline that names an API call its DataSource does not have is refused")
    void pipelineNamingAnUnknownApiCallIsRefused() {
        String source = createSource(calls("Forecast"));

        assertThatThrownBy(() -> createPipeline(source, UUID.randomUUID().toString()))
            .isInstanceOf(ValidationFailedException.class);
        assertThat(createPipeline(source, apiCallIds(source).getFirst())).isNotBlank();
    }

    @Test
    @DisplayName("Removing an API call detaches it from the Pipeline in place and keeps every other reference")
    void removingAnApiCallDetachesItFromThePipeline() {
        String source = createSource(calls("Forecast", "Archive"));
        List<String> ids = apiCallIds(source);
        String pipeline = modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.PIPELINE, "Flow",
            mapper.readTree("""
                {"nodes": [
                  {"id": "forecast", "kind": "source", "sourceRef": "%1$s", "apiCallId": "%2$s"},
                  {"id": "archive", "kind": "source", "sourceRef": "%1$s", "apiCallId": "%3$s"}],
                 "edges": []}
                """.formatted(latest(source), ids.get(0), ids.get(1))))).artifactId().value();

        modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(source), ArtifactKind.DATA_SOURCE,
            httpSource(call(ids.get(0), "Forecast")), null));

        String logical = UrnParser.logicalUrn(pipeline);
        assertThat(versionsOf(logical)).containsExactly("1.0.0");
        JsonNode nodes = mapper.readTree(storedContent(logical, "1.0.0")).path("nodes");
        assertThat(nodes.path(0).path("apiCallId").asText()).isEqualTo(ids.get(0));
        assertThat(nodes.path(1).has("apiCallId")).isFalse();
        assertThat(nodes.path(1).path("sourceRef").asText()).isEqualTo(latest(source));
    }

    @Test
    @DisplayName("Overwriting a version that is not the current one detaches nothing")
    void overwritingAnOlderVersionDetachesNothing() {
        String source = createSource(calls("Forecast", "Archive"));
        List<String> ids = apiCallIds(source);
        modelForge.saveArtifact(new SaveArtifactCommand(new ArtifactId(UrnParser.logicalUrn(source)),
            ArtifactKind.DATA_SOURCE, httpSource(calls("Forecast", "Archive")), VersionBump.MINOR, null));
        String pipeline = createPipeline(source, ids.get(1));

        modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(source), ArtifactKind.DATA_SOURCE,
            httpSource(call(ids.get(0), "Forecast")), null));

        JsonNode node = mapper.readTree(storedContent(UrnParser.logicalUrn(pipeline), "1.0.0")).path("nodes").path(0);
        assertThat(node.path("apiCallId").asText()).isEqualTo(ids.get(1));
    }

    @Test
    @DisplayName("Reports a source node that names no API call of a DataSource with API calls, and only that one")
    void sourceNodeWithoutAnApiCallIsReported() {
        String http = createSource(calls("Forecast"));
        String mqtt = modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.DATA_SOURCE, "Sensors",
            mapper.readTree("""
                {"connectionType": "mqtt", "urls": ["tcp://broker:1883"], "topics": ["sensors/#"]}
                """))).artifactId().value();
        String pipeline = modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.PIPELINE, "Flow",
            mapper.readTree("""
                {"nodes": [
                  {"id": "named", "kind": "source", "sourceRef": "%1$s", "apiCallId": "%2$s"},
                  {"id": "unnamed", "kind": "source", "sourceRef": "%1$s"},
                  {"id": "mqtt", "kind": "source", "sourceRef": "%3$s"}],
                 "edges": []}
                """.formatted(latest(http), apiCallIds(http).getFirst(), latest(mqtt))))).artifactId().value();

        List<Diagnostic> unnamed = modelForge.unnamedParts(new ArtifactId(pipeline));

        assertThat(unnamed).extracting(Diagnostic::code, Diagnostic::path)
            .containsExactly(tuple("part-reference-missing", "/nodes/1/apiCallId"));
        assertThat(unnamed.getFirst().message()).contains("'unnamed'");
    }

    @Test
    @DisplayName("Reports the source node whose API call was removed")
    void sourceNodeOfARemovedApiCallIsReported() {
        String source = createSource(calls("Forecast", "Archive"));
        List<String> ids = apiCallIds(source);
        String pipeline = createPipeline(source, ids.get(1));
        assertThat(modelForge.unnamedParts(new ArtifactId(pipeline))).isEmpty();

        modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(source), ArtifactKind.DATA_SOURCE,
            httpSource(call(ids.get(0), "Forecast")), null));

        assertThat(modelForge.unnamedParts(new ArtifactId(pipeline)))
            .extracting(Diagnostic::path).containsExactly("/nodes/0/apiCallId");
    }

    @Test
    @DisplayName("Removing a table that a sink node names is refused, and the storage keeps it")
    void removingATableThatASinkNodeNamesIsRefused() {
        String storage = createStorage(tables("roads", "parks"));
        List<String> ids = tableIds(storage);
        createSinkPipeline(storage, ids.get(0));

        assertThatThrownBy(() -> modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(storage),
                ArtifactKind.DATA_SINK, postgisStorage(table(ids.get(1), "parks")), null)))
            .isInstanceOfSatisfying(ValidationFailedException.class, error ->
                assertThat(error.diagnostics()).extracting(Diagnostic::code).containsExactly("part-in-use"));
        assertThat(tableIds(storage)).containsExactly(ids.get(0), ids.get(1));
    }

    @Test
    @DisplayName("Removing an unused table and renaming a named one keep the sink node's reference")
    void removingAnUnusedTableAndRenamingANamedOneSucceed() {
        String storage = createStorage(tables("roads", "parks"));
        List<String> ids = tableIds(storage);
        String pipeline = createSinkPipeline(storage, ids.get(0));

        modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(storage), ArtifactKind.DATA_SINK,
            postgisStorage(table(ids.get(0), "streets")), null));

        assertThat(tableIds(storage)).containsExactly(ids.get(0));
        JsonNode node = mapper.readTree(storedContent(UrnParser.logicalUrn(pipeline), "1.0.0")).path("nodes").path(0);
        assertThat(node.path("tableId").asText()).isEqualTo(ids.get(0));
    }

    @Test
    @DisplayName("A new table keeps the key its owner assigns")
    void newTableKeepsTheKeyItsOwnerAssigns() {
        String storage = createStorage(tables("roads"));
        String roads = tableIds(storage).getFirst();
        String assigned = UUID.randomUUID().toString();

        modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(storage), ArtifactKind.DATA_SINK,
            postgisStorage(table(roads, "roads") + "," + table(assigned, "parks")), null));

        assertThat(tableIds(storage)).containsExactly(roads, assigned);
    }

    @Test
    @DisplayName("A sink node that names a table its storage does not have is refused")
    void sinkNodeNamingAnUnknownTableIsRefused() {
        String storage = createStorage(tables("roads"));

        assertThatThrownBy(() -> createSinkPipeline(storage, UUID.randomUUID().toString()))
            .isInstanceOf(ValidationFailedException.class);
    }

    @Test
    @DisplayName("Removing an entity type that a sink node names is refused, and a node names it by its id")
    void removingAnEntityTypeThatASinkNodeNamesIsRefused() {
        String storage = modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.DATA_SINK, "Context",
            ngsiLdStorage("{\"entityType\": \"WeatherObserved\", \"element\": \"" + element() + "\"}")))
            .artifactId().value();
        String id = mapper.readTree(storedContent(UrnParser.logicalUrn(storage), "1.0.0"))
            .path("entityTypes").path(0).path("id").asText();
        modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.PIPELINE, "Flow", mapper.readTree("""
            {"nodes": [{"id": "n1", "kind": "sink", "sinkRef": "%s", "entityTypeId": "%s"}], "edges": []}
            """.formatted(latest(storage), id))));

        assertThatThrownBy(() -> modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(storage),
                ArtifactKind.DATA_SINK, ngsiLdStorage(""), null)))
            .isInstanceOfSatisfying(ValidationFailedException.class, error ->
                assertThat(error.diagnostics()).extracting(Diagnostic::code).containsExactly("part-in-use"));
        assertThatThrownBy(() -> modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.PIPELINE, "Flow",
                mapper.readTree("""
                    {"nodes": [{"id": "n1", "kind": "sink", "sinkRef": "%s", "entityTypeId": "%s"}], "edges": []}
                    """.formatted(latest(storage), UUID.randomUUID())))))
            .isInstanceOf(ValidationFailedException.class);
    }

    private JsonNode ngsiLdStorage(String entityTypes) {
        return mapper.readTree("""
            {"connectionType": "ngsi_ld", "entityTypes": [%s]}
            """.formatted(entityTypes));
    }

    private String createSource(String calls) {
        return modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.DATA_SOURCE, "Weather",
            httpSource(calls))).artifactId().value();
    }

    private String createPipeline(String source, String apiCallId) {
        return modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.PIPELINE, "Flow",
            mapper.readTree("""
                {"nodes": [{"id": "n1", "kind": "source", "sourceRef": "%s", "apiCallId": "%s"}], "edges": []}
                """.formatted(latest(source), apiCallId)))).artifactId().value();
    }

    private JsonNode httpSource(String calls) {
        return mapper.readTree("""
            {"connectionType": "http", "baseUrl": "https://api.example.org", "apiCalls": [%s]}
            """.formatted(calls));
    }

    private static String calls(String... names) {
        return String.join(",", java.util.Arrays.stream(names)
            .map(name -> "{\"name\": \"" + name + "\", \"path\": \"/" + name.toLowerCase() + "\"}")
            .toList());
    }

    private static String call(String id, String name) {
        return "{\"id\": \"" + id + "\", \"name\": \"" + name + "\", \"path\": \"/" + name.toLowerCase() + "\"}";
    }

    private List<String> apiCallIds(String source) {
        String logical = UrnParser.logicalUrn(source);
        JsonNode calls = mapper.readTree(storedContent(logical, "1.0.0")).path("apiCalls");
        return java.util.stream.StreamSupport.stream(calls.spliterator(), false)
            .map(call -> call.path("id").asText(null))
            .toList();
    }

    private String createStorage(String tables) {
        return modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.DATA_SINK, "Geodata",
            postgisStorage(tables))).artifactId().value();
    }

    private String createSinkPipeline(String storage, String tableId) {
        return modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.PIPELINE, "Flow",
            mapper.readTree("""
                {"nodes": [{"id": "n1", "kind": "sink", "sinkRef": "%s", "tableId": "%s"}], "edges": []}
                """.formatted(latest(storage), tableId)))).artifactId().value();
    }

    private JsonNode postgisStorage(String tables) {
        return mapper.readTree("""
            {"connectionType": "postgis", "tables": [%s]}
            """.formatted(tables));
    }

    private String tables(String... names) {
        return String.join(",", java.util.Arrays.stream(names)
            .map(name -> "{\"name\": \"" + name + "\", \"element\": \"" + element() + "\"}")
            .toList());
    }

    private String table(String id, String name) {
        return "{\"id\": \"" + id + "\", \"name\": \"" + name + "\", \"element\": \"" + element() + "\"}";
    }

    /** A Data structure version the tables of a storage can name. */
    private String element() {
        if (element == null) {
            element = modelForge.importSchema(new ImportSchemaCommand(mapper.readTree("""
                {"title": "Road", "$ref": "#/$defs/Road", "$defs": {"Road": {"type": "object"}}}
                """), VersionBump.MAJOR, null, false, null, UUID.randomUUID())).rootArtifactId().value();
        }
        return element;
    }

    private List<String> tableIds(String storage) {
        JsonNode tables = mapper.readTree(storedContent(UrnParser.logicalUrn(storage), "1.0.0")).path("tables");
        return java.util.stream.StreamSupport.stream(tables.spliterator(), false)
            .map(table -> table.path("id").asText(null))
            .toList();
    }

    private static String latest(String pin) {
        return UrnParser.logicalUrn(pin) + ":latest";
    }
}
