package de.civitascore.modelforge.application;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import de.civitascore.modelforge.contract.ArtifactKind;
import de.civitascore.modelforge.contract.Diagnostic;
import de.civitascore.modelforge.contract.DiagnosticSeverity;
import de.civitascore.modelforge.contract.VersionBump;
import de.civitascore.modelforge.core.port.RemoteSchemaRepository;
import de.civitascore.modelforge.graph.DependencyGraphService;
import de.civitascore.modelforge.graph.SchemaRefExtractor;
import de.civitascore.modelforge.core.port.ArtifactRegistry;
import de.civitascore.modelforge.core.port.VersionAssignment;
import de.civitascore.modelforge.urn.UrnParser;
import de.civitascore.modelforge.urn.UrnService;
import de.civitascore.modelforge.validation.CoreSchemaValidator;
import de.civitascore.modelforge.validation.ModelValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Handles all Element import operations: JSON Schema, XSD, bulk import, and data validation.
 *
 * <p>Extracted from the former {@code ModelForgeService} to give each concern its own class.
 */
public class SchemaImportService {

    private static final Logger log = LoggerFactory.getLogger(SchemaImportService.class);

    private final ModelValidator           validator;
    private final ObjectMapper             mapper;
    private final ArtifactRegistry           registry;
    private final UrnService               urns;
    private final SchemaRefExtractor       refExtractor;
    private final DependencyGraphService   graph;
    private final ReferenceExistenceValidator refExistence;
    private final RemoteSchemaRepository   remoteFetcher;
    private final CoreSchemaValidator      coreSchemaValidator;
    private final RemoteRefResolver        remoteRefResolver;
    private final VersionDeletion      versionDeletion;

    public SchemaImportService(ModelValidator validator,
                               ObjectMapper mapper,
                               ArtifactRegistry registry,
                               UrnService urns,
                               SchemaRefExtractor refExtractor,
                               DependencyGraphService graph,
                               ReferenceExistenceValidator refExistence,
                               RemoteSchemaRepository remoteFetcher,
                               CoreSchemaValidator coreSchemaValidator,
                               ElementCommandService artifacts) {
        this.validator      = validator;
        this.mapper         = mapper;
        this.registry       = registry;
        this.urns           = urns;
        this.refExtractor   = refExtractor;
        this.graph          = graph;
        this.refExistence   = refExistence;
        this.remoteFetcher  = remoteFetcher;
        this.coreSchemaValidator = coreSchemaValidator;
        this.remoteRefResolver = new RemoteRefResolver(remoteFetcher, mapper);
        this.versionDeletion = new VersionDeletion(registry, graph, artifacts);
    }

    // ── Import ────────────────────────────────────────────────────────────────

    /**
     * Validates a JSON Schema and stores every Element (splitting {@code $defs}) in the registry,
     * plus the automatic DataStructure grouping. Composition into a DataSet is the caller's
     * concern (via {@code saveArtifact}); the import performs no DataSet linking.
     */
    public SchemaImportResult importSchema(SchemaImportRequest req) {
        return importSchema(req, Set.of());
    }

