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
import de.civitascore.modelforge.contract.CopyIntoDataStructureCommand;
import de.civitascore.modelforge.contract.Diagnostic;
import de.civitascore.modelforge.contract.ImportResult;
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
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class CopyIntoDataStructureDatabaseTest extends AbstractRegistryDatabaseTest {

    private static final SchemaRefExtractor EXTRACTOR = new SchemaRefExtractor();

    private final UUID sourceId = UUID.randomUUID();
    private final UUID targetId = UUID.randomUUID();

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
    void copy_mintsMembersUnderTheTargetIdAndRetargetsTheirReferences() {
        String person = element(sourceId, "Person", """
            {"type": "object", "properties": {"home": {"$ref": "%s"}}}
            """.formatted(urns.member(sourceId, "Address/Home")));
        String address = element(sourceId, "Address/Home", """
            {"type": "object", "properties": {"resident": {"$ref": "%s"}}}
            """.formatted(urns.member(sourceId, "Person")));
        String source = structure(sourceId, person, "Person", person, "Address/Home", address);

        ImportResult result = copy(source);

        String personCopy = urns.member(targetId, "Person");
        String addressCopy = urns.member(targetId, "Address/Home");
        assertThat(result.rootArtifactId().value()).isEqualTo(UrnParser.withVersion(target(), "1.0.0"));
        assertThat(result.importedArtifactIds()).extracting(ArtifactId::value).containsExactlyInAnyOrder(
            UrnParser.withVersion(personCopy, "1.0.0"), UrnParser.withVersion(addressCopy, "1.0.0"));
        JsonNode copied = stored(result.rootArtifactId().value());
        assertThat(copied.path("$id").asText()).isEqualTo(target());
        assertThat(copied.path("$ref").asText()).isEqualTo(UrnParser.withVersion(personCopy, "1.0.0"));
        assertThat(copied.path("$defs").path("Person").path("$ref").asText())
            .isEqualTo(UrnParser.withVersion(personCopy, "1.0.0"));
        assertThat(copied.path("$defs").path("Address/Home").path("$ref").asText())
            .isEqualTo(UrnParser.withVersion(addressCopy, "1.0.0"));
        assertThat(stored(personCopy).path("$id").asText()).isEqualTo(personCopy);
        assertThat(stored(personCopy).at("/properties/home/$ref").asText()).isEqualTo(addressCopy);
        assertThat(stored(addressCopy).at("/properties/resident/$ref").asText()).isEqualTo(personCopy);
    }

    @Test
    void copy_retargetsAnAssociationToAnOwnMember() {
        String address = element(sourceId, "Address", "{\"type\": \"object\"}");
        String person = element(sourceId, "Person", """
            {"type": "object", "properties": {"home": {"type": "string", "x-core-ref": {"type": "%s"}}}}
            """.formatted(address));
        String source = structure(sourceId, person, "Person", person, "Address", address);

        copy(source);

        assertThat(stored(urns.member(targetId, "Person")).at("/properties/home/x-core-ref/type").asText())
            .isEqualTo(UrnParser.withVersion(urns.member(targetId, "Address"), "1.0.0"));
    }

    @Test
    void copy_keepsExactOwnReferencesExactAndLogicalOnesLogical() {
        String address = element(sourceId, "Address", "{\"type\": \"object\"}");
        String person = element(sourceId, "Person", """
            {"type": "object", "properties": {
              "exact": {"$ref": "%1$s"},
              "logical": {"$ref": "%2$s"},
              "exactLink": {"type": "string", "x-core-ref": {"type": "%1$s"}},
              "logicalLink": {"type": "string", "x-core-ref": {"type": "%2$s"}}}}
            """.formatted(address, UrnParser.logicalUrn(address)));
        String source = structure(sourceId, person, "Person", person, "Address", address);
        copy(source);
        String addressCopy = urns.member(targetId, "Address");

        registry.storeElement(withId(addressCopy, "{\"type\": \"object\", \"title\": \"Edited\"}"),
            Set.of(), VersionBump.MAJOR);

        JsonNode personCopy = stored(UrnParser.withVersion(urns.member(targetId, "Person"), "1.0.0"));
        assertThat(personCopy.at("/properties/exact/$ref").asText()).isEqualTo(addressCopy + ":1.0.0");
        assertThat(personCopy.at("/properties/logical/$ref").asText()).isEqualTo(addressCopy);
        assertThat(personCopy.at("/properties/exactLink/x-core-ref/type").asText()).isEqualTo(addressCopy + ":1.0.0");
        assertThat(personCopy.at("/properties/logicalLink/x-core-ref/type").asText()).isEqualTo(addressCopy);
    }

    @Test
    void copy_ofAnAliasedOwnElement_mintsOneCopyUnderTheFirstListedKey() {
        // A stored version reads its keys in jsonb order: shorter first, then bytewise.
        String address = element(sourceId, "Address", "{\"type\": \"object\"}");
        structure(sourceId, address, "Address", address);
        String withMintingKey = structure(sourceId, address, "Account", address, "Address", address);
        String withoutMintingKey = structure(sourceId, address, "Billing", address, "Mailing", address);
        UUID secondTargetId = UUID.randomUUID();

        JsonNode first = stored(copy(withMintingKey).rootArtifactId().value());
        JsonNode second = stored(modelForge.copyIntoDataStructure(new CopyIntoDataStructureCommand(
            new ArtifactId(withoutMintingKey), secondTargetId, "Second")).rootArtifactId().value());

        String firstCopy = UrnParser.withVersion(urns.member(targetId, "Account"), "1.0.0");
        assertThat(first.path("$defs").path("Account").path("$ref").asText()).isEqualTo(firstCopy);
        assertThat(first.path("$defs").path("Address").path("$ref").asText()).isEqualTo(firstCopy);
        assertThat(first.path("$ref").asText()).isEqualTo(firstCopy);
        String secondCopy = UrnParser.withVersion(urns.member(secondTargetId, "Billing"), "1.0.0");
        assertThat(second.path("$defs").path("Billing").path("$ref").asText()).isEqualTo(secondCopy);
        assertThat(second.path("$defs").path("Mailing").path("$ref").asText()).isEqualTo(secondCopy);
        assertThat(registry.heldUrns(List.of(urns.member(targetId, "Address"), urns.member(secondTargetId, "Mailing"))))
            .isEmpty();
    }

    @Test
    void copy_ofAnUnlistedOwnElement_addsItUnderItsMintingKey() {
        String address = element(sourceId, "Address", "{\"type\": \"object\"}");
        String country = element(sourceId, "Country", "{\"type\": \"string\"}");
        structure(sourceId, address, "Address", address, "Country", country);
        String person = element(sourceId, "Person", """
            {"type": "object", "properties": {
              "home": {"allOf": [{"$ref": "%s"}]},
              "nationality": {"type": "string", "x-core-ref": {"type": "%s"}}}}
            """.formatted(address, UrnParser.logicalUrn(country)));
        String source = structure(sourceId, person, "Person", person);

        ImportResult result = copy(source);

        String addressCopy = urns.member(targetId, "Address");
        String countryCopy = urns.member(targetId, "Country");
        JsonNode copied = stored(result.rootArtifactId().value());
        assertThat(copied.path("$defs").propertyNames()).containsExactlyInAnyOrder("Person", "Address", "Country");
        assertThat(copied.path("$defs").path("Address").path("$ref").asText()).isEqualTo(addressCopy + ":1.0.0");
        assertThat(copied.path("$defs").path("Country").path("$ref").asText()).isEqualTo(countryCopy + ":1.0.0");
        JsonNode personCopy = stored(urns.member(targetId, "Person"));
        assertThat(personCopy.at("/properties/home/allOf/0/$ref").asText()).isEqualTo(addressCopy + ":1.0.0");
        assertThat(personCopy.at("/properties/nationality/x-core-ref/type").asText()).isEqualTo(countryCopy);
    }

    @Test
    void copy_ofARootRefToAnUnlistedOwnElement_addsItUnderItsMintingKey() {
        String person = element(sourceId, "Person", "{\"type\": \"object\"}");
        structure(sourceId, person, "Person", person);
        String source = structure(sourceId, person);

        JsonNode copied = stored(copy(source).rootArtifactId().value());

        String personCopy = urns.member(targetId, "Person") + ":1.0.0";
        assertThat(copied.path("$ref").asText()).isEqualTo(personCopy);
        assertThat(copied.path("$defs").path("Person").path("$ref").asText()).isEqualTo(personCopy);
    }

    @Test
    void copy_withAnUnlistedOwnElementAtAnOlderAndTheCurrentVersion_isRefusedAndWritesNothing() {
        String older = element(sourceId, "Address", "{\"type\": \"object\"}");
        structure(sourceId, older, "Address", older);
        element(sourceId, "Address", "{\"type\": \"object\", \"description\": \"current\"}");
        String person = element(sourceId, "Person", """
            {"type": "object", "properties": {
              "home": {"$ref": "%s"},
              "link": {"type": "string", "x-core-ref": {"type": "%s"}}}}
            """.formatted(older, UrnParser.logicalUrn(older)));
        String source = structure(sourceId, person, "Person", person);
        var before = snapshot();

        assertThatThrownBy(() -> copy(source)).isInstanceOf(ValidationFailedException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void copy_ofAnUnlistedOwnElementWhoseKeyIsTaken_isRefusedAndWritesNothing() {
        String address = element(sourceId, "Address", "{\"type\": \"object\"}");
        structure(sourceId, address, "Address", address);
        String street = element(sourceId, "Street", "{\"type\": \"string\"}");
        String person = element(sourceId, "Person", """
            {"type": "object", "properties": {"home": {"$ref": "%s"}}}
            """.formatted(address));
        String source = structure(sourceId, person, "Person", person, "Address", street);
        var before = snapshot();

        assertThatThrownBy(() -> copy(source)).isInstanceOf(ValidationFailedException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void copy_keepsTheRootRefForm() {
        String person = element(sourceId, "Person", "{\"type\": \"object\"}");
        String logicalRoot = structure(sourceId, UrnParser.logicalUrn(person), "Person", person);
        String exactRoot = structure(sourceId, person, "Person", person);
        UUID secondTargetId = UUID.randomUUID();

        JsonNode logicalCopy = stored(copy(logicalRoot).rootArtifactId().value());
        JsonNode exactCopy = stored(modelForge.copyIntoDataStructure(new CopyIntoDataStructureCommand(
            new ArtifactId(exactRoot), secondTargetId, "Second")).rootArtifactId().value());

        assertThat(logicalCopy.path("$ref").asText()).isEqualTo(urns.member(targetId, "Person"));
        assertThat(exactCopy.path("$ref").asText()).isEqualTo(urns.member(secondTargetId, "Person") + ":1.0.0");
    }

    @Test
    void copy_withAnAbsentExactRefPin_isRefusedWithUnresolvedReference() {
        UUID otherId = UUID.randomUUID();
        String foreign = element(otherId, "Foreign", "{\"type\": \"object\"}");
        String person = element(sourceId, "Person", """
            {"type": "object", "properties": {"other": {"$ref": "%s"}}}
            """.formatted(UrnParser.withVersion(UrnParser.logicalUrn(foreign), "2.0.0")));
        String source = structure(sourceId, person, "Person", person);
        var before = snapshot();

        assertThatThrownBy(() -> copy(source))
            .isInstanceOfSatisfying(ValidationFailedException.class, refused ->
                assertThat(refused.diagnostics()).extracting(Diagnostic::code)
                    .containsExactly(Diagnostic.UNRESOLVED_REFERENCE));
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void copy_keepsForeignBareReferencesAndStyles() {
        UUID otherId = UUID.randomUUID();
        String foreign = element(otherId, "Foreign", "{\"type\": \"object\"}");
        structure(otherId, foreign, "Foreign", foreign);
        String own = element(sourceId, "Own", """
            {"type": "object", "properties": {"other": {"$ref": "%s"}}}
            """.formatted(foreign));
        ObjectNode library = library(own, "Own", own, "Foreign", foreign);
        library.set("x-ui-styles", mapper.readTree("""
            {"nodePositions": {"Own": {"x": 1, "y": 2}},
             "extension": {"$ref": "%s"}, "stale": {"$ref": "%s:9.0.0"}}
            """.formatted(own, UrnParser.logicalUrn(foreign))));
        String source = registry.storeDataStructure(urns.dataStructure(sourceId), library, VersionBump.MAJOR);

        JsonNode copied = stored(copy(source).rootArtifactId().value());

        assertThat(copied.path("$defs").path("Foreign").path("$ref").asText()).isEqualTo(foreign);
        assertThat(copied.path("x-ui-styles")).isEqualTo(library.path("x-ui-styles"));
        assertThat(stored(urns.member(targetId, "Own")).at("/properties/other/$ref").asText()).isEqualTo(foreign);
    }

    @Test
    void copy_ofAnOlderVersion_takesThatVersionsMemberContent() {
        String first = element(sourceId, "Person", "{\"type\": \"object\", \"description\": \"first\"}");
        String older = structure(sourceId, first, "Person", first);
        String second = element(sourceId, "Person", "{\"type\": \"object\", \"description\": \"second\"}");
        structure(sourceId, second, "Person", second);

        copy(older);

        assertThat(stored(urns.member(targetId, "Person")).path("description").asText()).isEqualTo("first");
    }

    @Test
    void copy_ofAnOwnReferenceAtAnotherVersion_isRefusedAndWritesNothing() {
        String oldAddress = element(sourceId, "Address", "{\"type\": \"object\"}");
        String newAddress = element(sourceId, "Address", "{\"type\": \"object\", \"description\": \"new\"}");
        String person = element(sourceId, "Person", """
            {"type": "object", "properties": {"home": {"$ref": "%s"}}}
            """.formatted(oldAddress));
        String source = structure(sourceId, person, "Person", person, "Address", newAddress);
        var before = snapshot();

        assertThatThrownBy(() -> copy(source)).isInstanceOf(ValidationFailedException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void copy_ofAnOwnReferenceAtLatest_isRefusedAndWritesNothing() {
        String address = element(sourceId, "Address", "{\"type\": \"object\"}");
        String person = element(sourceId, "Person", """
            {"type": "object", "properties": {"home": {"$ref": "%s:latest"}}}
            """.formatted(UrnParser.logicalUrn(address)));
        String source = structure(sourceId, person, "Person", person, "Address", address);
        var before = snapshot();

        assertThatThrownBy(() -> copy(source)).isInstanceOf(ValidationFailedException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void copy_withTwoPinsOfOneOwnElement_isRefusedAndWritesNothing() {
        String oldAddress = element(sourceId, "Address", "{\"type\": \"object\"}");
        String newAddress = element(sourceId, "Address", "{\"type\": \"object\", \"description\": \"new\"}");
        String source = structure(sourceId, newAddress, "Address", newAddress, "Previous", oldAddress);
        var before = snapshot();

        assertThatThrownBy(() -> copy(source)).isInstanceOf(ValidationFailedException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void copy_leavesTheSourceUnchanged() {
        String address = element(sourceId, "Address", "{\"type\": \"object\"}");
        String person = element(sourceId, "Person", """
            {"type": "object", "properties": {"home": {"$ref": "%s"}}}
            """.formatted(address));
        String source = structure(sourceId, person, "Person", person, "Address", address);
        var before = snapshot();

        copy(source);

        Map<String, List<Map<String, Object>>> after = snapshot();
        before.forEach((table, rows) -> assertThat(after.get(table)).as(table).containsAll(rows));
    }

    @Test
    void copy_ofARootElement_mintsItUnderItsTitleAsTheRootOfTheCopy() {
        String root = rootElement("Person", """
            {"type": "object", "properties": {"parent": {"$ref": "%s"}}, "x-ui-styles": {"positions": {}}}
            """.formatted(UrnParser.logicalUrn(urns.element(sourceId))));

        ImportResult result = copy(root);

        String personCopy = urns.member(targetId, "Person");
        JsonNode copied = stored(result.rootArtifactId().value());
        assertThat(copied.path("$ref").asText()).isEqualTo(UrnParser.withVersion(personCopy, "1.0.0"));
        assertThat(copied.path("$defs").path("Person").path("$ref").asText())
            .isEqualTo(UrnParser.withVersion(personCopy, "1.0.0"));
        assertThat(stored(personCopy).at("/properties/parent/$ref").asText()).isEqualTo(personCopy);
        assertThat(stored(personCopy).has("x-ui-styles")).isFalse();
        assertThat(copied.has("x-ui-styles")).isTrue();
    }

    @Test
    void copy_ofARootElementHoldingALibrary_copiesItsInlineMembersAndStyles() {
        String root = rootElement("Source", """
            {"$ref": "#/$defs/Person",
             "x-ui-styles": {"positions": {"Person": {"x": 1, "y": 2}}},
             "$defs": {
               "Person": {"$id": "%s", "type": "object", "properties": {"home": {"$ref": "#/$defs/Address"}}},
               "Address": {"type": "object"}}}
            """.formatted(UrnParser.logicalUrn(urns.element(sourceId))));
        JsonNode sourceBefore = stored(root);

        JsonNode copied = stored(copy(root).rootArtifactId().value());

        String personCopy = urns.member(targetId, "Person");
        assertThat(copied.path("$ref").asText()).isEqualTo(personCopy);
        assertThat(copied.path("$defs").path("Person").path("$ref").asText())
            .isEqualTo(UrnParser.withVersion(personCopy, "1.0.0"));
        assertThat(stored(personCopy).at("/properties/home/$ref").asText()).startsWith(urns.member(targetId, "Address"));
        assertThat(copied.at("/x-ui-styles/positions/Person/x").asInt()).isEqualTo(1);
        assertThat(stored(root)).isEqualTo(sourceBefore);
    }

    @Test
    void copy_ofARootElement_copiesTheMembersItReachesThroughItsGrouping() {
        String address = element(sourceId, "Address", "{\"type\": \"object\"}");
        String root = rootElement("Person", """
            {"type": "object", "properties": {"home": {"$ref": "%s"}}}
            """.formatted(urns.member(sourceId, "Address")));
        structure(sourceId, root, "Person", root, "Address", address);

        copy(root);

        assertThat(stored(urns.member(targetId, "Person")).at("/properties/home/$ref").asText())
            .isEqualTo(urns.member(targetId, "Address"));
        assertThat(stored(urns.member(targetId, "Address")).path("type").asText()).isEqualTo("object");
    }

    @Test
    void copy_ofARootElementTitledLikeAMember_keysTheRootApart() {
        String address = element(sourceId, "Address", "{\"type\": \"object\"}");
        String root = rootElement("Address", """
            {"type": "object", "properties": {"home": {"$ref": "%s"}}}
            """.formatted(urns.member(sourceId, "Address")));
        structure(sourceId, root, "Address", root, "Address-2", address);

        JsonNode copied = stored(copy(root).rootArtifactId().value());

        assertThat(copied.path("$ref").asText())
            .isEqualTo(UrnParser.withVersion(urns.member(targetId, "Address-2"), "1.0.0"));
        assertThat(stored(urns.member(targetId, "Address-2")).at("/properties/home/$ref").asText())
            .isEqualTo(urns.member(targetId, "Address"));
    }

    @Test
    void copy_intoAHeldTarget_isRefused() {
        String person = element(sourceId, "Person", "{\"type\": \"object\"}");
        String source = structure(sourceId, person, "Person", person);
        copy(source);
        var before = snapshot();

        assertThatThrownBy(() -> copy(source)).isInstanceOf(IllegalArgumentException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void copy_concurrentCallsWithOneTarget_createOneVersion() throws Exception {
        String person = element(sourceId, "Person", "{\"type\": \"object\"}");
        String source = structure(sourceId, person, "Person", person);
        UUID otherId = UUID.randomUUID();
        String other = element(otherId, "Other", "{\"type\": \"object\"}");
        String otherSource = structure(otherId, other, "Other", other);
        var firstCopied = new CountDownLatch(1);
        var release = new CountDownLatch(1);

        // The common pool may have a single worker, which the blocked first copy would hold.
        try (ExecutorService copies = Executors.newFixedThreadPool(2)) {
            CompletableFuture<ImportResult> firstCopy = CompletableFuture.supplyAsync(() -> registry.inTransaction(() -> {
                ImportResult result = copy(source);
                firstCopied.countDown();
                await(release);
                return result;
            }), copies);
            await(firstCopied);
            CompletableFuture<ImportResult> secondCopy = CompletableFuture.supplyAsync(() -> copy(otherSource), copies);
            awaitAdvisoryLockWaiter();
            release.countDown();
            firstCopy.get(30, TimeUnit.SECONDS);
            assertThatThrownBy(() -> secondCopy.get(30, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class);
        }

        assertThat(versionsOf(target())).containsExactly("1.0.0");
    }

    @Test
    void copy_insideARolledBackTransaction_leavesNoArtifactAndNoGraphNode() {
        String person = element(sourceId, "Person", "{\"type\": \"object\"}");
        String source = structure(sourceId, person, "Person", person);
        var before = snapshot();

        assertThatThrownBy(() -> registry.inTransaction(() -> {
            copy(source);
            throw new IllegalStateException("roll back");
        })).hasMessage("roll back");

        assertThat(snapshot()).isEqualTo(before);
        assertThat(graph.getDependencies(UrnParser.withVersion(target(), "1.0.0"))).isEmpty();
    }

    private ImportResult copy(String source) {
        return modelForge.copyIntoDataStructure(
            new CopyIntoDataStructureCommand(new ArtifactId(source), targetId, "Copy"));
    }

    private String target() {
        return UrnParser.logicalUrn(urns.dataStructure(targetId));
    }

    private JsonNode stored(String urn) {
        return registry.fetch(urn).orElseThrow();
    }

    /** Stores a new version of the Element that {@code owner} minted under {@code key}. */
    private String element(UUID owner, String key, String schema) {
        ObjectNode element = withId(urns.member(owner, key), schema);
        element.put("title", key);
        return registry.storeElement(element, EXTRACTOR.extractRefs(element),
            EXTRACTOR.extractCoreRefTargets(element), null, VersionBump.MAJOR);
    }

    /** Stores a new version of the Element that holds the whole model of the source. */
    private String rootElement(String title, String schema) {
        ObjectNode element = withId(UrnParser.logicalUrn(urns.element(sourceId)), schema);
        element.put("title", title);
        return registry.storeElement(element, EXTRACTOR.extractRefs(element),
            EXTRACTOR.extractCoreRefTargets(element), null, VersionBump.MAJOR);
    }

    private ObjectNode withId(String urn, String schema) {
        ObjectNode element = (ObjectNode) mapper.readTree(schema);
        element.put("$id", urn);
        return element;
    }

    /** Stores a new version of the Data Structure, listing each key as a bare reference to its pin. */
    private String structure(UUID id, String rootRef, String... keysAndPins) {
        return registry.storeDataStructure(urns.dataStructure(id), library(rootRef, keysAndPins), VersionBump.MAJOR);
    }

    private ObjectNode library(String rootRef, String... keysAndPins) {
        ObjectNode library = mapper.createObjectNode();
        library.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        library.put("title", "Source");
        library.put("$ref", rootRef);
        ObjectNode defs = library.putObject("$defs");
        for (int i = 0; i < keysAndPins.length; i += 2) {
            defs.putObject(keysAndPins[i]).put("$ref", keysAndPins[i + 1]);
        }
        return library;
    }
}
