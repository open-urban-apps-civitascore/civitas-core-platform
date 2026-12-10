package de.civitascore.modelforge.persistence.postgres;

import tools.jackson.databind.JsonNode;
import de.civitascore.modelforge.urn.UrnParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Per-artifact-type extraction of the durable reference edges that get persisted into
 * {@code model_forge.artifact_reference}. Each artifact type keeps its cross-references in different
 * places, so extraction is type-specific:
 *
 * <ul>
 *   <li><b>Element</b> — CORE-URN {@code $ref}s (JSON Schema) / {@code xs:import}s (XSD) /
 *       concrete {@code x-core-ref} association targets, supplied already-collected as a
 *       {@code Set} ({@link #schemaRefs}/{@link #xsdImportRefs}/{@link #associationRefs}).</li>
 *   <li><b>Mapping</b> — {@code source} / {@code target} ({@link #mappingRefs}).</li>
 *   <li><b>Pipeline</b> — each node's reference field: {@code sourceRef} / {@code sinkRef} /
 *       {@code mappingRef} / an enrich node's {@code lookupSourceRef}, and a sink node's
 *       {@code element} ({@link #pipelineRefs}).</li>
 *   <li><b>DataStructure</b> — its member {@code $ref}s: a {@code $defs} library of URN-{@code $ref}s,
 *       plus an optional root {@code $ref} (and a legacy {@code elementRefs} array) ({@link #dataStructureRefs}).</li>
 *   <li><b>DataSet</b> — all {@code *Refs} arrays ({@link #dataSetRefs}).</li>
 *   <li><b>DataSource / DataSink</b> — the {@code element} fields describing the payload format
 *       or the rows of each table ({@link #dataSourceRefs}/{@link #dataSinkRefs}).</li>
 * </ul>
 *
 * <p>All references are stored verbatim (a pinned {@code …:version} or the {@code …:latest} token);
 * resolution to a concrete version happens on read. Only well-formed CORE URNs are kept — a blank
 * or non-URN value is skipped rather than persisted as a dangling edge.
 *
 * <p>Package-private and dependency-free (pure {@code JsonNode} → {@link ReferenceRow}) so the
 * per-type derivations can be unit-tested without a database.
 */
final class ReferenceExtraction {

    // ── Reference-graph edge types (values land in model_forge.artifact_reference.reference_type) ──
    static final String MAPPING_SOURCE     = "mapping-source";
    static final String MAPPING_TARGET     = "mapping-target";
    static final String DATASOURCE_ELEMENT = "datasource-element";
    static final String DATASINK_ELEMENT   = "datasink-element";
    static final String SINK_NODE_ELEMENT  = "sink-node-element";
    static final String ASSOCIATION_REF    = "association-ref";

    private ReferenceExtraction() {}

    /** Element JSON Schema {@code $ref}s (already collected) → schema-ref edges. */
    static List<ReferenceRow> schemaRefs(Set<String> refs) {
        return typedRefs(refs, "schema-ref");
    }

    /** Element {@code x-core-ref} association (foreign-key) targets → association-ref edges —
     *  the by-reference counterpart to {@link #schemaRefs}'s by-value {@code $ref} edges. */
    static List<ReferenceRow> associationRefs(Set<String> targets) {
        return typedRefs(targets, ASSOCIATION_REF);
    }

    /** Element XSD {@code xs:import}s (already collected) → xsd-import edges. */
    static List<ReferenceRow> xsdImportRefs(Set<String> refs) {
        return typedRefs(refs, "xsd-import");
    }

    private static List<ReferenceRow> typedRefs(Set<String> refs, String type) {
        if (refs == null) return List.of();
        List<ReferenceRow> rows = new ArrayList<>();
        int i = 0;
        for (String u : refs) {
            if (UrnParser.isUrn(u)) rows.add(new ReferenceRow(u, type, null, i++));
        }
        return rows;
    }

    /** {@code source} / {@code target} of a Mapping document → mapping-source / mapping-target. */
    static List<ReferenceRow> mappingRefs(JsonNode m) {
        List<ReferenceRow> rows = new ArrayList<>();
        addRef(rows, m.path("source").asText(null), MAPPING_SOURCE, null, 0);
        addRef(rows, m.path("target").asText(null), MAPPING_TARGET, null, 1);
        return rows;
    }

    /**
     * A DataSource's {@code element} field and the {@code element} of each of its API calls → the Elements describing their payload formats.
     * The edge of an API call carries the id of the call as its name.
     */
    static List<ReferenceRow> dataSourceRefs(JsonNode s) {
        List<ReferenceRow> rows = new ArrayList<>();
        addRef(rows, s.path("element").asText(null), DATASOURCE_ELEMENT, null, 0);
        int i = 1;
        for (JsonNode call : s.path("apiCalls")) {
            addRef(rows, call.path("element").asText(null), DATASOURCE_ELEMENT, call.path("id").asText(null), i++);
        }
        return rows;
    }

    /**
     * The {@code element} of each table and each entity type of a DataSink → the Element describing
     * its rows or entities. The edge carries the table name or the entity type as its name.
     */
    static List<ReferenceRow> dataSinkRefs(JsonNode s) {
        List<ReferenceRow> rows = new ArrayList<>();
        int i = 0;
        for (JsonNode table : s.path("tables")) {
            addRef(rows, table.path("element").asText(null), DATASINK_ELEMENT, table.path("name").asText(null), i++);
        }
        for (JsonNode entityType : s.path("entityTypes")) {
            addRef(rows, entityType.path("element").asText(null), DATASINK_ELEMENT, entityType.path("entityType").asText(null), i++);
        }
        return rows;
    }

    /** {@code nodes[]} of a Pipeline document → one pipeline-node edge per node reference field. */
    static List<ReferenceRow> pipelineRefs(JsonNode p) {
        JsonNode nodes = p.path("nodes");
        if (!nodes.isArray()) return List.of();
        List<ReferenceRow> rows = new ArrayList<>();
        int i = 0;
        for (JsonNode node : nodes) {
            String kind = node.path("kind").asText(null);
            // Node kinds and their x-core-ref field, per pipeline.schema.json. An enrich node
            // references a DataSource via lookupSourceRef — omitting it would drop that edge.
            String refField = switch (kind == null ? "" : kind) {
                case "source"  -> "sourceRef";
                case "sink"    -> "sinkRef";
                case "mapping" -> "mappingRef";
                case "enrich"  -> "lookupSourceRef";
                default         -> null;
            };
            if (refField != null) addRef(rows, node.path(refField).asText(null), "pipeline-node", kind, i++);
            // A sink node writing into a FROST or NGSI-LD storage names the structure it writes; the
            // edge keeps that version in use.
            if ("sink".equals(kind)) {
                addRef(rows, node.path("element").asText(null), SINK_NODE_ELEMENT, node.path("id").asText(null), i++);
            }
        }
        return rows;
    }

    /**
     * The DataSet manifest's {@code *Refs} arrays → uniform {@code dataset-ref} membership edges (one
     * per member), the member kind carried in {@code referenceName}. Uniform typing lets the deletion
     * policy count a member's DataSet memberships independently of non-DataSet references (see the
     * deletion-policy concept): a {@code dataset-ref} in-edge means "member of this DataSet".
     */
    static final String DATASET_REF = "dataset-ref";

    static List<ReferenceRow> dataSetRefs(JsonNode manifest) {
        List<ReferenceRow> rows = new ArrayList<>();
        int[] i = {0};
        addArrayRefs(rows, manifest.path("datastructureRefs"), DATASET_REF, "datastructure", i);
        addArrayRefs(rows, manifest.path("mappingRefs"),       DATASET_REF, "mapping",       i);
        addArrayRefs(rows, manifest.path("pipelineRefs"),      DATASET_REF, "pipeline",      i);
        addArrayRefs(rows, manifest.path("dataSourceRefs"),    DATASET_REF, "datasource",    i);
        addArrayRefs(rows, manifest.path("dataSinkRefs"),      DATASET_REF, "datasink",      i);
        addArrayRefs(rows, manifest.path("dashboardRefs"),     DATASET_REF, "dashboard",    i);
        return rows;
    }

    /**
     * A DataStructure's member Element {@code $ref}s → datastructure-ref edges. A DataStructure is a
     * JSON-Schema {@code $defs} library of URN-{@code $ref}s (no root shape): each {@code $defs.*.$ref}
     * is a member Element URN.
     */
    static List<ReferenceRow> dataStructureRefs(JsonNode manifest) {
        List<ReferenceRow> rows = new ArrayList<>();
        JsonNode defs = manifest.path("$defs");
        if (defs.isObject()) {
            int i = 0;
            for (JsonNode def : defs) {
                addRef(rows, def.path("$ref").asText(null), "datastructure-ref", "element", i++);
            }
        }
        return rows;
    }

    private static void addArrayRefs(List<ReferenceRow> rows, JsonNode array, String type, String name, int[] i) {
        if (!array.isArray()) return;
        for (JsonNode n : array) addRef(rows, n.asText(null), type, name, i[0]++);
    }

    private static void addRef(List<ReferenceRow> rows, String urn, String type, String name, int sort) {
        // Store the reference verbatim (pinned version or :latest); resolution happens on read.
        if (UrnParser.isUrn(urn)) rows.add(new ReferenceRow(urn, type, name, sort));
    }
}
