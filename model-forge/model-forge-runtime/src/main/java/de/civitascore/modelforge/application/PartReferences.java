package de.civitascore.modelforge.application;

import de.civitascore.modelforge.contract.ArtifactKind;
import de.civitascore.modelforge.contract.Diagnostic;
import de.civitascore.modelforge.contract.DiagnosticSeverity;
import de.civitascore.modelforge.contract.ValidationFailedException;
import de.civitascore.modelforge.core.port.ArtifactRegistry;
import de.civitascore.modelforge.core.port.VersionAssignment;
import de.civitascore.modelforge.graph.DependencyGraphService;
import de.civitascore.modelforge.urn.UrnParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps parts of a document, such as the API calls of a DataSource, consistent with the fields of other documents that name them.
 * A part without a key gets one, and a reference to a missing part is refused.
 * Removing a part detaches the references to it, or is refused while a reference names it.
 */
final class PartReferences {

    /**
     * Parts of {@code kind}: the objects of its top-level array {@code collection}, keyed by {@code key}.
     * When no part has a key, each takes the key of the stored part with the same {@code matchField}, so a client that drops all keys detaches nothing.
     */
    record Parts(ArtifactKind kind, String collection, String key, String matchField, Removal removal) {}

    /** What removing a part does to the references that name it. */
    enum Removal {
        /** The references lose their part field. */
        DETACH,
        /** The save is refused while a current reference names the part; the owner may assign the key of a new part. */
        REFUSE
    }

    /**
     * A field {@code partField} that names a part of the artifact that {@code targetField} references.
     * It is read in each object of the top-level array {@code nodes} of a {@code referrerKind} document whose {@code kindField} is {@code kindValue}.
     */
    record Reference(Parts parts, ArtifactKind referrerKind, String nodes,
                     String kindField, String kindValue, String targetField, String partField) {

        /** The key of the part that {@code node} names, or null when the node names none. */
        String partOf(JsonNode node) {
            return refers(node) ? text(node, partField) : null;
        }

        /** Whether {@code node} is a referring node that names no part. */
        boolean namesNoPart(JsonNode node) {
            return refers(node) && text(node, partField) == null;
        }

        /** Whether {@code node} is of the referring kind and references a target artifact. */
        private boolean refers(JsonNode node) {
            return kindValue.equals(text(node, kindField)) && text(node, targetField) != null;
        }

        /** The logical URN of the artifact whose part {@code node} names. */
        String targetOf(JsonNode node) {
            return UrnParser.logicalUrn(text(node, targetField));
        }
    }

    /** A document with every part keyed, and the keys of the current version that it removes. */
    record Keyed(JsonNode content, Set<String> removedKeys) {}

    static final Parts API_CALLS = new Parts(ArtifactKind.DATA_SOURCE, "apiCalls", "id", "name", Removal.DETACH);
    static final Reference SOURCE_NODE_API_CALL = new Reference(
        API_CALLS, ArtifactKind.PIPELINE, "nodes", "kind", "source", "sourceRef", "apiCallId");
    static final Parts TABLES = new Parts(ArtifactKind.DATA_SINK, "tables", "id", "name", Removal.REFUSE);
    static final Reference SINK_NODE_TABLE = new Reference(
        TABLES, ArtifactKind.PIPELINE, "nodes", "kind", "sink", "sinkRef", "tableId");
    static final Parts ENTITY_TYPES =
        new Parts(ArtifactKind.DATA_SINK, "entityTypes", "id", "entityType", Removal.REFUSE);
    static final Reference SINK_NODE_ENTITY_TYPE = new Reference(
        ENTITY_TYPES, ArtifactKind.PIPELINE, "nodes", "kind", "sink", "sinkRef", "entityTypeId");

    static final String DUPLICATE_KEY = "part-key-duplicate";
    static final String UNKNOWN_KEY = "part-key-unknown";
    static final String INVALID_KEY = "part-key-invalid";
    static final String UNKNOWN_PART = "part-reference-unknown";
    static final String UNNAMED_PART = "part-reference-missing";
    static final String PART_IN_USE = "part-in-use";

    private static final List<Parts> PARTS = List.of(API_CALLS, TABLES, ENTITY_TYPES);
    private static final List<Reference> REFERENCES =
        List.of(SOURCE_NODE_API_CALL, SINK_NODE_TABLE, SINK_NODE_ENTITY_TYPE);

    private static final Logger log = LoggerFactory.getLogger(PartReferences.class);

    private final ArtifactRegistry registry;
    private final DependencyGraphService graph;

    PartReferences(ArtifactRegistry registry, DependencyGraphService graph) {
        this.registry = registry;
        this.graph = graph;
    }

    /** Whether documents of {@code kind} key parts, so that a write of one must hold its lock. */
    static boolean keysParts(ArtifactKind kind) {
        return PARTS.stream().anyMatch(parts -> parts.kind() == kind);
    }

