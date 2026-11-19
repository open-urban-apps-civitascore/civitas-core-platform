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
import de.civitascore.modelforge.contract.CopyVersionCommand;
import de.civitascore.modelforge.contract.CreateArtifactCommand;
import de.civitascore.modelforge.contract.DependencyQuery;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * Overwriting a stored version through the facade: the number, the version row and every
 * Reference to it stay, while its content and its own References are replaced.
 */
class VersionOverwriteDatabaseTest extends AbstractRegistryDatabaseTest {

    private static final String STATION = "{\"type\": \"object\", \"properties\": {\"id\": {\"type\": \"string\"}}}";
    private static final String STATION_RENAMED = "{\"type\": \"object\", \"properties\": {\"code\": {\"type\": \"string\"}}}";
    private static final String LIBRARY =
        "{\"title\": \"Weather\", \"$ref\": \"#/$defs/Station\", \"$defs\": {\"Station\": " + STATION + "}}";
    private static final String SENSOR = "{\"type\": \"object\", \"properties\": {\"value\": {\"type\": \"number\"}}}";
    private static final String SENSOR_RENAMED = "{\"type\": \"object\", \"properties\": {\"reading\": {\"type\": \"number\"}}}";
    private static final String SENSOR_RETYPED = "{\"type\": \"object\", \"properties\": {\"reading\": {\"type\": \"string\"}}}";

    private final UUID dataStructureId = UUID.randomUUID();

    private ModelForge modelForge;
    private DependencyGraphService graph;

    @BeforeEach
    void wireTheFacade() {
        graph = new DependencyGraphService(registry);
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
    @DisplayName("An overwrite replaces content and References and keeps the version row and its number")
    void overwriteReplacesContentAndReferencesKeepingTheVersion() {
        String source = structure(UUID.randomUUID());
        String target = structure(UUID.randomUUID());
        String pin = createMapping(source, source);
        String logical = UrnParser.logicalUrn(pin);
        Object versionId = versionRow(logical).get("id");
        insertGeneratedRepresentation(versionId);

        String overwritten = modelForge.overwriteVersion(new OverwriteVersionCommand(
            new ArtifactId(pin), ArtifactKind.MAPPING, mapping(source, target), null)).artifactId().value();

        assertThat(overwritten).isEqualTo(pin);
        assertThat(versionsOf(logical)).containsExactly("1.0.0");
        assertThat(versionRow(logical).get("id")).isEqualTo(versionId);
        assertThat(storedContent(logical, "1.0.0")).contains(target);
        assertThat(registry.referencesByType(pin).get("mapping-target")).containsExactly(target);
        assertThat(generatedRepresentations(versionId))
            .as("a projection of the replaced content must not survive it")
            .isZero();
        assertThat(graph.getDependencies(pin)).contains(target);
    }

    @Test
    @DisplayName("A Reference that pins the overwritten version stays linked to it")
    void referencesToAnOverwrittenVersionStayLinked() {
        String sink = createFrostSink("Store");
        String pipeline = modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.PIPELINE, "Flow",
            mapper.readTree("""
                {"nodes": [{"id": "n1", "kind": "sink", "sinkRef": "%s"}], "edges": []}
                """.formatted(sink)))).artifactId().value();
        UUID linkedBefore = sinkTargetVersionOf(pipeline);

        modelForge.overwriteVersion(new OverwriteVersionCommand(
            new ArtifactId(sink), ArtifactKind.DATA_SINK, frostSink("Archive"), null));

