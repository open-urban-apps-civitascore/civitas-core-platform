package de.civitascore.modelforge.core.port;

import de.civitascore.modelforge.contract.VersionBump;
import java.util.Objects;

/** Which version a registry write stores its content as. */
public sealed interface VersionAssignment {

    /**
     * A new version, numbered by {@code bump}.
     *
     * @param from the existing version the bump counts from; {@code null} counts from the newest
     */
    record Bump(VersionBump bump, String from) implements VersionAssignment {

        public Bump {
            Objects.requireNonNull(bump, "bump");
        }
    }

    /**
     * The stored version {@code version}, its content and References replaced in place. No number
     * is assigned.
     */
    record Overwrite(String version) implements VersionAssignment {

        public Overwrite {
            Objects.requireNonNull(version, "version");
        }
    }
}