    /**
     * Gives every part without a key one, and refuses a duplicate key or a key that the replaced version does not have.
     * Only a write that replaces the current version removes parts, so an older version cannot detach references.
     */
    Keyed key(ArtifactKind kind, String logicalUrn, JsonNode content, VersionAssignment assignment) {
        if (!keysParts(kind) || !(content instanceof ObjectNode object)) {
            return new Keyed(content, Set.of());
        }
        registry.lockForWrite(logicalUrn);
        Optional<String> current = registry.resolveReference(logicalUrn).map(UrnParser::versionFromUrn);
        String replaced = assignment instanceof VersionAssignment.Overwrite(String version)
            ? version : current.orElse(null);
        Optional<JsonNode> stored = replaced == null
            ? Optional.empty() : registry.fetch(UrnParser.withVersion(logicalUrn, replaced));
        boolean replacesCurrent = current.isEmpty() || current.get().equals(replaced);
        ObjectNode keyed = object.deepCopy();
        Set<String> removed = new LinkedHashSet<>();
        for (Parts parts : PARTS) {
            if (parts.kind() != kind) {
                continue;
            }
            Set<String> removedParts = keyParts(parts, keyed, stored.map(document -> document.path(parts.collection())));
            if (!replacesCurrent) {
                continue;
            }
            if (parts.removal() == Removal.REFUSE) {
                requireUnreferenced(parts, logicalUrn, removedParts);
            } else {
                removed.addAll(removedParts);
            }
        }
        return new Keyed(keyed, removed);
    }

