package de.civitascore.modelforge.persistence.postgres;

import de.civitascore.modelforge.application.ElementCommandService;
import de.civitascore.modelforge.contract.ArtifactInUseException;
import de.civitascore.modelforge.contract.VersionBump;
import de.civitascore.modelforge.graph.DependencyGraphService;
import de.civitascore.modelforge.graph.SchemaRefExtractor;
import de.civitascore.modelforge.validation.ModelValidator;
import de.civitascore.modelforge.urn.UrnParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What one delete removes and what refuses it, exercised against a real registry.
 *
 * <p>Asserted by what survives the delete rather than by the calls it makes, so the rules hold for
 * the reference graph the write path actually records. Modelled as one weather feed following the
 * shipped CORE-IR schemas, because a payload of the wrong shape declares no references and would
 * let these tests pass while proving nothing.
 */
class DeletionPolicyDatabaseTest extends AbstractRegistryDatabaseTest {

    private ElementCommandService deletes;
    private DependencyGraphService graph;
    private String stationPin;
    private String readingPin;

    @BeforeEach
    void wireTheDeletePolicy() {
        graph = new DependencyGraphService(registry);
        deletes = new ElementCommandService(registry, graph, new SchemaRefExtractor(), new ModelValidator());
        stationPin = registry.storeElement(schema("stationId"), Set.of());
        readingPin = registry.storeElement(schema("temperature"), Set.of());
    }

    // ── What a delete takes with it ──────────────────────────────────────────

    @Test
    @DisplayName("Deleting a Data Structure removes the Elements only it uses")
    void deletingADataStructureRemovesTheElementsOnlyItUses() {
        String structurePin = registry.storeDataStructure(
            urns.urn("datastructure", UUID.randomUUID()), dataStructure(), VersionBump.PATCH, null);

        deletes.delete(structurePin, true);

        assertThat(registry.fetch(structurePin)).isEmpty();
        assertThat(registry.fetch(stationPin)).isEmpty();
        assertThat(registry.fetch(readingPin)).isEmpty();
    }

    @Test
    @DisplayName("Deleting a Data Structure removes the Elements of every version")
    void deletingADataStructureRemovesTheElementsOfEveryVersion() {
        // Version 1 has a member compose Station; version 2 drops it.
        String composing = registry.storeElement(schema("temperature"), Set.of(logical(stationPin)));
        String structureUrn = urns.urn("datastructure", UUID.randomUUID());
        registry.storeDataStructure(structureUrn, dataStructureOf(stationPin, composing), VersionBump.PATCH, null);
        registry.storeDataStructure(structureUrn, dataStructureOf(stationPin), VersionBump.MAJOR, null);

        deletes.delete(logical(structureUrn), true);

        assertThat(registry.fetch(logical(structureUrn))).isEmpty();
        assertThat(registry.fetch(composing)).isEmpty();
        assertThat(registry.fetch(stationPin)).isEmpty();
    }

    @Test
    @DisplayName("Deleting a Data Structure removes an Element its other member references")
    void deletingADataStructureRemovesAnElementItsOtherMemberReferences() {
        // Sorted by URN the referenced member comes first, while its referrer still holds it.
        String place = registry.storeElement(
            schemaWithId("street", "00000000-0000-4000-8000-000000000001"), Set.of());
        String visit = registry.storeElement(
            schemaWithId("name", "00000000-0000-4000-8000-000000000002"), Set.of(logical(place)));
        String structurePin = registry.storeDataStructure(
            urns.urn("datastructure", UUID.randomUUID()), dataStructureOf(place, visit), VersionBump.PATCH, null);

        deletes.delete(structurePin, true);

        assertThat(registry.fetch(visit)).isEmpty();
        assertThat(registry.fetch(place)).isEmpty();
    }

    @Test
    @DisplayName("A member something else references keeps the Elements it references")
    void aMemberSomethingElseReferencesKeepsTheElementsItReferences() {
        // Sorted by URN the referenced member comes first, while its referrer still holds it.
        String place = registry.storeElement(
            schemaWithId("street", "00000000-0000-4000-8000-000000000003"), Set.of());
        String visit = registry.storeElement(
            schemaWithId("name", "00000000-0000-4000-8000-000000000004"), Set.of(logical(place)));
        String structurePin = registry.storeDataStructure(
            urns.urn("datastructure", UUID.randomUUID()), dataStructureOf(place, visit), VersionBump.PATCH, null);
        registry.storeElement(schema("stop"), Set.of(logical(visit)));

        deletes.delete(structurePin, true);

        assertThat(registry.fetch(structurePin)).isEmpty();
        assertThat(registry.fetch(visit)).isPresent();
        assertThat(registry.fetch(place))
            .as("the kept member still references it")
            .isPresent();
    }

