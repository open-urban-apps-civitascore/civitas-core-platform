package de.civitascore.modelforge.application;

import de.civitascore.modelforge.contract.ArtifactInUseException;
import de.civitascore.modelforge.core.port.ArtifactRegistry;
import de.civitascore.modelforge.graph.DependencyGraphService;
import de.civitascore.modelforge.urn.UrnParser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Deletes the one version a pin names.
 *
 * <p>An Element's version also takes the versions of its own grouping, the Data Structure of the
 * same UUID, that hold it: an imported model is stored as that pair, and the grouping version is
 * what the Element version was imported with.
 */
final class VersionDeletion {

    private static final String DATA_STRUCTURE = "datastructure";

    private final ArtifactRegistry registry;
    private final DependencyGraphService graph;
    private final ElementCommandService artifacts;

    VersionDeletion(ArtifactRegistry registry, DependencyGraphService graph, ElementCommandService artifacts) {
        this.registry = registry;
        this.graph = graph;
        this.artifacts = artifacts;
    }

    List<String> blockers(String pin) {
        requirePinned(pin);
        Removal removal = removalOf(pin);
        return removal.isEmpty() ? List.of() : blockersOf(removal);
    }

    void delete(String pin) {
        requirePinned(pin);
        String logical = UrnParser.logicalUrn(pin);
        registry.inTransaction(() -> {
            registry.lockForWrite(logical);
            groupingOf(logical).ifPresent(registry::lockForWrite);
            Removal removal = removalOf(pin);
            if (removal.isEmpty()) {
                return null;
            }
            List<String> blockers = blockersOf(removal);
            if (!blockers.isEmpty()) {
                throw new ArtifactInUseException(pin, blockers);
            }
            if (removal.coversArtifact()) {
                deleteWholeArtifact(removal);
            } else {
                deleteVersions(logical, removal.versions());
                deleteOwned(removal);
            }
            return null;
        });
    }

    /**
     * The existing whole-artifact delete, so cascade and Data Set unlinking follow its rules. A
     * grouping holding the Element goes first, or it would refuse the Element's delete.
     */
    private void deleteWholeArtifact(Removal removal) {
        if (removal.grouping() != null && !removal.groupingVersions().isEmpty()) {
            if (removal.groupingVersions().containsAll(registry.versionsOf(removal.grouping()))) {
                artifacts.delete(removal.grouping(), true, false);
            } else {
                deleteVersions(removal.grouping(), removal.groupingVersions());
                deleteMembers(removal.freedMembers());
            }
        }
        if (!registry.versionsOf(removal.logical()).isEmpty()) {
            artifacts.delete(removal.logical(), true, false);
        }
    }

    private void deleteOwned(Removal removal) {
        if (removal.grouping() != null && !removal.groupingVersions().isEmpty()) {
            deleteVersions(removal.grouping(), removal.groupingVersions());
        }
        deleteMembers(removal.freedMembers());
    }

    private void deleteMembers(Collection<String> memberPins) {
        Map<String, List<String>> versionsByMember = new LinkedHashMap<>();
        memberPins.forEach(pin -> versionsByMember
            .computeIfAbsent(UrnParser.logicalUrn(pin), member -> new ArrayList<>())
            .add(UrnParser.versionFromUrn(pin)));
        versionsByMember.forEach(this::deleteVersions);
    }

    /**
     * Deletes the versions, or the artifact when they are all it has. That delete is forced because
     * {@link #blockersOf} already decided under the rules of the removal, which ignore Data Set membership.
     */
    private void deleteVersions(String logical, Collection<String> versions) {
        if (versions.containsAll(registry.versionsOf(logical))) {
            artifacts.delete(logical, false, true);
            return;
        }
        registry.deleteVersions(logical, versions);
        versions.forEach(version -> registry.afterCommit(() -> graph.removeVersion(UrnParser.withVersion(logical, version))));
    }

    /**
     * Deletes member versions a Data Structure version no longer holds and no other version holds.
     * While anything outside the Data Structure references one of them, they all stay.
     */
    void deleteFreedMembers(String dataStructure, Collection<String> memberPins) {
        if (memberPins.isEmpty()
                || !registry.versionDeletionBlockers(memberPins, siblingsOf(dataStructure, null)).isEmpty()) {
            return;
        }
        deleteMembers(memberPins);
    }

