package de.civitascore.modelforge.core.port;

import de.civitascore.modelforge.contract.VersionBump;
import java.util.Objects;

/** Which version a registry write stores its content as. */
public sealed interface VersionAssignment {

    /**
     * A new version, numbered by {@code bump}. A MAJOR counts from the highest version; a MINOR or
     * PATCH from {@code from}, a MINOR from the highest version in the major of {@code from}.
     *
     * @param from the existing version the bump counts from; {@code null} counts from the newest
     * @param alwaysAdds when {@code false}, content identical to the version the bump counts from
     *     adds nothing and resolves to that version
     */
    record Bump(VersionBump bump, String from, boolean alwaysAdds) implements VersionAssignment {

        public Bump {
            Objects.requireNonNull(bump, "bump");
        }

        public Bump(VersionBump bump, String from) {
            this(bump, from, false);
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