    /**
     * Import variant that additionally treats {@code alsoAvailableLogicalUrns} as present
     * foreign-key targets. Used by the startup bootstrap so a concrete {@code x-core-ref}
     * reference between files in the same corpus resolves regardless of import order — the
     * existence check then sees the whole corpus, not only the elements of the current file.
     */
    public SchemaImportResult importSchema(SchemaImportRequest req, Set<String> alsoAvailableLogicalUrns) {
        String explicitVersion = req.preserveVersion() ? req.version() : null;
        if (explicitVersion != null && !UrnParser.isVersion(explicitVersion)) {
            return importError("invalid-version",
                "Version '" + explicitVersion + "' is not a valid version (expected e.g. 1.0, 6.0, or 1.0.0).");
        }

        JsonNode schema = req.schema();
        if (schema == null) {
            return importError("schema-missing", "Import request must contain a JSON Schema in 'schema'.");
        }

        List<Diagnostic> schemaDiags = validator.validateSchema(schema);
        if (schemaDiags.stream().anyMatch(d -> d.severity() == DiagnosticSeverity.ERROR)) {
            return new SchemaImportResult(null, schemaDiags);
        }

        String schemaTitle = schema.path("title").asText(null);
        String safeTitle   = elementKeyOf(schemaTitle, UUID.randomUUID().toString());

        // When the root's $id is a :datastructure: URN, the caller intends the document to BE a
        // DataStructure — one artifact that holds its own shape + styles and *contains* its $defs
        // Elements — rather than a separate root Element grouped by an auto-created DataStructure.
        // dsRootUrn drives that fold; null preserves the classic Element/XSD/flat import verbatim.
        String dsRootUrn = dataStructureRootUrn(schema);
        // The grouping keeps only these keywords, so overwriting it with any other would drop
        // content; a new version may still turn such a document into a root Element.
        if (req.overwriteVersion() != null
                && (dsRootUrn == null || !GROUPING_KEYWORDS.containsAll(schema.propertyNames()))) {
            return importError("overwrite-needs-defs-library",
                "Only a $defs library replaces a stored Data Structure version; "
                + "move the root schema into $defs and point the top-level $ref at it.");
        }
        ImportModel built = buildElements(schema, safeTitle, schemaTitle, dsRootUrn);
        ObjectNode elements = built.elements();

        // Registry-aware existence check: every concrete x-core-ref foreign-key target must
        // resolve to an existing artifact, or be one of the elements imported in this request
        // (importedLogicalUrns) or its wider corpus (alsoAvailableLogicalUrns, e.g. a bootstrap batch).
        Set<String> availableTargets = new HashSet<>(importedLogicalUrns(elements));
        availableTargets.addAll(alsoAvailableLogicalUrns);
        List<Diagnostic> refDiags = refExistence.checkForeignKeys(schema, availableTargets);
        if (!refDiags.isEmpty()) {
            return new SchemaImportResult(null, refDiags);
        }

        // Validate the DataStructure against datastructure.schema.json BEFORE storing anything: its
        // `$defs` member pattern enforces that every member is an Element URN, and (for a folded
        // datastructure-root) that its own `$id` is a :datastructure: URN. Failing here, up front,
        // keeps a malformed grouping from persisting any half-imported Elements.
        //
        // Selected by kind, not by `$schema`: a DataStructure declares the JSON-Schema meta-schema,
        // which the `$schema`-driven overload cannot map to a CORE schema.
        ObjectNode dataStructure = built.dataStructure();
        if (dataStructure != null) {
            List<Diagnostic> dataStructureDiags =
                coreSchemaValidator.validate(ArtifactKind.DATA_STRUCTURE, dataStructure);
            if (!dataStructureDiags.isEmpty()) {
                return new SchemaImportResult(null, dataStructureDiags);
            }
        }

        // The registry assigns the versions inside the write and returns the pins; the ROOT
        // element's pin (first entry, by construction) is carried through so the facade can
        // return it — and every sibling Element's pin, for importedResourceIds — verbatim,
        // without any read-back.
        // One transaction for the whole import: every Element plus the grouping manifest commit
        // together, so a member rejected mid-way cannot leave its predecessors persisted and
        // ungrouped — an orphan set no re-run could repair, because the write is idempotent per URN.
        List<String> pins = new ArrayList<>();
        List<PendingGraphNode> pendingNodes = new ArrayList<>();
        Map<String, String> pinByLogical = new LinkedHashMap<>();
        String dataStructurePin = registry.inTransaction(() -> {
            // The grouping before its members, the order every write of a folded Data Structure takes.
            if (dsRootUrn != null) {
                registry.lockForWrite(dsRootUrn);
            }
            Map<String, String> heldMembers = req.overwriteVersion() == null ? Map.of()
                : heldMemberPins(dsRootUrn, req.overwriteVersion());
            pins.addAll(storeElementsInRegistry(
                elements, explicitVersion, req.bump(), heldMembers, pendingNodes, pinByLogical));
            if (dataStructure == null) return null;
            repinMemberRefs(dataStructure, pinByLogical, req.keepsRootRefForm());
            if (req.overwriteVersion() == null) {
                return storeDataStructureManifest(dataStructure,
                    new VersionAssignment.Bump(req.bump(), req.bumpFromVersion(), req.alwaysAddsVersion()),
                    pendingNodes);
            }
            List<String> exclusiveMembers = registry.exclusivelyOwnedMemberVersions(
                List.of(UrnParser.withVersion(dsRootUrn, req.overwriteVersion())));
            String overwritten = storeDataStructureManifest(dataStructure,
                new VersionAssignment.Overwrite(req.overwriteVersion()), pendingNodes);
            Set<String> dropped = new LinkedHashSet<>(exclusiveMembers);
            registry.ownedMemberUrns(dsRootUrn, req.overwriteVersion()).forEach(dropped::remove);
            versionDeletion.deleteFreedMembers(dsRootUrn, dropped);
            return overwritten;
        });
        // The dependency graph is in-memory and is not rolled back, so it is published only once the
        // durable write has committed — otherwise a rolled-back import leaves phantom nodes behind.
        registry.afterCommit(() -> pendingNodes.forEach(node -> node.publish(graph)));

        // For a folded datastructure-root the DataStructure IS the model, so its pin is the root
        // (→ version.model_urn); otherwise the root Element's pin (first entry) is the root, as before.
        String rootPin = (dsRootUrn != null && dataStructurePin != null)
            ? dataStructurePin
            : pins.getFirst();
        return new SchemaImportResult(rootPin, pins, List.of());
    }