    /** References from removed versions are harmless; surviving explicit pins must stay valid. */
    private List<String> blockersOf(Removal removal) {
        Set<String> removed = new LinkedHashSet<>(removal.removedPins());
        removed.addAll(removal.freedMembers());
        return registry.versionDeletionBlockers(removed, siblingsOf(removal.logical(), removal.grouping()));
    }

    private Set<String> siblingsOf(String logical, String grouping) {
        Set<String> siblings = new HashSet<>();
        siblings.add(logical);
        Stream.of(logical, grouping)
            .filter(urn -> urn != null && DATA_STRUCTURE.equals(UrnParser.artifactTypeFromUrn(urn)))
            .forEach(dataStructure -> {
                siblings.add(dataStructure);
                siblings.addAll(registry.dataStructureMembersOfAnyVersion(dataStructure));
            });
        return siblings;
    }

    private Removal removalOf(String pin) {
        String logical = UrnParser.logicalUrn(pin);
        String pinned = UrnParser.versionFromUrn(pin);
        List<String> all = registry.versionsOf(logical);
        List<String> versions = all.stream().filter(pinned::equals).toList();
        if (versions.isEmpty()) {
            return Removal.EMPTY;
        }
        String grouping = groupingOf(logical).orElse(null);
        List<String> groupingVersions = grouping == null ? List.of() : registry.versionOwners(versions.stream()
            .map(version -> UrnParser.withVersion(logical, version)).toList()).stream()
            .filter(holder -> grouping.equals(UrnParser.logicalUrn(holder)))
            .map(UrnParser::versionFromUrn)
            .distinct()
            .toList();
        Set<String> removed = new LinkedHashSet<>();
        versions.forEach(version -> removed.add(UrnParser.withVersion(logical, version)));
        groupingVersions.forEach(version -> removed.add(UrnParser.withVersion(grouping, version)));
        Set<String> removedArtifacts = new HashSet<>();
        removedArtifacts.add(logical);
        if (grouping != null) {
            removedArtifacts.add(grouping);
        }
        return new Removal(logical, versions, versions.size() == all.size(), grouping, groupingVersions,
            List.copyOf(removed), freedMembers(removed, removedArtifacts));
    }

    /**
     * The member versions the removed versions own and no other version owns. A member named
     * without a version is held by whatever is current, so it is not one version to remove.
     */
    private List<String> freedMembers(Set<String> removed, Set<String> removedArtifacts) {
        return registry.exclusivelyOwnedMemberVersions(removed).stream()
            .filter(member -> !removedArtifacts.contains(UrnParser.logicalUrn(member)))
            .toList();
    }

    /** The grouping an imported Element was stored with, when the registry holds it. */
    private Optional<String> groupingOf(String logical) {
        if (!"element".equals(UrnParser.artifactTypeFromUrn(logical))) {
            return Optional.empty();
        }
        String grouping = UrnParser.withArtifactType(logical, DATA_STRUCTURE);
        return registry.versionsOf(grouping).isEmpty() ? Optional.empty() : Optional.of(grouping);
    }

    private static boolean isPinned(String urn) {
        return UrnParser.versionFromUrn(urn) != null && !UrnParser.isLatest(urn);
    }

    private static void requirePinned(String urn) {
        UrnParser.requireNoControlChars(urn);
        if (!isPinned(urn)) {
            throw new IllegalArgumentException("A version to delete is named by a pinned version: " + urn);
        }
    }

    /**
     * @param removedPins the versions of the artifact and of its grouping the delete removes
     * @param freedMembers the member versions only {@code removedPins} own
     */
    private record Removal(
        String logical,
        List<String> versions,
        boolean coversArtifact,
        String grouping,
        List<String> groupingVersions,
        List<String> removedPins,
        List<String> freedMembers) {

        static final Removal EMPTY = new Removal(null, List.of(), false, null, List.of(), List.of(), List.of());

        boolean isEmpty() {
            return versions.isEmpty();
        }
    }
}
