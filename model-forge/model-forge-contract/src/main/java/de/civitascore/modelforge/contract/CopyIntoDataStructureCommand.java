package de.civitascore.modelforge.contract;

import de.civitascore.modelforge.urn.UrnParser;
import java.util.Objects;
import java.util.UUID;

/**
 * Command to copy one version of a DataStructure as the first version of a new DataStructure.
 *
 * @param artifactId the Versioned URN of the source version
 * @param dataStructureId the UUID of the new DataStructure
 * @param title the {@code title} of the copy
 */
public record CopyIntoDataStructureCommand(ArtifactId artifactId, UUID dataStructureId, String title) {

    public CopyIntoDataStructureCommand {
        Objects.requireNonNull(artifactId, "artifactId");
        Objects.requireNonNull(dataStructureId, "dataStructureId");
        Objects.requireNonNull(title, "title");
        String version = UrnParser.versionFromUrn(artifactId.value());
        if (version == null || UrnParser.LATEST.equals(version)) {
            throw new IllegalArgumentException("A copy names the exact version it copies");
        }
        if (title.isBlank()) {
            throw new IllegalArgumentException("A copy needs a title");
        }
    }
}