    @Test
    @DisplayName("A cascade inside a unit that fails afterwards removes nothing at all")
    void aFailedUnitKeepsTheContainerAndItsMembers() {
        String structurePin = registry.storeDataStructure(
            urns.urn("datastructure", UUID.randomUUID()), dataStructure(), VersionBump.PATCH, null);

        assertThatThrownBy(() -> registry.<Void>inTransaction(() -> {
            deletes.delete(structurePin, true);
            throw new IllegalStateException("the caller fails after the cascade");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(registry.fetch(structurePin)).isPresent();
        assertThat(registry.fetch(stationPin)).isPresent();
        assertThat(registry.fetch(readingPin)).isPresent();
    }

    @Test
    @DisplayName("An Element a second Data Structure also groups survives the delete")
    void anElementASecondDataStructureGroupsSurvives() {
        String sharedPin = registry.storeDataStructure(
            urns.urn("datastructure", UUID.randomUUID()), dataStructureOf(readingPin), VersionBump.PATCH, null);
        String structurePin = registry.storeDataStructure(
            urns.urn("datastructure", UUID.randomUUID()), dataStructure(), VersionBump.PATCH, null);

        deletes.delete(structurePin, true);

        assertThat(registry.fetch(structurePin)).isEmpty();
        assertThat(registry.fetch(stationPin)).as("used by nothing else").isEmpty();
        assertThat(registry.fetch(readingPin)).as("still grouped by %s", sharedPin).isPresent();
    }

    @Test
    @DisplayName("Deleting a Pipeline removes the Mapping no other Pipeline uses, and nothing else")
    void deletingAPipelineRemovesItsMappingAndNothingElse() {
        String sourcePin = registry.storeDataSource(urns.urn("datasource", UUID.randomUUID()), dataSource(), VersionBump.PATCH);
        String sinkPin = registry.storeDataSink(urns.urn("datasink", UUID.randomUUID()), dataSink(), VersionBump.PATCH);
        String mappingPin = registry.storeMapping(urns.urn("mapping", UUID.randomUUID()), mapping(), VersionBump.PATCH);
        String pipelinePin = registry.storePipeline(
            urns.urn("pipeline", UUID.randomUUID()), pipeline(sourcePin, sinkPin, mappingPin), VersionBump.PATCH);

        deletes.delete(pipelinePin, true);

        assertThat(registry.fetch(pipelinePin)).isEmpty();
        assertThat(registry.fetch(mappingPin)).as("left behind it would refuse both endpoints").isEmpty();
        // A Data Source and a Data Sink belong to the Data Set, not to the pipeline writing through them.
        assertThat(registry.fetch(sourcePin)).isPresent();
        assertThat(registry.fetch(sinkPin)).isPresent();
    }

    @Test
    @DisplayName("A Mapping a second Pipeline uses survives its Pipeline's delete")
    void aMappingASecondPipelineUsesSurvives() {
        String sourcePin = registry.storeDataSource(urns.urn("datasource", UUID.randomUUID()), dataSource(), VersionBump.PATCH);
        String sinkPin = registry.storeDataSink(urns.urn("datasink", UUID.randomUUID()), dataSink(), VersionBump.PATCH);
        String mappingPin = registry.storeMapping(urns.urn("mapping", UUID.randomUUID()), mapping(), VersionBump.PATCH);
        String firstPin = registry.storePipeline(
            urns.urn("pipeline", UUID.randomUUID()), pipeline(sourcePin, sinkPin, mappingPin), VersionBump.PATCH);
        registry.storePipeline(urns.urn("pipeline", UUID.randomUUID()), pipeline(sourcePin, sinkPin, mappingPin), VersionBump.PATCH);

        deletes.delete(firstPin, true);

        assertThat(registry.fetch(firstPin)).isEmpty();
        assertThat(registry.fetch(mappingPin)).isPresent();
    }

    @Test
    @DisplayName("Deleting a Mapping leaves the two Data Structures it joined")
    void deletingAMappingLeavesTheStructuresItJoined() {
        String mappingPin = registry.storeMapping(urns.urn("mapping", UUID.randomUUID()), mapping(), VersionBump.PATCH);

        deletes.delete(mappingPin, true);

        assertThat(registry.fetch(mappingPin)).isEmpty();
        assertThat(registry.fetch(stationPin)).isPresent();
        assertThat(registry.fetch(readingPin)).isPresent();
    }

    @Test
    @DisplayName("Deleting a Data Source removes nothing besides itself")
    void deletingADataSourceRemovesNothingElse() {
        String sourcePin = registry.storeDataSource(urns.urn("datasource", UUID.randomUUID()), dataSource(), VersionBump.PATCH);

        deletes.delete(sourcePin, true);

        assertThat(registry.fetch(sourcePin)).isEmpty();
        assertThat(registry.fetch(stationPin)).isPresent();
    }

    @Test
    @DisplayName("Deleting a Data Set takes a Mapping no Pipeline wired")
    void deletingADataSetTakesAMappingNoPipelineWired() {
        String mappingPin = registry.storeMapping(urns.urn("mapping", UUID.randomUUID()), mapping(), VersionBump.PATCH);
        String dataSetPin = registry.storeDataSet(
            urns.urn("dataset", UUID.randomUUID()), dataSetOfMappings(mappingPin), VersionBump.PATCH);

        deletes.delete(dataSetPin, true);

        // Left behind, it would refuse both endpoints for good: a mapping is addressed only under
        // its Data Set, so once that is gone no route reaches it.
        assertThat(registry.fetch(mappingPin)).isEmpty();
        assertThat(registry.nonDataSetBlockingDependents(stationPin)).isEmpty();
        assertThat(registry.nonDataSetBlockingDependents(readingPin)).isEmpty();
    }

    @Test
    @DisplayName("Deleting a Data Set takes its Pipelines, and through them their Mappings")
    void deletingADataSetTakesItsPipelinesAndTheirMappings() {
        String sourcePin = registry.storeDataSource(urns.urn("datasource", UUID.randomUUID()), dataSource(), VersionBump.PATCH);
        String sinkPin = registry.storeDataSink(urns.urn("datasink", UUID.randomUUID()), dataSink(), VersionBump.PATCH);
        String mappingPin = registry.storeMapping(urns.urn("mapping", UUID.randomUUID()), mapping(), VersionBump.PATCH);
        String pipelinePin = registry.storePipeline(
            urns.urn("pipeline", UUID.randomUUID()), pipeline(sourcePin, sinkPin, mappingPin), VersionBump.PATCH);
        String dataSetPin = registry.storeDataSet(
            urns.urn("dataset", UUID.randomUUID()), dataSetOfPipelines(pipelinePin), VersionBump.PATCH);

        deletes.delete(dataSetPin, true);

        // The recursion is load-bearing here: the Data Set owns the pipeline, the pipeline owns the
        // mapping. A rename of either edge name would silently strand both.
        assertThat(registry.fetch(dataSetPin)).isEmpty();
        assertThat(registry.fetch(pipelinePin)).isEmpty();
        assertThat(registry.fetch(mappingPin)).isEmpty();
        // What the Data Set only grouped stays.
        assertThat(registry.fetch(sourcePin)).isPresent();
        assertThat(registry.fetch(sinkPin)).isPresent();
    }

    @Test
    @DisplayName("A Mapping a second Data Set also holds survives the delete of the first")
    void aMappingASecondDataSetHoldsSurvives() {
        String mappingPin = registry.storeMapping(urns.urn("mapping", UUID.randomUUID()), mapping(), VersionBump.PATCH);
        String firstSet = registry.storeDataSet(
            urns.urn("dataset", UUID.randomUUID()), dataSetOfMappings(mappingPin), VersionBump.PATCH);
        String secondSet = registry.storeDataSet(
            urns.urn("dataset", UUID.randomUUID()), dataSetOfMappings(mappingPin), VersionBump.PATCH);

        deletes.delete(firstSet, true);

        assertThat(registry.fetch(firstSet)).isEmpty();
        assertThat(registry.fetch(mappingPin)).as("held by %s", secondSet).isPresent();
        assertThat(registry.fetch(logical(secondSet)).orElseThrow().toString())
            .as("the surviving Data Set still lists it")
            .contains(logical(mappingPin));
    }

    @Test
    @DisplayName("Deleting a Data Set keeps the Data Structures it grouped")
    void deletingADataSetKeepsTheDataStructuresItGrouped() {
        String structurePin = registry.storeDataStructure(
            urns.urn("datastructure", UUID.randomUUID()), dataStructure(), VersionBump.PATCH, null);
        String dataSetPin = registry.storeDataSet(
            urns.urn("dataset", UUID.randomUUID()), dataSetOf(structurePin), VersionBump.PATCH);

        deletes.delete(dataSetPin, true);

        assertThat(registry.fetch(structurePin)).isPresent();
        assertThat(registry.fetch(stationPin)).isPresent();
    }

    // ── What refuses a delete ────────────────────────────────────────────────

    @Test
    @DisplayName("A reference pinned to one version leaves the other version free")
    void aReferencePinnedToOneVersionLeavesTheOtherFree() {
        String structureUrn = urns.urn("datastructure", UUID.randomUUID());
        String v1 = registry.storeDataStructure(structureUrn, dataStructureOf(stationPin), VersionBump.PATCH, null);
        registry.storeDataStructure(structureUrn, dataStructureOf(readingPin), VersionBump.MAJOR, null);
        assertThat(versionsOf(logical(structureUrn))).containsExactly("1.0.0", "2.0.0");
        // The sink writes into the first version and names it exactly.
        String sink = registry.storeDataSink(urns.urn("datasink", UUID.randomUUID()), dataSinkFor(v1), VersionBump.PATCH);

        assertThat(registry.nonDataSetBlockingDependents(structureUrn, "1.0.0"))
            .containsExactly(logical(sink));
        assertThat(registry.nonDataSetBlockingDependents(structureUrn, "2.0.0"))
            .as("a version nothing writes into is free")
            .isEmpty();
        // Asked of the artifact as a whole the reference still counts: a delete removes every version.
        assertThat(registry.nonDataSetBlockingDependents(structureUrn)).containsExactly(logical(sink));
    }

    @Test
    @DisplayName("A member named by the latest token keeps its blockers")
    void aMemberNamedByTheLatestTokenKeepsItsBlockers() {
        // A grouping may name its member by the latest token instead of a pinned version.
        String structurePin = registry.storeDataStructure(
            urns.urn("datastructure", UUID.randomUUID()),
            dataStructureOf(logical(stationPin) + ":latest"), VersionBump.PATCH, null);
        String sink = registry.storeDataSink(urns.urn("datasink", UUID.randomUUID()), dataSinkFor(stationPin), VersionBump.PATCH);

        List<String> members = registry.ownedMemberUrns(structurePin, "1.0.0");
        assertThat(members).hasSize(1);

        // What the closure then asks of that member must still find the sink writing into it. The
        // grouping is in the answer too; the closure is what excludes it.
        String member = members.get(0);
        assertThat(registry.nonDataSetBlockingDependents(member, UrnParser.versionFromUrn(member)))
            .contains(logical(sink));
    }

    @Test
    @DisplayName("A member is read at the version its owner pinned")
    void aMemberIsReadAtTheVersionItsOwnerPinned() {
        String structureUrn = urns.urn("datastructure", UUID.randomUUID());
        String v1 = registry.storeDataStructure(structureUrn, dataStructureOf(stationPin), VersionBump.PATCH, null);
        String v2 = registry.storeDataStructure(structureUrn, dataStructureOf(readingPin), VersionBump.MAJOR, null);

        assertThat(registry.ownedMemberUrns(v1, "1.0.0")).containsExactly(stationPin);
        assertThat(registry.ownedMemberUrns(v2, "2.0.0")).containsExactly(readingPin);
        // Without a version the owner's current one is read.
        assertThat(registry.ownedMemberUrns(structureUrn)).containsExactly(readingPin);
    }

    @Test
    @DisplayName("A reference refuses the delete and the refusal names what holds it")
    void aReferenceRefusesTheDeleteAndNamesWhatHoldsIt() {
        String mappingPin = registry.storeMapping(urns.urn("mapping", UUID.randomUUID()), mapping(), VersionBump.PATCH);

        assertThatThrownBy(() -> deletes.delete(stationPin))
            .isInstanceOf(ArtifactInUseException.class)
            .hasMessageContaining(UrnParser.logicalUrn(mappingPin));
        assertThat(registry.fetch(stationPin)).isPresent();
    }

    @Test
    @DisplayName("A reference a superseded version recorded refuses nothing")
    void aReferenceASupersededVersionRecordedRefusesNothing() {
        // The sink writes into Station, then is repointed at Reading; its first version keeps the
        // Station edge as history.
        String first = registry.storeDataSink(urns.urn("datasink", UUID.randomUUID()), dataSinkFor(stationPin), VersionBump.PATCH);
        String repointed = registry.storeDataSink(logical(first), dataSinkFor(readingPin), VersionBump.MINOR);
        assertThat(versionsOf(logical(repointed))).containsExactly("1.0.0", "1.1.0");

        deletes.delete(stationPin);

        assertThat(registry.fetch(stationPin)).isEmpty();
        // The version the sink actually writes into is still protected.
        assertThatThrownBy(() -> deletes.delete(readingPin)).isInstanceOf(ArtifactInUseException.class);
    }

    @Test
    @DisplayName("A member of one Data Set is deleted and unlinked from its manifest")
    void aMemberOfOneDataSetIsDeletedAndUnlinked() {
        String structurePin = registry.storeDataStructure(
            urns.urn("datastructure", UUID.randomUUID()), dataStructureOf(readingPin), VersionBump.PATCH, null);
        String dataSetPin = registry.storeDataSet(
            urns.urn("dataset", UUID.randomUUID()), dataSetOf(structurePin), VersionBump.PATCH);

        deletes.delete(structurePin);

        assertThat(registry.fetch(structurePin)).isEmpty();
        assertThat(registry.fetch(dataSetPin)).isPresent();
        assertThat(registry.fetch(logical(dataSetPin)).orElseThrow().toString())
            .as("the manifest must not list a member that is gone")
            .doesNotContain(logical(structurePin));
    }

    @Test
    @DisplayName("A member two Data Sets hold is refused until it is removed from one")
    void aMemberTwoDataSetsHoldIsRefused() {
        String sinkPin = registry.storeDataSink(urns.urn("datasink", UUID.randomUUID()), dataSink(), VersionBump.PATCH);
        registry.storeDataSet(urns.urn("dataset", UUID.randomUUID()), dataSetOfSinks(sinkPin), VersionBump.PATCH);
        String secondSet = registry.storeDataSet(
            urns.urn("dataset", UUID.randomUUID()), dataSetOfSinks(sinkPin), VersionBump.PATCH);

        assertThatThrownBy(() -> deletes.delete(sinkPin)).isInstanceOf(ArtifactInUseException.class);
        assertThat(registry.fetch(sinkPin)).isPresent();

        deletes.unlinkFromDataSet(logical(secondSet), logical(sinkPin));
        deletes.delete(sinkPin);

        assertThat(registry.fetch(sinkPin)).isEmpty();
    }

    @Test
    @DisplayName("A Data Structure two Data Sets list is deleted and unlinked from both")
    void aDataStructureTwoDataSetsListIsDeletedAndUnlinkedFromBoth() {
        String structurePin = registry.storeDataStructure(
            urns.urn("datastructure", UUID.randomUUID()), dataStructureOf(readingPin), VersionBump.PATCH, null);
        String firstSet = registry.storeDataSet(
            urns.urn("dataset", UUID.randomUUID()), dataSetOf(structurePin), VersionBump.PATCH);
        String secondSet = registry.storeDataSet(
            urns.urn("dataset", UUID.randomUUID()), dataSetOf(structurePin), VersionBump.PATCH);

        deletes.delete(structurePin);

        assertThat(registry.fetch(structurePin)).isEmpty();
        for (String set : List.of(firstSet, secondSet)) {
            assertThat(registry.fetch(logical(set)).orElseThrow().toString())
                .as("the manifest must not list a member that is gone")
                .doesNotContain(logical(structurePin));
        }
    }

    @Test
    @DisplayName("The members of every version belong to the Data Structure")
    void theMembersOfEveryVersionBelongToTheDataStructure() {
        String structureUrn = urns.urn("datastructure", UUID.randomUUID());
        String v1 = registry.storeDataStructure(structureUrn, dataStructureOf(stationPin, readingPin), VersionBump.PATCH, null);
        String v2 = registry.storeDataStructure(structureUrn, dataStructureOf(stationPin), VersionBump.MAJOR, null);

        assertThat(registry.dataStructureMembersOfAnyVersion(v2))
            .as("a member only the superseded version holds belongs to it too")
            .containsExactlyInAnyOrder(logical(stationPin), logical(readingPin));
        assertThat(registry.ownedMemberUrns(v1, "1.0.0"))
            .as("what one version owns is unchanged")
            .containsExactlyInAnyOrder(stationPin, readingPin);
    }

    @Test
    @DisplayName("Removing one member leaves the Data Set's other members reachable")
    void removingOneMemberLeavesTheOtherMembersReachable() {
        String stays = registry.storeMapping(urns.urn("mapping", UUID.randomUUID()), mapping(), VersionBump.PATCH);
        String goes = registry.storeMapping(urns.urn("mapping", UUID.randomUUID()), mapping(), VersionBump.PATCH);
        String dataSetUrn = urns.urn("dataset", UUID.randomUUID());
        registry.storeDataSet(dataSetUrn, dataSetOfMappings(stays, goes), VersionBump.PATCH);

        deletes.delete(goes);

        // Unlinking the deleted member re-stores the manifest under a new version. A membership
        // read that missed that version would report the Data Set as empty and lose the member
        // that is still there.
        assertThat(registry.fetch(stays)).isPresent();
        assertThat(registry.dataSetMemberships(stays)).containsExactly(logical(dataSetUrn));
        assertThat(graph.getDependencies(logical(dataSetUrn)))
            .anyMatch(urn -> logical(urn).equals(logical(stays)));
    }

    private String logical(String urn) {
        return UrnParser.logicalUrn(urn);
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

    private JsonNode schemaWithId(String property, String id) {
        ObjectNode schema = (ObjectNode) schema(property);
        schema.put("$id", urns.urn("element", UUID.fromString(id)));
        return schema;
    }

    private JsonNode mapping() {
        return mapper.readTree("""
            { "title": "Station to Reading", "source": "%s", "target": "%s" }
            """.formatted(stationPin, readingPin));
    }

    /** A pipeline node is a union discriminated by {@code kind}; the ref field follows from it. */
    private JsonNode pipeline(String sourcePin, String sinkPin, String mappingPin) {
        return mapper.readTree("""
            {
              "$schema": "https://civitasconnect.digital/core/pipeline/v1",
              "title": "Weather ingest",
              "nodes": [
                { "id": "read",  "kind": "source",  "sourceRef":  "%s" },
                { "id": "map",   "kind": "mapping", "mappingRef": "%s" },
                { "id": "write", "kind": "sink",    "sinkRef":    "%s" }
              ],
              "edges": [
                { "id": "e1", "source": "read", "target": "map" },
                { "id": "e2", "source": "map",  "target": "write" }
              ]
            }
            """.formatted(sourcePin, mappingPin, sinkPin));
    }

    private JsonNode dataStructure() {
        return dataStructureOf(stationPin, readingPin);
    }

    private JsonNode dataStructureOf(String... elementPins) {
        StringBuilder defs = new StringBuilder();
        for (int i = 0; i < elementPins.length; i++) {
            defs.append(i == 0 ? "" : ",\n        ")
                .append("\"M%d\": { \"$ref\": \"%s\" }".formatted(i, elementPins[i]));
        }
        return mapper.readTree("""
            { "title": "Weather structure", "$defs": { %s } }
            """.formatted(defs));
    }

    private JsonNode dataSource() {
        return mapper.readTree("{\"title\":\"Station feed\",\"element\":\"%s\"}".formatted(stationPin));
    }

    private JsonNode dataSink() {
        return dataSinkFor(readingPin);
    }

    private JsonNode dataSinkFor(String elementPin) {
        return mapper.readTree("{\"title\":\"Reading store\",\"tables\":[{\"name\":\"readings\",\"element\":\"%s\"}]}".formatted(elementPin));
    }

    private JsonNode dataSetOfPipelines(String... pipelinePins) {
        String refs = "\"" + String.join("\",\"", pipelinePins) + "\"";
        return mapper.readTree("""
            { "title": "Weather set", "pipelineRefs": [%s] }
            """.formatted(refs));
    }

    private JsonNode dataSetOfMappings(String... mappingPins) {
        String refs = "\"" + String.join("\",\"", mappingPins) + "\"";
        return mapper.readTree("""
            { "title": "Weather set", "mappingRefs": [%s] }
            """.formatted(refs));
    }

    private JsonNode dataSetOfSinks(String... sinkPins) {
        String refs = "\"" + String.join("\",\"", sinkPins) + "\"";
        return mapper.readTree("""
            { "title": "Weather set", "dataSinkRefs": [%s] }
            """.formatted(refs));
    }

    private JsonNode dataSetOf(String... structurePins) {
        String refs = structurePins.length == 0
            ? ""
            : "\"" + String.join("\",\"", structurePins) + "\"";
        return mapper.readTree("""
            { "title": "Weather set", "datastructureRefs": [%s] }
            """.formatted(refs));
    }
}