        assertThat(sinkTargetVersionOf(pipeline)).isNotNull().isEqualTo(linkedBefore);
        assertThat(modelForge.deletionBlockers(new ArtifactId(UrnParser.logicalUrn(sink))))
            .containsExactly(UrnParser.logicalUrn(pipeline));
    }

    @Test
    @DisplayName("Identical content writes nothing, and a version the registry does not hold is refused")
    void identicalOverwriteWritesNothingAndAnUnheldVersionIsRefused() {
        String sink = createFrostSink("Store");
        var before = snapshot();

        modelForge.overwriteVersion(new OverwriteVersionCommand(
            new ArtifactId(sink), ArtifactKind.DATA_SINK, frostSink("Store"), null));

        assertThat(snapshot()).isEqualTo(before);
        assertThatThrownBy(() -> modelForge.overwriteVersion(new OverwriteVersionCommand(
            new ArtifactId(UrnParser.withVersion(UrnParser.logicalUrn(sink), "2.0.0")), ArtifactKind.DATA_SINK,
            frostSink("Archive"), null)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @DisplayName("Overwriting an older version keeps the current version and the artifact's name")
    void overwriteOfAnOlderVersionKeepsCurrentAndName() {
        String logical = UrnParser.logicalUrn(createFrostSink("Store"));
        registry.storeDataSink(logical, stamped(logical, frostSink("Archive")), VersionBump.MAJOR);

        modelForge.overwriteVersion(new OverwriteVersionCommand(
            new ArtifactId(UrnParser.withVersion(logical, "1.0.0")), ArtifactKind.DATA_SINK, frostSink("Draft"), null));

        assertThat(registry.resolveReference(logical)).contains(UrnParser.withVersion(logical, "2.0.0"));
        assertThat(registry.displayNames(List.of(logical))).containsEntry(logical, "Archive");
        assertThat(storedContent(logical, "1.0.0")).contains("Draft");
    }

    @Test
    @DisplayName("Overwriting the current version under a new title renames the artifact")
    void overwriteOfTheCurrentVersionRenamesTheArtifact() {
        String sink = createFrostSink("Store");
        String logical = UrnParser.logicalUrn(sink);

        modelForge.overwriteVersion(new OverwriteVersionCommand(
            new ArtifactId(sink), ArtifactKind.DATA_SINK, frostSink("Archive"), null));

        assertThat(registry.displayNames(List.of(logical))).containsEntry(logical, "Archive");
    }

    @Test
    @DisplayName("Unlinking a member keeps the Data Set manifest at one version")
    void unlinkKeepsTheManifestAtOneVersion() {
        String dataSet = createDataSet("Weather");
        String sink = createFrostSink("Store");
        modelForge.linkToDataSet(new ArtifactId(dataSet), new ArtifactId(sink));

        modelForge.unlinkFromDataSet(new ArtifactId(dataSet), new ArtifactId(sink));

        String manifest = UrnParser.logicalUrn(dataSet);
        assertThat(versionsOf(manifest)).containsExactly("1.0.0");
        assertThat(registry.dataSetMemberships(sink)).isEmpty();
    }

    @Test
    @DisplayName("Two concurrent links into one Data Set keep both members")
    void concurrentManifestLinksKeepBothMembers() throws Exception {
        String dataSet = createDataSet("Weather");
        String first = createFrostSink("First");
        String second = createFrostSink("Second");
        var firstLinked = new CountDownLatch(1);
        var release = new CountDownLatch(1);

        // The common pool may have a single worker, which the blocked first link would hold.
        try (ExecutorService links = Executors.newFixedThreadPool(2)) {
            CompletableFuture<Void> firstLink = CompletableFuture.runAsync(() -> registry.inTransaction(() -> {
                modelForge.linkToDataSet(new ArtifactId(dataSet), new ArtifactId(first));
                firstLinked.countDown();
                await(release);
                return null;
            }), links);
            await(firstLinked);
            CompletableFuture<Void> secondLink = CompletableFuture.runAsync(
                () -> modelForge.linkToDataSet(new ArtifactId(dataSet), new ArtifactId(second)), links);
            awaitAdvisoryLockWaiter();
            release.countDown();
            firstLink.get(30, TimeUnit.SECONDS);
            secondLink.get(30, TimeUnit.SECONDS);
        }

        String manifest = UrnParser.logicalUrn(dataSet);
        assertThat(versionsOf(manifest)).containsExactly("1.0.0");
        assertThat(registry.dataSetMemberships(first)).containsExactly(manifest);
        assertThat(registry.dataSetMemberships(second)).containsExactly(manifest);
    }

    @Test
    @DisplayName("An unlink that waits for a concurrent link keeps the member that link added")
    void unlinkDuringAConcurrentLinkKeepsTheLinkedMember() throws Exception {
        String dataSet = createDataSet("Weather");
        String linked = createFrostSink("Linked");
        String unlinked = createFrostSink("Unlinked");
        modelForge.linkToDataSet(new ArtifactId(dataSet), new ArtifactId(unlinked));
        var linkWritten = new CountDownLatch(1);
        var release = new CountDownLatch(1);

        // The common pool may have a single worker, which the blocked link would hold.
        try (ExecutorService writes = Executors.newFixedThreadPool(2)) {
            CompletableFuture<Void> link = CompletableFuture.runAsync(() -> registry.inTransaction(() -> {
                modelForge.linkToDataSet(new ArtifactId(dataSet), new ArtifactId(linked));
                linkWritten.countDown();
                await(release);
                return null;
            }), writes);
            await(linkWritten);
            CompletableFuture<Void> unlink = CompletableFuture.runAsync(
                () -> modelForge.unlinkFromDataSet(new ArtifactId(dataSet), new ArtifactId(unlinked)), writes);
            awaitAdvisoryLockWaiter();
            release.countDown();
            link.get(30, TimeUnit.SECONDS);
            unlink.get(30, TimeUnit.SECONDS);
        }

        String manifest = UrnParser.logicalUrn(dataSet);
        assertThat(registry.dataSetMemberships(linked)).containsExactly(manifest);
        assertThat(registry.dataSetMemberships(unlinked)).isEmpty();
    }

    @Test
    @DisplayName("An XSD Element is refused by the overwrite, with XSD content and with JSON Schema content")
    void overwriteRefusesAnXsdElement() {
        String xsd = registry.storeXsdElement(urns.mintElement(), """
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:example:reading"/>
            """);
        var before = snapshot();

        assertThatThrownBy(() -> modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(xsd),
            ArtifactKind.ELEMENT, mapper.getNodeFactory().textNode("""
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:example:other"/>
                """), null)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(xsd),
            ArtifactKind.ELEMENT, mapper.readTree(STATION), null)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @DisplayName("An import overwrite keeps the grouping version, and members another version holds stay")
    void importOverwriteKeepsGroupingVersionAndLeavesSharedMembersAlone() {
        String first = library(null, "Station", STATION, "Sensor", SENSOR);
        String structure = UrnParser.logicalUrn(first);
        String second = modelForge.copyVersion(new CopyVersionCommand(new ArtifactId(first))).artifactId().value();
        String sensor = UrnParser.logicalUrn(urns.member(dataStructureId, "Sensor"));
        String sensorInFirst = memberPin(structure, "1.0.0", sensor);
        library(UrnParser.versionFromUrn(second), "Station", STATION, "Sensor", SENSOR_RENAMED);
        List<String> sensorVersions = versionsOf(sensor);

        String overwritten = library("1.0.0", "Station", STATION_RENAMED, "Sensor", SENSOR);

        assertThat(overwritten).isEqualTo(first);
        assertThat(versionsOf(structure)).containsExactly("1.0.0", "2.0.0");
        assertThat(memberPin(structure, "1.0.0", sensor))
            .as("an unchanged member keeps the pin this version held, though a newer one exists")
            .isEqualTo(sensorInFirst);
        assertThat(versionsOf(sensor)).isEqualTo(sensorVersions);
        String station = UrnParser.logicalUrn(urns.member(dataStructureId, "Station"));
        assertThat(registry.fetch(memberPin(structure, "2.0.0", station)).orElseThrow().toString())
            .as("the other grouping version keeps its member content")
            .contains("\"id\"")
            .doesNotContain("\"code\"");
    }

    @Test
    @DisplayName("A member version an overwrite drops is deleted, and one another grouping version holds stays")
    void importOverwriteLeavesNoMemberVersionWithoutAnOwner() {
        String first = library(null, "Station", STATION, "Sensor", SENSOR);
        String structure = UrnParser.logicalUrn(first);
        String draft = modelForge.copyVersion(new CopyVersionCommand(new ArtifactId(first))).artifactId().value();
        String sensor = UrnParser.logicalUrn(urns.member(dataStructureId, "Sensor"));
        String station = UrnParser.logicalUrn(urns.member(dataStructureId, "Station"));
        String sensorInFirst = memberPin(structure, "1.0.0", sensor);
        library(UrnParser.versionFromUrn(draft), "Station", STATION, "Sensor", SENSOR_RENAMED);
        library(UrnParser.versionFromUrn(draft), "Station", STATION, "Sensor", SENSOR_RETYPED);

        modelForge.deleteVersion(new ArtifactId(draft));

        assertThat(versionsOf(structure)).containsExactly("1.0.0");
        for (String member : List.of(station, sensor)) {
            for (String version : versionsOf(member)) {
                String pin = UrnParser.withVersion(member, version);
                assertThat(registry.versionOwners(List.of(pin))).as("owners of %s", pin).isNotEmpty();
            }
        }
        assertThat(versionsOf(sensor)).containsExactly(UrnParser.versionFromUrn(sensorInFirst));
    }

    @Test
    @DisplayName("An import overwrite refuses a document with a shape of its own, with or without a Data Structure id")
    void importOverwriteRefusesADocumentWithAShapeOfItsOwn() {
        library(null, "Station", STATION);
        var before = snapshot();
        JsonNode rooted = mapper.readTree("""
            {"title": "Weather", "type": "object", "properties": {"station": {"$ref": "#/$defs/Station"}},
             "$defs": {"Station": %s}}
            """.formatted(STATION));
        JsonNode inlineUnderStructureId = mapper.readTree("""
            {"$id": "%s", "title": "Weather", "type": "object", "properties": {"name": {"type": "string"}},
             "$defs": {"Station": %s}}
            """.formatted(UrnParser.logicalUrn(urns.dataStructure(dataStructureId)), STATION));
        JsonNode libraryWithTopLevelRule = mapper.readTree("""
            {"$id": "%s", "title": "Weather", "$ref": "#/$defs/Station", "unevaluatedProperties": false,
             "$defs": {"Station": %s}}
            """.formatted(UrnParser.logicalUrn(urns.dataStructure(dataStructureId)), STATION));

        for (JsonNode document : List.of(rooted, inlineUnderStructureId, libraryWithTopLevelRule)) {
            assertThatThrownBy(() -> modelForge.importSchema(new ImportSchemaCommand(
                document, VersionBump.MINOR, null, false, null, dataStructureId, "1.0.0")))
                .isInstanceOf(ValidationFailedException.class);
        }
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @DisplayName("An overwrite that rolls back leaves the dependency graph as it was")
    void rolledBackOverwriteLeavesTheGraphEdges() {
        String source = structure(UUID.randomUUID());
        String target = structure(UUID.randomUUID());
        String pin = createMapping(source, source);

        assertThatThrownBy(() -> registry.inTransaction(() -> {
            modelForge.overwriteVersion(new OverwriteVersionCommand(
                new ArtifactId(pin), ArtifactKind.MAPPING, mapping(source, target), null));
            throw new IllegalStateException("roll back");
        })).hasMessage("roll back");

        assertThat(modelForge.dependencies(new DependencyQuery(new ArtifactId(pin))).edges())
            .extracting(edge -> edge.target().value())
            .containsOnly(source);
    }

    @Test
    @DisplayName("A new version that rolls back leaves no node in the dependency graph")
    void rolledBackNewVersionLeavesNoGraphNode() {
        String source = structure(UUID.randomUUID());
        String pin = createMapping(source, source);
        String[] written = new String[1];

        assertThatThrownBy(() -> registry.inTransaction(() -> {
            written[0] = modelForge.saveArtifact(new SaveArtifactCommand(new ArtifactId(pin),
                ArtifactKind.MAPPING, mapping(source, structure(UUID.randomUUID())), VersionBump.MINOR))
                .artifactId().value();
            throw new IllegalStateException("roll back");
        })).hasMessage("roll back");

        assertThat(written[0]).isNotEqualTo(pin);
        assertThat(modelForge.dependencies(new DependencyQuery(new ArtifactId(written[0]))).edges()).isEmpty();
    }

    @Test
    @DisplayName("A Data Structure version is refused by the overwrite, which would leave its dropped members behind")
    void overwriteRefusesADataStructureVersion() {
        String grouping = library(null, "Station", STATION);
        var before = snapshot();

        for (ArtifactKind kind : List.of(ArtifactKind.DATA_STRUCTURE, ArtifactKind.DATA_SINK)) {
            assertThatThrownBy(() -> modelForge.overwriteVersion(new OverwriteVersionCommand(
                new ArtifactId(grouping), kind, mapper.readTree("{\"title\": \"Weather\"}"), null)))
                .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @DisplayName("A Pipeline overwrite that names another Data Set's Mapping is refused and changes nothing")
    void pipelineOverwriteRefusesAMappingOfAnotherDataSet() {
        String mine = createDataSet("Mine");
        String theirs = createDataSet("Theirs");
        String source = structure(UUID.randomUUID());
        String foreign = modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.MAPPING, "Map",
            mapping(source, source), theirs, null)).artifactId().value();
        String pipeline = modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.PIPELINE, "Flow",
            mapper.readTree("{\"nodes\": [], \"edges\": []}"), mine, null)).artifactId().value();
        var before = snapshot();

        assertThatThrownBy(() -> registry.inTransaction(() -> modelForge.overwriteVersion(new OverwriteVersionCommand(
            new ArtifactId(pipeline), ArtifactKind.PIPELINE, mapper.readTree("""
                {"nodes": [{"id": "n1", "kind": "mapping", "mappingRef": "%s"}], "edges": []}
                """.formatted(foreign)), mine))))
            .isInstanceOf(ValidationFailedException.class);

        assertThat(snapshot()).isEqualTo(before);
        assertThat(registry.dataSetMemberships(foreign)).containsExactly(UrnParser.logicalUrn(theirs));
    }

    @Test
    @DisplayName("A model stored as a root Element is overwritten under the same pin")
    void elementOverwriteKeepsThePin() {
        String root = modelForge.importSchema(new ImportSchemaCommand(mapper.readTree("""
            {"title": "Weather", "type": "object", "properties": {"id": {"type": "string"}}}
            """), VersionBump.MAJOR, null, false, null, dataStructureId)).rootArtifactId().value();

        String overwritten = modelForge.overwriteVersion(new OverwriteVersionCommand(new ArtifactId(root),
            ArtifactKind.ELEMENT, mapper.readTree("""
                {"title": "Weather", "type": "object", "properties": {"code": {"type": "string"}}}
                """), null)).artifactId().value();

        assertThat(overwritten).isEqualTo(root);
        assertThat(versionsOf(UrnParser.logicalUrn(root))).containsExactly("1.0.0");
        assertThat(storedContent(UrnParser.logicalUrn(root), "1.0.0")).contains("code").doesNotContain("\"id\"");
    }

    // ── Versions the host adds ───────────────────────────────────────────────

    @Test
    @DisplayName("A major counts from the highest version, a minor from the highest version in its base's major")
    void hostNumbersCountFromTheHighestVersion() {
        String structure = UrnParser.logicalUrn(add(VersionBump.MAJOR, null, LIBRARY));
        add(VersionBump.MINOR, "1.0.0", LIBRARY);
        add(VersionBump.MAJOR, null, LIBRARY);

        assertThat(UrnParser.versionFromUrn(add(VersionBump.MAJOR, null, LIBRARY))).isEqualTo("3.0.0");
        assertThat(UrnParser.versionFromUrn(add(VersionBump.MINOR, null, LIBRARY))).isEqualTo("3.1.0");
        assertThat(UrnParser.versionFromUrn(add(VersionBump.MINOR, "1.0.0", LIBRARY))).isEqualTo("1.2.0");
        assertThat(versionsOf(structure)).containsExactlyInAnyOrder("1.0.0", "1.1.0", "1.2.0", "2.0.0", "3.0.0", "3.1.0");
    }

    @Test
    @DisplayName("A host import adds a version for empty content and for content identical to a stored version")
    void hostImportAlwaysAddsAVersion() {
        String empty = add(VersionBump.MAJOR, null, "{}");
        String structure = UrnParser.logicalUrn(empty);
        add(VersionBump.MAJOR, null, "{}");
        add(VersionBump.MINOR, "2.0.0", LIBRARY);
        add(VersionBump.MINOR, "2.0.0", LIBRARY);

        assertThat(versionsOf(structure)).containsExactly("1.0.0", "2.0.0", "2.1.0", "2.2.0");
        assertThat(registry.ownedMemberUrns(structure, "1.0.0")).isEmpty();
    }

    @Test
    @DisplayName("An Element save that always adds a version adds one for unchanged content and counts a minor in its base's major")
    void anElementSaveThatAlwaysAddsCountsAMinorInTheBaseMajor() {
        String element = UrnParser.logicalUrn(urns.member(UUID.randomUUID(), "Station"));
        saveAlwaysAdding(element, VersionBump.MAJOR, null);
        saveAlwaysAdding(element, VersionBump.MAJOR, null);
        saveAlwaysAdding(element, VersionBump.MINOR, "1.0.0");

        assertThat(versionsOf(element)).containsExactlyInAnyOrder("1.0.0", "2.0.0", "1.1.0");
    }

    @Test
    @DisplayName("An empty version takes a library by overwrite, and an empty overwrite drops its members")
    void anEmptyVersionIsFilledAndEmptiedByOverwrite() {
        String empty = add(VersionBump.MAJOR, null, "{}");
        String structure = UrnParser.logicalUrn(empty);
        String station = UrnParser.logicalUrn(urns.member(dataStructureId, "Station"));

        assertThat(library("1.0.0", "Station", STATION)).isEqualTo(empty);
        assertThat(registry.ownedMemberUrns(structure, "1.0.0")).extracting(UrnParser::logicalUrn).contains(station);

        modelForge.importSchema(new ImportSchemaCommand(
            mapper.readTree("{}"), VersionBump.MINOR, null, false, null, dataStructureId, "1.0.0"));

        assertThat(versionsOf(structure)).containsExactly("1.0.0");
        assertThat(registry.ownedMemberUrns(structure, "1.0.0")).isEmpty();
        assertThat(registry.fetch(station)).as("no version holds the member any more").isEmpty();
    }

    @Test
    @DisplayName("A minor copy counts in its base's major and leaves the highest version current")
    void aMinorCopyLeavesTheHighestVersionCurrent() {
        String first = add(VersionBump.MAJOR, null, LIBRARY);
        String structure = UrnParser.logicalUrn(first);
        add(VersionBump.MINOR, "1.0.0", LIBRARY);
        add(VersionBump.MAJOR, null, LIBRARY);

        String copy = modelForge.copyVersion(new CopyVersionCommand(new ArtifactId(first), VersionBump.MINOR, null))
            .artifactId().value();
        assertThat(registry.resolveReference(structure)).contains(UrnParser.withVersion(structure, "2.0.0"));
        String minorOfTwo = modelForge.copyVersion(
            new CopyVersionCommand(new ArtifactId(first), VersionBump.MINOR, "2.0.0")).artifactId().value();

        assertThat(UrnParser.versionFromUrn(copy)).isEqualTo("1.2.0");
        assertThat(UrnParser.versionFromUrn(minorOfTwo)).isEqualTo("2.1.0");
        assertThat(registry.resolveReference(structure)).contains(UrnParser.withVersion(structure, "2.1.0"));
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    /** Adds a version of the test's Data Structure, as the portal does when a user creates one. */
    private void saveAlwaysAdding(String element, VersionBump bump, String bumpFromVersion) {
        modelForge.saveArtifact(new SaveArtifactCommand(new ArtifactId(element), ArtifactKind.ELEMENT,
            mapper.readTree("{}"), bump, null, bumpFromVersion, true));
    }

    private String add(VersionBump bump, String bumpFromVersion, String document) {
        return modelForge.importSchema(new ImportSchemaCommand(
            mapper.readTree(document), bump, null, false, bumpFromVersion, dataStructureId)).rootArtifactId().value();
    }

    /** Imports a {@code $defs} library under the test's Data Structure id, members given as key, schema. */
    private String library(String overwriteVersion, String... members) {
        StringBuilder defs = new StringBuilder();
        for (int i = 0; i < members.length; i += 2) {
            defs.append(i == 0 ? "" : ", ").append("\"%s\": %s".formatted(members[i], members[i + 1]));
        }
        JsonNode document = mapper.readTree("""
            {"title": "Weather", "$ref": "#/$defs/Station", "$defs": {%s}}
            """.formatted(defs));
        VersionBump bump = overwriteVersion == null ? VersionBump.MAJOR : VersionBump.MINOR;
        return modelForge.importSchema(new ImportSchemaCommand(
            document, bump, null, false, null, dataStructureId, overwriteVersion)).rootArtifactId().value();
    }

    /** A Data Structure with one member, under its own id. */
    private String structure(UUID id) {
        return modelForge.importSchema(new ImportSchemaCommand(mapper.readTree("""
            {"title": "S", "$ref": "#/$defs/Station", "$defs": {"Station": %s}}
            """.formatted(STATION)), VersionBump.MAJOR, null, false, null, id)).rootArtifactId().value();
    }

    private String memberPin(String structure, String version, String memberLogical) {
        return registry.ownedMemberUrns(structure, version).stream()
            .filter(pin -> UrnParser.logicalUrn(pin).equals(memberLogical))
            .findFirst()
            .orElseThrow();
    }

    private String createMapping(String source, String target) {
        return modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.MAPPING, "Map",
            mapping(source, target))).artifactId().value();
    }

    private JsonNode mapping(String source, String target) {
        return mapper.readTree("""
            {"source": "%s", "target": "%s", "fields": {}}
            """.formatted(source, target));
    }

    private String createDataSet(String title) {
        return modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.DATA_SET, title,
            mapper.readTree("{\"title\": \"%s\"}".formatted(title)))).artifactId().value();
    }

    private String createFrostSink(String title) {
        return modelForge.createArtifact(new CreateArtifactCommand(ArtifactKind.DATA_SINK, title, frostSink(title)))
            .artifactId().value();
    }

    private JsonNode frostSink(String title) {
        return mapper.readTree("{\"title\": \"%s\", \"connectionType\": \"frost\"}".formatted(title));
    }

    private JsonNode stamped(String logical, JsonNode sink) {
        var copy = (tools.jackson.databind.node.ObjectNode) sink.deepCopy();
        copy.put("$schema", "https://civitasconnect.digital/core/datasink/v1");
        copy.put("id", logical);
        return copy;
    }

    private java.util.Map<String, Object> versionRow(String logical) {
        return jdbc.sql("""
                select v.* from model_forge.artifact_version v
                  join model_forge.artifact a on a.id = v.artifact_id
                 where a.logical_urn = :urn
                """)
            .param("urn", logical)
            .query()
            .singleRow();
    }

    private void insertGeneratedRepresentation(Object versionId) {
        jdbc.sql("""
                insert into model_forge.artifact_representation
                    (id, version_id, format, content_jsonb, generation, created_at)
                values (:id, :vid, 'jsonschema', '{}'::jsonb, 'generated', now())
                """)
            .param("id", UUID.randomUUID())
            .param("vid", versionId)
            .update();
    }

    private int generatedRepresentations(Object versionId) {
        return jdbc.sql("""
                select count(*) from model_forge.artifact_representation
                 where version_id = :vid and generation = 'generated'
                """)
            .param("vid", versionId)
            .query(Integer.class)
            .single();
    }

    private UUID sinkTargetVersionOf(String pipelinePin) {
        return jdbc.sql("""
                select r.target_version_id from model_forge.artifact_reference r
                  join model_forge.artifact_version v on v.id = r.from_version_id
                  join model_forge.artifact a on a.id = v.artifact_id
                 where a.logical_urn = :urn and r.reference_type = 'pipeline-node'
                """)
            .param("urn", UrnParser.logicalUrn(pipelinePin))
            .query(UUID.class)
            .single();
    }
}