    public SchemaImportResult importXsd(XsdImportRequest command) {
        String name = command.name();
        String version = command.version();
        String xsdContent = command.xsdContent();
        String urn = command.artifactId();
        if (name == null || name.isBlank()) {
            return importError("name-missing", "XSD import requires a non-empty name.");
        }
        if (xsdContent == null || xsdContent.isBlank()) {
            return importError("content-missing", "XSD import requires non-empty XML content.");
        }
        if (version != null && !version.isBlank() && !UrnParser.isVersion(version)) {
            return importError("invalid-version",
                "Version '" + version + "' is not a valid version (expected e.g. 1.0, 6.0, or 1.0.0).");
        }
        // Refused here so the caller gets a diagnostic, not the registry's exception from requireUrn.
        if (!UrnParser.isUrn(urn)) {
            return importError("invalid-artifact-id",
                "Artifact id '" + urn + "' is not a CORE URN (expected "
                    + "urn:core:<scope>:<owner>:<type>:<domain>:<uuid>"
                    + " with an optional :<version>).");
        }
        Set<String> importRefs =
            Optional.ofNullable(registry.extractImportRefs(xsdContent)).orElse(Set.of());
        // Store first, then register the graph node — so a failed/​rejected store (XXE guard,
        // integrity → 400) never leaves a phantom node/edge behind. Register under the
        // registry-assigned pin, not the pre-write urn — a caller-supplied artifactId/version may
        // not match what MF actually assigns (always 1.0.0 for a brand-new artifact unless
        // preserveVersion opts into adopting it verbatim), which would otherwise orphan the graph
        // node once a rebuild re-syncs from the durable registry.
        String explicitVersion = command.preserveVersion() && version != null && !version.isBlank() ? version : null;
        String pin = registry.storeXsdElement(urn, xsdContent, importRefs, explicitVersion);
        registry.nameArtifact(pin != null ? pin : urn, name);
        String node = pin != null ? pin : urn;
        registry.afterCommit(() -> graph.register(node, importRefs));

        // The write itself assigned the version; return its pin (fall back to the import URN
        // only when no pin is available, e.g. a test double).
        return new SchemaImportResult(pin != null ? pin : urn, List.of());
    }

    /**
     * Fetches a JSON Schema from a public {@code url} server-side (so the browser avoids CORS) and
     * imports it. The URL is SSRF-checked and fetched without following redirects; a malformed body
     * or unsafe URL surfaces as HTTP 400, an unreachable host as HTTP 502.
     *
     * <p><strong>Callers must supply a host they control.</strong> The SSRF check resolves the host
     * once, and the HTTP client resolves it again on connect, so an untrusted hostname can still be
     * rebound between the two. Today the only caller is {@code SmartDataModelsService}, which
     * substitutes character-restricted path segments into a fixed host. Accepting a caller-supplied
     * hostname here needs connection-level pinning first — see {@code RemoteSchemaFetcher}.
     */
    /**
     * As {@link #importFromUrl(String)}, but derives the imported artifact's identity from
     * {@code stableKey} — the upstream's own identifier — instead of minting a random UUID.
     * Re-importing the same upstream artifact therefore resolves to the same logical URN, so the
     * registry either recognises it as unchanged or versions it, rather than creating a duplicate.
     * Same reasoning as the xRepository import, which derives from the standard's identifier.
     *
     * <p>The members' identities derive from the document's, so a re-import is idempotent per
     * member as well.
     *
     * @param stableKey an identifier that names the same upstream artifact across imports and is
     *     unique across upstreams — include the source, e.g. {@code smart-data-models:Weather/…}
     */
    public SchemaImportResult importFromUrl(String url, String stableKey) {
        JsonNode schema = remoteRefResolver.inlineRemoteRefs(remoteFetcher.fetchJson(url));
        return importSchema(new SchemaImportRequest(stampDerivedId(schema, stableKey)));
    }

    /**
     * Stamps a deterministic CORE URN as the document's {@code $id} so the import treats it as an
     * authoritative identity. A document that already carries a CORE URN keeps it — the caller's
     * identity wins over a derived one.
     */
    private JsonNode stampDerivedId(JsonNode schema, String stableKey) {
        if (schema == null || !schema.isObject()) return schema;
        if (UrnParser.isUrn(schema.path("$id").asText(null))) return schema;
        ObjectNode copy = (ObjectNode) schema.deepCopy();
        copy.put("$id", urns.element(UrnParser.deriveId(stableKey)));
        return copy;
    }

