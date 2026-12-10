package de.civitascore.modelforge.contract;

import de.civitascore.modelforge.urn.UrnParser;
import java.util.Objects;

/**
 * Command to copy one version of an artifact to a new version, leaving its content untouched.
 *
 * @param artifactId the artifact and the source version to copy. A Versioned URN names the source;
 *     a logical URN or {@code :latest} names the current version.
 * @param bump MAJOR for the next major above the highest version, MINOR for the next minor in the
 *     major of {@code bumpFromVersion}; PATCH is refused
 * @param bumpFromVersion the version whose major a MINOR copy counts in; {@code null} for the
 *     source version. Ignored for a MAJOR copy
 */
public record CopyVersionCommand(ArtifactId artifactId, VersionBump bump, String bumpFromVersion) {

    public CopyVersionCommand {
        Objects.requireNonNull(artifactId, "artifactId");
        Objects.requireNonNull(bump, "bump");
        if (bump == VersionBump.PATCH) {
            throw new IllegalArgumentException("A copy is a new major or a new minor");
        }
        if (bumpFromVersion != null && !UrnParser.isVersion(bumpFromVersion)) {
            throw new IllegalArgumentException("A copy counts from an exact version");
        }
    }

    /** A copy to the next major. */
    public CopyVersionCommand(ArtifactId artifactId) {
        this(artifactId, VersionBump.MAJOR, null);
    }
}
