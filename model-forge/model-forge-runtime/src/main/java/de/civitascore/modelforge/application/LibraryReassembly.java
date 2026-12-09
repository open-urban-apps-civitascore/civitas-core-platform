package de.civitascore.modelforge.application;

import de.civitascore.modelforge.contract.Diagnostic;
import de.civitascore.modelforge.contract.DiagnosticSeverity;
import de.civitascore.modelforge.contract.ValidationFailedException;
import de.civitascore.modelforge.core.port.ArtifactRegistry;
import de.civitascore.modelforge.graph.SchemaRefExtractor;
import de.civitascore.modelforge.urn.UrnParser;
import de.civitascore.modelforge.urn.UrnService;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds the {@code $defs} library that imports a stored model version as the first version
 * of a new DataStructure, with a copy of every Element the source minted and the version reaches.
 * See {@link de.civitascore.modelforge.facade.ModelForge#copyIntoDataStructure}.
 */
final class LibraryReassembly {

    /** The version every copied Element is imported at, and that references to a copy name. */
    static final String FIRST_VERSION = "1.0.0";

    private static final String X_UI_STYLES = "x-ui-styles";

    private static final SchemaRefExtractor EXTRACTOR = new SchemaRefExtractor();

    private final ArtifactRegistry registry;
    private final UrnService urns;

    LibraryReassembly(ArtifactRegistry registry, UrnService urns) {
        this.registry = registry;
        this.urns = urns;
    }

    ObjectNode of(String pin, UUID dataStructureId, String title) {
        UUID sourceId = UrnParser.idFromUrn(pin);
        boolean dataStructure = "datastructure".equals(UrnParser.artifactTypeFromUrn(pin));
        String grouping = dataStructure ? UrnParser.logicalUrn(pin) : SchemaImportService.groupingUrnOf(urns, pin);
        OwnElements own = new OwnElements(sourceId, registry.dataStructureMemberKeys(grouping), dataStructureId);
        ObjectNode stored = (ObjectNode) registry.fetch(pin)
            .orElseThrow(() -> new IllegalArgumentException("No model " + pin + " in the registry"));
        ObjectNode library;
        String rootKey = null;
        if (dataStructure || SchemaImportService.isDefsLibrary(stored)) {
            library = stored.deepCopy();
            if (!dataStructure && library.get("$defs") instanceof ObjectNode inline) {
                EmbeddedModelForgeOperations.detachMembers(inline);
            }
        } else {
            rootKey = rootKey(sourceId, stored.path("title").asText(null));
            own.mintingKeys.put(sourceId, rootKey);
            library = JsonNodeFactory.instance.objectNode().put("$ref", pin);
            if (stored.has(X_UI_STYLES)) {
                library.set(X_UI_STYLES, stored.get(X_UI_STYLES).deepCopy());
            }
        }
        ObjectNode defs = library.get("$defs") instanceof ObjectNode existing ? existing : library.putObject("$defs");
        own.collect(library, defs);
        own.members.values().forEach(member -> member.placeIn(defs));
        if (rootKey != null) {
            ((ObjectNode) defs.get(rootKey)).remove(X_UI_STYLES);
        }
        own.retargetRoot(library);
        own.retarget(defs);
        requireRetainedReferencesHeld(library, defs, own.copies());
        library.put("$id", UrnParser.logicalUrn(urns.dataStructure(dataStructureId)));
        library.put("title", title);
        return library;
    }

    /** A key for the root Element's copy that mints no URN the source already holds for a member. */
    private String rootKey(UUID sourceId, String rootTitle) {
        String preferred = SchemaImportService.elementKeyOf(rootTitle, "Root");
        String key = preferred;
        for (int i = 2; registry.resolveReference(urns.member(sourceId, key)).isPresent(); i++) {
            key = preferred + "-" + i;
        }
        return key;
    }

    private void requireRetainedReferencesHeld(JsonNode library, JsonNode defs, Set<String> copies) {
        Set<String> refs = EXTRACTOR.extractRefs(defs);
        if (UrnParser.isUrn(library.path("$ref").asText(null))) {
            refs.add(library.get("$ref").asText());
        }
        List<String> retained = refs.stream()
            .filter(ref -> !copies.contains(UrnParser.logicalUrn(ref)))
            .toList();
        Set<String> held = registry.heldUrns(retained);
        List<Diagnostic> unresolved = retained.stream()
            .filter(ref -> !held.contains(ref))
            .map(ref -> new Diagnostic(DiagnosticSeverity.ERROR,
                "$ref target does not exist in the registry: " + ref, Diagnostic.UNRESOLVED_REFERENCE, null))
            .toList();
        if (!unresolved.isEmpty()) {
            throw new ValidationFailedException("A reference of the version cannot be resolved", unresolved);
        }
    }

    private static ValidationFailedException uncopyable() {
        return new ValidationFailedException("The version references one of its own Elements at a version "
            + "or under a key the copy cannot keep; it cannot be copied", List.of());
    }

    /** The Elements the source minted that the version reaches, each with the one copy it gets. */
    private final class OwnElements {

        private final Map<UUID, String> mintingKeys = new HashMap<>();
        private final UUID dataStructureId;
        private final Map<String, Member> members = new LinkedHashMap<>();

        OwnElements(UUID sourceId, Set<String> sourceKeys, UUID dataStructureId) {
            sourceKeys.forEach(key -> mintingKeys.put(UrnParser.memberId(sourceId, key), key));
            this.dataStructureId = dataStructureId;
        }

        /** The minting key of an own Element, or {@code null} for any other URN. */
        private String mintingKey(String urn) {
            return "element".equals(UrnParser.artifactTypeFromUrn(urn))
                ? mintingKeys.get(UrnParser.idFromUrn(urn)) : null;
        }

        /**
         * Finds every own Element the entries list, then every one the root {@code $ref}, the inline
         * entries and they reach, before anything changes.
         */
        void collect(ObjectNode library, ObjectNode defs) {
            Deque<Member> pending = new ArrayDeque<>();
            List<JsonNode> inline = new ArrayList<>();
            defs.properties().forEach(entry -> {
                String ref = SchemaImportService.bareReference(entry.getValue());
                if (ref == null) {
                    inline.add(entry.getValue());
                    return;
                }
                if (mintingKey(ref) == null) {
                    return;
                }
                String sourcePin = sourcePinOf(ref);
                Member listed = members.computeIfAbsent(UrnParser.logicalUrn(ref), logical -> {
                    Member member = new Member(sourcePin, entry.getKey(), true);
                    pending.add(member);
                    return member;
                });
                if (!listed.sourcePin.equals(sourcePin)) {
                    throw uncopyable();
                }
                listed.aliases.add(entry.getKey());
            });
            if (UrnParser.isUrn(library.path("$ref").asText(null))) {
                reach(List.of(library.get("$ref").asText()), defs, pending);
            }
            inline.forEach(content -> reach(referencesIn(content), defs, pending));
            while (!pending.isEmpty()) {
                reach(referencesIn(pending.poll().content), defs, pending);
            }
        }

        private static Set<String> referencesIn(JsonNode content) {
            Set<String> references = new LinkedHashSet<>(EXTRACTOR.extractRefs(content));
            references.addAll(EXTRACTOR.extractCoreRefTargets(content));
            return references;
        }

        /** Adds each own Element a reference names that is not a member yet, under its minting key. */
        private void reach(Collection<String> refs, ObjectNode defs, Deque<Member> pending) {
            for (String ref : refs) {
                String key = mintingKey(ref);
                if (key == null) {
                    continue;
                }
                Member known = members.get(UrnParser.logicalUrn(ref));
                if (known == null) {
                    if (defs.has(key)) {
                        throw uncopyable();
                    }
                    Member unlisted = new Member(sourcePinOf(ref), key, false);
                    members.put(UrnParser.logicalUrn(ref), unlisted);
                    pending.add(unlisted);
                } else if (!known.listed && !known.sourcePin.equals(sourcePinOf(ref))) {
                    throw uncopyable();
                }
            }
        }

        /** The version a reference to an own Element names; a logical reference names the current one. */
        private String sourcePinOf(String ref) {
            String version = UrnParser.versionFromUrn(ref);
            if (UrnParser.LATEST.equals(version)) {
                throw uncopyable();
            }
            return version != null ? ref : registry.resolveReference(ref)
                .orElseThrow(() -> new IllegalArgumentException("No version of " + ref + " in the registry"));
        }

        void retargetRoot(ObjectNode library) {
            if (library.path("$ref").isTextual()) {
                library.put("$ref", copyOf(library.get("$ref").asText()));
            }
        }

        /** Every {@code $ref} and {@code x-core-ref.type} naming an own Element names its copy, in its form. */
        void retarget(JsonNode node) {
            if (node instanceof ObjectNode object) {
                if (object.path("$ref").isTextual()) {
                    object.put("$ref", copyOf(object.get("$ref").asText()));
                }
                if (object.get("x-core-ref") instanceof ObjectNode link && link.path("type").isTextual()) {
                    link.put("type", copyOf(link.get("type").asText()));
                }
            }
            if (node.isContainer()) {
                node.forEach(this::retarget);
            }
        }

        private String copyOf(String ref) {
            if (!UrnParser.isUrn(ref) || mintingKey(ref) == null) {
                return ref;
            }
            Member member = members.get(UrnParser.logicalUrn(ref));
            String version = UrnParser.versionFromUrn(ref);
            if (member == null || version != null && !ref.equals(member.sourcePin)) {
                throw uncopyable();
            }
            return version == null ? member.copy : UrnParser.withVersion(member.copy, FIRST_VERSION);
        }

        Set<String> copies() {
            Set<String> copies = new LinkedHashSet<>();
            members.values().forEach(member -> copies.add(member.copy));
            return copies;
        }

        private final class Member {

            private final String sourcePin;
            private final String key;
            private final boolean listed;
            private final String copy;
            private final JsonNode content;
            private final List<String> aliases = new ArrayList<>();

            Member(String sourcePin, String key, boolean listed) {
                this.sourcePin = sourcePin;
                this.key = key;
                this.listed = listed;
                this.copy = urns.member(dataStructureId, key);
                this.content = registry.fetch(sourcePin)
                    .orElseThrow(() -> new IllegalArgumentException("No Element " + sourcePin + " in the registry"));
            }

            /** Inlines the content under {@link #key}; every other entry that listed it names the copy. */
            void placeIn(ObjectNode defs) {
                ObjectNode inlined = ((ObjectNode) content).deepCopy();
                inlined.put("$id", copy);
                defs.set(key, inlined);
                aliases.stream().filter(alias -> !alias.equals(key))
                    .forEach(alias -> defs.putObject(alias).put("$ref", copy));
            }
        }
    }
}