    public SchemaImportResult importFromUrl(String url) {
        JsonNode schema = remoteRefResolver.inlineRemoteRefs(remoteFetcher.fetchJson(url));
        return importSchema(new SchemaImportRequest(schema));
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    /** JSON Schema keywords that give a document a shape of its own (as opposed to being a pure
     *  {@code $defs} container — see {@link #hasOwnShape}). */
    private static final List<String> OWN_SHAPE_KEYWORDS = List.of(
        "type", "properties", "required", "$ref", "allOf", "oneOf", "anyOf", "enum", "const",
        "items", "additionalProperties", "patternProperties", "not");

    /** The top-level keywords {@link #buildDataStructureContent} carries into a folded grouping. */
    static final Set<String> GROUPING_KEYWORDS =
        Set.of("$schema", "$id", "title", "$defs", "$ref", "x-ui-styles");

    /** The Elements to store plus the DataStructure grouping — the folded datastructure-root content
     *  when the root is a DataStructure, or the classic auto-created manifest otherwise. */
    private record ImportModel(ObjectNode elements, ObjectNode dataStructure) {}

    /**
     * The DataStructure URN a root carries when the caller intends the document to BE a DataStructure
     * (its {@code $id} is a {@code :datastructure:} URN) rather than a root Element. Drives the fold in
     * {@link #buildElements}/{@link #buildDataStructureContent}; {@code null} for an Element/XSD/flat
     * root, preserving the classic element-root import.
     */
    private static String dataStructureRootUrn(JsonNode schema) {
        String id = schema.path("$id").asText(null);
        return UrnParser.isUrn(id) && "datastructure".equals(UrnParser.artifactTypeFromUrn(id))
            ? UrnParser.logicalUrn(id) : null;
    }

    private ImportModel buildElements(JsonNode schema, String safeTitle, String schemaTitle, String dsRootUrn) {
        ObjectNode elements = mapper.createObjectNode();
        JsonNode defs = schema.path("$defs");

        if (!defs.isObject() || defs.isEmpty()) {
            if (dsRootUrn != null) {
                // A DataStructure root with no $defs classes: no member Elements, just the grouping —
                // which still carries the root's own shape + styles.
                return new ImportModel(elements, buildDataStructureContent(schema, Map.of(), dsRootUrn, schemaTitle));
            }
            // Flat schema (no $defs): the whole schema is one Element.
            ObjectNode flat = buildFlatElement(schema, schemaTitle);
            elements.set(safeTitle, flat);
            return new ImportModel(elements, buildDataStructureManifest(elements, schemaTitle, safeTitle));
        }

        // The root's URN is resolved first: every def's URN derives from its UUID, and the de-dup
        // reserves it.
        boolean rootIsExplicit = UrnParser.isUrn(schema.path("$id").asText(null));
        String rootUrn = UrnParser.logicalUrn(rootIsExplicit
            ? schema.path("$id").asText()
            : urns.mintElement());
        // A DataStructure member that is a bare reference names an Element already stored, the
        // form the DataStructure itself is stored in. Splitting it out would store a new version
        // of that Element whose content is a reference to its own previous version.
        Map<String, String> referencedMembers = dsRootUrn != null ? bareReferences(defs) : Map.of();
        ObjectNode ownDefs = ((ObjectNode) defs).deepCopy();
        referencedMembers.keySet().forEach(ownDefs::remove);
        Map<String, String> defUrns = new LinkedHashMap<>(mapDefUrns(ownDefs, rootUrn));
        defUrns.putAll(referencedMembers);
        defs = ownDefs;

        // A document with no shape of its own (no type/properties/$ref/composition keyword — just
        // metadata and $defs) is a pure container: the DataStructure grouping its defs, not an
        // Element in its own right. A datastructure-root (dsRootUrn != null) is likewise not extracted
        // as a root Element — its shape belongs to the DataStructure artifact itself (see
        // buildDataStructureContent). Only a plain Element root with its own shape becomes an Element.
        if (hasOwnShape(schema) && dsRootUrn == null) {
            ObjectNode root = buildRootElement(schema, defUrns, rootUrn, schemaTitle);
            elements.set(safeTitle, root);
        }

        defs.properties().forEach(e -> {
            ObjectNode def = buildDefElement(e.getKey(), e.getValue(), defUrns);
            // Map keys are display names — disambiguate instead of dropping, so every
            // def survives even when its key collides with the root's.
            elements.set(uniqueElementKey(elements, e.getKey()), def);
        });

        ObjectNode dataStructure = dsRootUrn != null
            ? buildDataStructureContent(schema, defUrns, dsRootUrn, schemaTitle)
            : buildDataStructureManifest(elements, schemaTitle, safeTitle);
        return new ImportModel(elements, dataStructure);
    }

    /**
     * The DataStructure artifact for a datastructure-rooted import. A DataStructure is a JSON-Schema
     * {@code $defs} library of URN-{@code $ref}s with NO inline root shape: one {@code $defs} entry per
     * member Element, whose value is a {@code $ref} to that Element's CORE URN (the Elements themselves
     * are split out and stored separately; bundle/inline re-embed/resolve them on read). An OPTIONAL
     * top-level {@code $ref} (rewritten from an incoming {@code "#/$defs/<Name>"} pointer or already a
     * URN) designates one member as the root shape, so a root-shaped schema can be derived for clients
     * that need one. The {@code x-ui-styles} diagram is carried verbatim. The document keeps the
     * standard JSON-Schema {@code $id}/{@code $defs} form so it is a usable schema library, identified
     * as a DataStructure by its {@code $id} URN type.
     */
    private ObjectNode buildDataStructureContent(JsonNode schema, Map<String, String> defUrns,
                                                 String dsRootUrn, String schemaTitle) {
        ObjectNode content = mapper.createObjectNode();
        content.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        content.put("$id", dsRootUrn);
        if (schemaTitle != null) content.put("title", schemaTitle);
        ObjectNode defs = content.putObject("$defs");
        defUrns.forEach((defKey, elementUrn) -> defs.putObject(defKey).put("$ref", elementUrn));
        // Optional root shape: a top-level $ref designating one member (local "#/$defs/<Name>" → member
        // URN, or already a URN). Its target is a $defs member, so it needs no separate graph edge.
        JsonNode rootRef = schema.path("$ref");
        if (rootRef.isTextual()) {
            content.put("$ref", localDefTarget(rootRef.asText(), defUrns));
        }
        if (schema.has("x-ui-styles")) {
            content.set("x-ui-styles", schema.get("x-ui-styles").deepCopy());
        }
        return content;
    }

    /** The bare member references among the {@code $defs} entries, keyed by entry. */
    private static Map<String, String> bareReferences(JsonNode defs) {
        Map<String, String> references = new LinkedHashMap<>();
        defs.properties().forEach(e -> {
            String ref = bareReference(e.getValue());
            if (ref != null) {
                references.put(e.getKey(), ref);
            }
        });
        return references;
    }

    /**
     * The CORE URN a {@code $defs} entry refers to when the entry is only a {@code $ref} to it, else
     * {@code null}.
     */
    static String bareReference(JsonNode member) {
        JsonNode ref = member.path("$ref");
        return member.size() == 1 && ref.isTextual() && UrnParser.isUrn(ref.asText()) ? ref.asText() : null;
    }

    /** Resolve a {@code "#/$defs/<Name>"} pointer to the member Element's CORE URN; a value that is
     *  already a URN (or an unknown pointer) is returned verbatim. */
    private static String localDefTarget(String ref, Map<String, String> defUrns) {
        if (ref != null && ref.startsWith("#/$defs/")) {
            String urn = defUrns.get(ref.substring("#/$defs/".length()));
            if (urn != null) return urn;
        }
        return ref;
    }

    /**
     * Whether the document is a {@code $defs} library: one that names itself a DataStructure, or one
     * with no shape of its own beyond a top-level {@code $ref} — a {@code "#/$defs/<key>"} pointer or
     * a member's CORE URN, either of which only designates the root member.
     */
    static boolean isDefsLibrary(JsonNode schema) {
        if (!(schema instanceof ObjectNode object)) return false;
        if (dataStructureRootUrn(object) != null) return true;
        String rootRef = object.path("$ref").asText("");
        if (rootRef.startsWith("#/$defs/") || UrnParser.isUrn(rootRef)) {
            ObjectNode withoutRootPointer = object.deepCopy();
            withoutRootPointer.remove("$ref");
            return !hasOwnShape(withoutRootPointer);
        }
        return !hasOwnShape(object);
    }

    private static boolean hasOwnShape(JsonNode schema) {
        for (String keyword : OWN_SHAPE_KEYWORDS) {
            if (schema.has(keyword)) return true;
        }
        return false;
    }

    /** Flat schema → a single Element, with $id/title backfilled when absent. */
    private ObjectNode buildFlatElement(JsonNode schema, String schemaTitle) {
        ObjectNode s = (ObjectNode) schema.deepCopy();
        String authored = s.path("$id").asText(null);
        s.put("$id", UrnParser.logicalUrn(
            UrnParser.isUrn(authored) ? authored : urns.mintElement()));
        if (!s.has("title") && schemaTitle != null)
            s.put("title", schemaTitle);
        return s;
    }

    /**
     * The root Element of a $defs schema: the schema body with its
     * {@code "#/$defs/<Name>"} references rewritten to CORE URNs (so the extracted
     * entities reference each other globally — resolvable in views, producing
     * dependency-graph edges) and the now-redundant {@code $defs} block dropped.
     * {@code $id} and {@code title} are backfilled when the schema omits them.
     */
    private ObjectNode buildRootElement(JsonNode schema, Map<String, String> defUrns,
                                          String rootUrn, String schemaTitle) {
        ObjectNode root = dropRedundantDefs((ObjectNode) rewriteLocalDefRefs(schema, defUrns));
        String authored = root.path("$id").asText(null);
        root.put("$id", UrnParser.isUrn(authored) ? UrnParser.logicalUrn(authored) : rootUrn);
        if (!root.has("title") && schemaTitle != null)
            root.put("title", schemaTitle);
        return root;
    }

    /** A single {@code $defs} entry as its own Element, with local refs rewritten. */
    private ObjectNode buildDefElement(String defKey, JsonNode def, Map<String, String> defUrns) {
        ObjectNode s = (ObjectNode) rewriteLocalDefRefs(def, defUrns);
        s.put("$id", defUrns.get(defKey));
        if (!s.has("title")) s.put("title", defKey);
        return s;
    }

    /**
     * Map each top-level {@code $defs} key to the URN its extracted Element will carry.
     * A definition that already declares its own CORE-URN {@code $id} keeps it. Otherwise the
     * def's URN derives from the root's UUID and the def key, so a re-imported def keeps its
     * identity and is versioned, not duplicated. URNs are de-duplicated against each other
     * <em>and</em> against the root schema's URN — comparison is on the logical (version-free)
     * form because the logical URN is the registry artifact ID, so two URNs differing only in
     * version would still collapse onto the same artifact.
     */
    private Map<String, String> mapDefUrns(JsonNode defs, String reservedRootUrn) {
        Map<String, String> defUrns = new LinkedHashMap<>();
        Set<String> usedLogical = new HashSet<>();
        usedLogical.add(UrnParser.logicalUrn(reservedRootUrn));
        // Pass 1: reserve URNs of defs that bring their own CORE-URN $id — but only when the
        // logical URN is still free. A def whose explicit $id collides with the reserved root URN
        // (or an earlier def's $id) is left for pass 2; this mirrors pass 2's de-dup so a def can
        // never silently mint another version of an already-claimed artifact (URN-collision /
        // identity-confusion hardening).
        defs.properties().forEach(e -> {
            String ownId = e.getValue().path("$id").asText(null);
            if (UrnParser.isUrn(ownId) && !usedLogical.contains(UrnParser.logicalUrn(ownId))) {
                defUrns.put(e.getKey(), UrnParser.logicalUrn(ownId));
                usedLogical.add(UrnParser.logicalUrn(ownId));
            }
        });
        // Pass 2: derive the remaining defs from the root. A def whose derived URN an explicit $id
        // from pass 1 already holds gets a minted one.
        UUID rootId = UrnParser.idFromUrn(reservedRootUrn);
        defs.properties().forEach(e -> {
            if (!defUrns.containsKey(e.getKey())) {
                String derived = urns.member(rootId, e.getKey());
                String urn = usedLogical.contains(derived)
                    ? UrnParser.logicalUrn(urns.mintElement())
                    : derived;
                defUrns.put(e.getKey(), urn);
                usedLogical.add(urn);
            }
        });
        return defUrns;
    }

    /** Pick an elements-map key that is not taken yet, appending a numeric suffix on collision. */
    private static String uniqueElementKey(ObjectNode elements, String preferred) {
        if (!elements.has(preferred)) return preferred;
        int i = 2;
        while (elements.has(preferred + "-" + i)) i++;
        return preferred + "-" + i;
    }

    /**
     * Deep-copy {@code node}, replacing every exact {@code "#/$defs/<Name>"} reference with the
     * URN from {@code defUrns}. Sub-path pointers ({@code "#/$defs/<Name>/..."}) and refs to
     * unknown names are left unchanged.
     */
    private JsonNode rewriteLocalDefRefs(JsonNode node, Map<String, String> defUrns) {
        if (node == null || node.isNull() || node.isMissingNode()) return node;
        if (node.isObject()) {
            ObjectNode copy = mapper.createObjectNode();
            node.properties().forEach(e -> {
                if ("$ref".equals(e.getKey()) && e.getValue().isTextual()) {
                    String urn = defUrns.get(wholeDefName(e.getValue().asText()));
                    if (urn != null) copy.put("$ref", urn);
                    else copy.set("$ref", e.getValue());
                } else {
                    copy.set(e.getKey(), rewriteLocalDefRefs(e.getValue(), defUrns));
                }
            });
            return copy;
        }
        if (node.isArray()) {
            ArrayNode arr = mapper.createArrayNode();
            node.forEach(child -> arr.add(rewriteLocalDefRefs(child, defUrns)));
            return arr;
        }
        return node;
    }

    /** Def name iff {@code ref} is exactly {@code "#/$defs/<name>"} (no sub-path), else {@code null}. */
    private static String wholeDefName(String ref) {
        if (ref == null || !ref.startsWith("#/$defs/")) return null;
        String rest = ref.substring("#/$defs/".length());
        if (rest.isEmpty() || rest.indexOf('/') >= 0) return null; // empty or sub-path pointer
        return rest.replace("~1", "/").replace("~0", "~");          // JSON Pointer unescape
    }

    /** Drop the top-level {@code $defs} block when no {@code "#/$defs/"} pointer survives outside it. */
    private ObjectNode dropRedundantDefs(ObjectNode root) {
        if (!root.has("$defs")) return root;
        ObjectNode without = (ObjectNode) root.deepCopy();
        without.remove("$defs");
        return containsLocalDefsRef(without) ? root : without;
    }

    /** Whether the subtree still contains any {@code "#/$defs/"} JSON-Pointer reference. */
    private static boolean containsLocalDefsRef(JsonNode node) {
        if (node == null) return false;
        if (node.isObject()) {
            JsonNode ref = node.get("$ref");
            if (ref != null && ref.isTextual() && ref.asText().startsWith("#/$defs/")) return true;
            for (JsonNode child : node) if (containsLocalDefsRef(child)) return true;
            return false;
        }
        if (node.isArray()) {
            for (JsonNode child : node) if (containsLocalDefsRef(child)) return true;
        }
        return false;
    }

    /**
     * Stores every imported Element and returns each one's registry-assigned pin (the versioned
     * URN returned by the write itself), in {@code elements}' order — the first entry is the root,
     * by construction. Never empty when {@code elements} is non-empty: an element whose write
     * returned no pin (e.g. a registry double) falls back to its pre-write identity.
     *
     * @param explicitVersion when non-null, adopted verbatim as every stored Element's version
     *     instead of Model Forge's usual version authority — see
     *     {@link ArtifactRegistry#storeElement}'s equivalent parameter. Applied uniformly to every
     *     Element this import produces, matching the "one document, one version" mental model.
     * @param pinByLogical receives each member's assigned pin under its logical URN, so the manifest
     *     can reference the versions actually written rather than the ones the caller authored.
     */
    private List<String> storeElementsInRegistry(ObjectNode elements, String explicitVersion,
            VersionBump bump, Map<String, String> heldMembers, List<PendingGraphNode> pendingNodes,
            Map<String, String> pinByLogical) {
        List<String> pins = new ArrayList<>();
        elements.properties().forEach(e -> {
            JsonNode schema  = e.getValue();
            String held = heldMembers.get(UrnParser.logicalUrn(schema.path("$id").asText()));
            if (held != null && registry.fetch(held).filter(schema::equals).isPresent()) {
                pins.add(held);
                pinByLogical.put(UrnParser.logicalUrn(held), held);
                return;
            }
            Set<String> refs         = refExtractor.extractRefs(schema);
            Set<String> associations = refExtractor.extractCoreRefTargets(schema);
            String urn = schema.path("$id").asText();
            // Persist first, then register the graph node, so a failed store never leaves a phantom
            // node/edge. Persist the full (possibly cyclic) edge set — compositions ($ref) and
            // associations (x-core-ref) alike, so both are navigable as dependencies/dependents.
            // Register under the registry-assigned pin (the version MF actually stored), not the
            // pre-write $id — a caller-supplied $id may carry a version MF never assigns (MF always
            // mints 1.0.0 for a brand-new artifact regardless of the incoming URN's version segment,
            // unless explicitVersion opts into adopting it verbatim), which would otherwise orphan
            // the graph node once a rebuild re-syncs from the registry.
            String pin = registry.storeElement(schema, refs, associations, explicitVersion, bump);
            String resolvedPin = pin != null ? pin : urn;
            pins.add(resolvedPin);
            pinByLogical.put(UrnParser.logicalUrn(urn), resolvedPin);
            Set<String> allEdges = new LinkedHashSet<>(refs);
            allEdges.addAll(associations);
            pendingNodes.add(PendingGraphNode.edges(resolvedPin, allEdges));
        });
        return pins;
    }

    /**
     * The member pins the grouping version holds, by logical URN. A member is never overwritten:
     * another grouping version or another Data Structure may hold the same pin.
     */
    private Map<String, String> heldMemberPins(String dataStructureUrn, String version) {
        Map<String, String> held = new LinkedHashMap<>();
        registry.ownedMemberUrns(dataStructureUrn, version)
            .forEach(pin -> held.put(UrnParser.logicalUrn(pin), pin));
        return held;
    }

    /**
     * A dependency-graph update that has been persisted but not yet published to the in-memory
     * index, so the whole import can commit first — see {@link ArtifactRegistry#inTransaction}.
     */
    private sealed interface PendingGraphNode {

        void publish(DependencyGraphService graph);

        static PendingGraphNode edges(String pin, Set<String> edges) {
            return new Edges(pin, edges);
        }

        static PendingGraphNode fromRegistry(String urn) {
            return new FromRegistry(urn);
        }

        record Edges(String pin, Set<String> edges) implements PendingGraphNode {
            @Override
            public void publish(DependencyGraphService graph) {
                graph.register(pin, edges);
            }
        }

        record FromRegistry(String urn) implements PendingGraphNode {
            @Override
            public void publish(DependencyGraphService graph) {
                graph.registerFromRegistry(urn);
            }
        }
    }

    /**
     * Creates (or versions) a DataStructure grouping every Element produced by an element-rooted import
     * (XSD / Smart-Data-Model / flat JSON Schema) — one DataStructure per imported document, named
     * after the document title. Same {@code $defs}-library form as {@link #buildDataStructureContent}:
     * a JSON-Schema document whose {@code $defs} members are URN-{@code $ref}s to the extracted Elements
     * (root Element included). Skipped when the import yielded no elements.
     */
    private ObjectNode buildDataStructureManifest(ObjectNode elements, String schemaTitle, String safeTitle) {
        List<String> members = elementUrns(elements);
        if (members.isEmpty()) return null;
        ObjectNode manifest = mapper.createObjectNode();
        manifest.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        manifest.put("$id", groupingUrnOf(urns, members.getFirst()));
        manifest.put("title", schemaTitle != null ? schemaTitle : safeTitle);
        ObjectNode defs = manifest.putObject("$defs");
        int[] i = {0};
        elements.properties().forEach(e -> defs.putObject(e.getKey()).put("$ref", members.get(i[0]++)));
        return manifest;
    }

    /**
     * Rewrites the manifest's member references to the versions the member writes assigned. The refs
     * are built version-free, before anything is stored, but the registry — not the caller — decides
     * each member's version inside the write: a manifest keeping the authored version would reference
     * a version that may never exist, and the read then resolves to an empty shell with a dangling
     * {@code $ref}. Only the version segment changes, so the document still satisfies the member
     * pattern it was validated against.
     */
    private static void repinMemberRefs(
            ObjectNode manifest, Map<String, String> pinByLogical, boolean keepsRootRefForm) {
        if (manifest.get("$defs") instanceof ObjectNode defs) {
            defs.properties().forEach(e -> {
                if (e.getValue() instanceof ObjectNode member) {
                    String pin = assignedPin(pinByLogical, member.path("$ref").asText(null));
                    if (pin != null) member.put("$ref", pin);
                }
            });
        }
        // The optional root $ref designates one member as the root shape; it pins to the same version,
        // unless the request keeps a logical root $ref logical.
        String rootRef = manifest.path("$ref").asText(null);
        if (keepsRootRefForm && UrnParser.versionFromUrn(rootRef) == null) return;
        String rootPin = assignedPin(pinByLogical, rootRef);
        if (rootPin != null) manifest.put("$ref", rootPin);
    }

    /**
     * The pin assigned to the member a reference names, or {@code null} when it names none. The
     * reference is matched on its logical form: a root {@code $ref} may name its member by CORE URN
     * rather than by a local pointer, and that URN is allowed to carry a version the caller chose.
     */
    private static String assignedPin(Map<String, String> pinByLogical, String ref) {
        return ref == null ? null : pinByLogical.get(UrnParser.logicalUrn(ref));
    }

    private String storeDataStructureManifest(
            ObjectNode manifest, VersionAssignment assignment, List<PendingGraphNode> pendingNodes) {
        // The $defs-library DataStructure identifies itself with the JSON-Schema `$id`; a legacy
        // grouping manifest used `id`. Accept either.
        String idField = manifest.has("$id")
            ? manifest.path("$id").asText(null)
            : manifest.path("id").asText(null);
        String dataStructureLogicalUrn = UrnParser.logicalUrn(idField);
        String pin = registry.storeDataStructure(dataStructureLogicalUrn, manifest, assignment);
        // Mirror the just-persisted elementRefs edges into the in-memory dependency graph. The
        // registry write alone does not touch the graph, so without this the grouping shows no
        // relations and no graph edges until the next full rebuild() — unlike the createArtifact
        // write path, which pairs every store with registerFromRegistry(). Queued rather than
        // applied, so it lands only if the surrounding import commits.
        // Queued under the pin, never the logical URN.
        pendingNodes.add(PendingGraphNode.fromRegistry(
            pin != null && !pin.isBlank() ? pin : dataStructureLogicalUrn));
        return pin;
    }

    /**
     * The Logical URN of the DataStructure grouping an import creates for its root Element: the
     * root's UUID with the {@code datastructure} type, so a re-imported document versions its
     * existing DataStructure instead of minting a new one.
     */
    static String groupingUrnOf(UrnService urns, String rootElementUrn) {
        return UrnParser.logicalUrn(urns.dataStructure(UrnParser.idFromUrn(rootElementUrn)));
    }

    private static List<String> elementUrns(ObjectNode elements) {
        List<String> urnList = new ArrayList<>();
        elements.properties().forEach(e -> urnList.add(e.getValue().path("$id").asText()));
        return urnList;
    }

    /** A slug of {@code candidate} for the elements-map key, or {@code fallback} if none remains. */
    private static String elementKeyOf(String candidate, String fallback) {
        if (candidate == null || candidate.isBlank()) return fallback;
        String safe = UrnParser.sanitize(candidate);
        return safe.equals("unknown") ? fallback : safe;
    }

    /** Logical URNs of the elements created by this import — co-imported FK targets / self-refs. */
    private Set<String> importedLogicalUrns(ObjectNode elements) {
        Set<String> logical = new HashSet<>();
        elements.properties().forEach(e -> logical.add(UrnParser.logicalUrn(e.getValue().path("$id").asText())));
        return logical;
    }

    private SchemaImportResult importError(String code, String message) {
        return new SchemaImportResult(null,
            List.of(new Diagnostic(DiagnosticSeverity.ERROR, message, code, null)));
    }

}