    /** Refuses removing a part that a node of the current version of a referrer names. */
    private void requireUnreferenced(Parts parts, String logicalUrn, Set<String> removedKeys) {
        if (removedKeys.isEmpty()) {
            return;
        }
        List<Diagnostic> problems = new ArrayList<>();
        for (Reference reference : REFERENCES) {
            if (reference.parts() != parts) {
                continue;
            }
            for (String referrer : registry.blockingDependents(logicalUrn)) {
                if (!EmbeddedModelForgeOperations.typeSegmentFor(reference.referrerKind())
                        .equals(UrnParser.artifactTypeFromUrn(referrer))) {
                    continue;
                }
                for (JsonNode node : registry.fetch(referrer).map(document -> document.path(reference.nodes()))
                        .orElse(MissingNode.getInstance())) {
                    String key = reference.partOf(node);
                    if (removedKeys.contains(key) && logicalUrn.equals(reference.targetOf(node))) {
                        problems.add(new Diagnostic(DiagnosticSeverity.ERROR,
                            "'" + key + "' is named by node '" + text(node, "id") + "' of " + referrer,
                            PART_IN_USE, "/" + parts.collection()));
                    }
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new ValidationFailedException("Artifact removes parts that other artifacts name", problems);
        }
    }

    private static Set<String> keyParts(Parts parts, ObjectNode document, Optional<JsonNode> stored) {
        Set<String> storedKeys = stored.map(array -> keysIn(array, parts.key())).orElseGet(LinkedHashSet::new);
        Map<String, String> storedKeyByMatch = new HashMap<>();
        stored.ifPresent(array -> array.forEach(part -> {
            String key = text(part, parts.key());
            String match = text(part, parts.matchField());
            if (key != null && match != null) {
                storedKeyByMatch.put(match, key);
            }
        }));
        if (!(document.get(parts.collection()) instanceof ArrayNode array)) {
            return storedKeys;
        }
        Set<String> given = keysIn(array, parts.key());
        Set<String> keys = new LinkedHashSet<>();
        List<Diagnostic> problems = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            if (!(array.get(i) instanceof ObjectNode part)) {
                continue;
            }
            String path = "/" + parts.collection() + "/" + i + "/" + parts.key();
            String key = text(part, parts.key());
            if (key == null && part.has(parts.key())) {
                problems.add(new Diagnostic(DiagnosticSeverity.ERROR,
                    "A key must be a non-blank text; a new part comes without a key", INVALID_KEY, path));
                continue;
            }
            if (key == null) {
                String matched = given.isEmpty() ? storedKeyByMatch.get(text(part, parts.matchField())) : null;
                key = matched != null && !keys.contains(matched) ? matched : UUID.randomUUID().toString();
                part.put(parts.key(), key);
            } else if (!storedKeys.contains(key) && parts.removal() == Removal.DETACH) {
                // A REFUSE part never detaches a reference, so its owner may assign the key of a new part.
                problems.add(new Diagnostic(DiagnosticSeverity.ERROR,
                    "'" + key + "' is not the key of a stored part; a new part comes without a key",
                    UNKNOWN_KEY, path));
            }
            if (!keys.add(key)) {
                problems.add(new Diagnostic(DiagnosticSeverity.ERROR,
                    "'" + key + "' is the key of another part too", DUPLICATE_KEY, path));
            }
        }
        if (!problems.isEmpty()) {
            throw new ValidationFailedException("Artifact has invalid part keys", problems);
        }
        storedKeys.removeAll(keys);
        return storedKeys;
    }

    /** Refuses a {@code kind} document that names a part its target artifact does not have. */
    void requireReferencedParts(ArtifactKind kind, JsonNode content) {
        if (content == null) {
            return;
        }
        List<Diagnostic> problems = new ArrayList<>();
        Map<String, Set<String>> keysByTarget = new HashMap<>();
        for (Reference reference : REFERENCES) {
            if (reference.referrerKind() != kind) {
                continue;
            }
            JsonNode nodes = content.path(reference.nodes());
            for (int i = 0; i < nodes.size(); i++) {
                String part = reference.partOf(nodes.get(i));
                if (part == null) {
                    continue;
                }
                String target = reference.targetOf(nodes.get(i));
                Set<String> keys = keysByTarget.computeIfAbsent(target, logical -> registry.fetch(logical)
                    .map(document -> keysIn(document.path(reference.parts().collection()), reference.parts().key()))
                    .orElse(Set.of()));
                if (!keys.contains(part)) {
                    problems.add(new Diagnostic(DiagnosticSeverity.ERROR,
                        "'" + part + "' names no part of " + target, UNKNOWN_PART,
                        "/" + reference.nodes() + "/" + i + "/" + reference.partField()));
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new ValidationFailedException("Artifact names parts that do not exist", problems);
        }
    }

    /** The nodes of a {@code kind} document that reference an artifact with parts but name none of them. */
    List<Diagnostic> unnamedParts(ArtifactKind kind, JsonNode content) {
        List<Diagnostic> problems = new ArrayList<>();
        Map<String, Boolean> hasParts = new HashMap<>();
        for (Reference reference : REFERENCES) {
            if (reference.referrerKind() != kind) {
                continue;
            }
            JsonNode nodes = content.path(reference.nodes());
            for (int i = 0; i < nodes.size(); i++) {
                JsonNode node = nodes.get(i);
                if (!reference.namesNoPart(node)) {
                    continue;
                }
                String target = reference.targetOf(node);
                boolean targetHasParts = hasParts.computeIfAbsent(target, logical -> registry.fetch(logical)
                    .map(document -> document.path(reference.parts().collection()).isArray())
                    .orElse(false));
                if (targetHasParts) {
                    problems.add(new Diagnostic(DiagnosticSeverity.ERROR,
                        "Node '" + text(node, "id") + "' names no part of " + target, UNNAMED_PART,
                        "/" + reference.nodes() + "/" + i + "/" + reference.partField()));
                }
            }
        }
        return problems;
    }

    /** Removes the fields that name a removed part from the current version of every referrer. */
    void detach(ArtifactKind kind, String logicalUrn, Set<String> removedKeys) {
        if (removedKeys.isEmpty()) {
            return;
        }
        for (Reference reference : REFERENCES) {
            if (reference.parts().kind() != kind || reference.parts().removal() != Removal.DETACH) {
                continue;
            }
            // blockingDependents is ordered by URN, so concurrent detaches lock in the same order.
            for (String referrer : registry.blockingDependents(logicalUrn)) {
                if (EmbeddedModelForgeOperations.typeSegmentFor(reference.referrerKind())
                        .equals(UrnParser.artifactTypeFromUrn(referrer))) {
                    detachFrom(reference, referrer, logicalUrn, removedKeys);
                }
            }
        }
    }

    private void detachFrom(Reference reference, String referrer, String target, Set<String> removedKeys) {
        registry.lockForWrite(referrer);
        Optional<JsonNode> stored = registry.fetch(referrer);
        if (stored.isEmpty() || !(stored.get().deepCopy() instanceof ObjectNode document)) {
            return;
        }
        boolean changed = false;
        for (JsonNode node : document.path(reference.nodes())) {
            if (node instanceof ObjectNode object
                    && removedKeys.contains(reference.partOf(node))
                    && target.equals(reference.targetOf(node))) {
                object.remove(reference.partField());
                changed = true;
            }
        }
        if (!changed) {
            return;
        }
        String current = registry.resolveReference(referrer).map(UrnParser::versionFromUrn).orElseThrow();
        String pin = store(reference.referrerKind(), referrer, document, new VersionAssignment.Overwrite(current));
        String node = pin != null && !pin.isBlank() ? pin : referrer;
        registry.afterCommit(() -> graph.registerFromRegistry(node));
        log.info("Detached removed parts {} of {} from {}", removedKeys, target, referrer);
    }

    /** Grows with each artifact kind that a reference is declared in. */
    private String store(ArtifactKind kind, String urn, JsonNode document, VersionAssignment assignment) {
        return switch (kind) {
            case PIPELINE -> registry.storePipeline(urn, document, assignment);
            default -> throw new IllegalStateException("No part reference is declared in a " + kind);
        };
    }

    private static Set<String> keysIn(JsonNode array, String field) {
        Set<String> keys = new LinkedHashSet<>();
        array.forEach(part -> {
            String key = text(part, field);
            if (key != null) {
                keys.add(key);
            }
        });
        return keys;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isTextual() && !value.asText().isBlank() ? value.asText() : null;
    }
}
