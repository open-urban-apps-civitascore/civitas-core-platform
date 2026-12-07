package de.civitascore.modelforge.contract;

import de.civitascore.modelforge.urn.UrnParser;
import java.util.Objects;
import tools.jackson.databind.JsonNode;

/**
 * Command to replace the content of one stored version of an artifact, keeping its number.
 *
 * @param artifactId the Versioned URN of the version to replace; a logical URN or {@code :latest}
 *     is refused, so an overwrite always names the version it changes
 * @param kind the artifact kind, as for {@link SaveArtifactCommand}
 * @param content the replacement document, as for {@link SaveArtifactCommand}
 * @param dataSet as {@link SaveArtifactCommand#dataSet()}
 */
public record OverwriteVersionCommand(
    ArtifactId artifactId,
    ArtifactKind kind,
    JsonNode content,
    String dataSet
) {

    public OverwriteVersionCommand {
        Objects.requireNonNull(artifactId, "artifactId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(content, "content");
        if (!UrnParser.isVersion(artifactId.version())) {
            throw new IllegalArgumentException("An overwrite names the exact version it replaces");
        }
    }
}
