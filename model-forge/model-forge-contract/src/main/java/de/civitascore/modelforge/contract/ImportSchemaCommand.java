package de.civitascore.modelforge.contract;

import de.civitascore.modelforge.urn.UrnParser;
import tools.jackson.databind.JsonNode;
import java.util.Objects;
import java.util.UUID;

/**
 * Command to import one JSON Schema document into Model Forge. The import stores the Elements
 * (splitting {@code $defs}) plus their automatic DataStructure grouping — composition into a
 * DataSet is the caller's concern: link the members via
 * {@link de.civitascore.modelforge.facade.ModelForge#linkToDataSet}.
 *
 * <p>Model Forge owns version assignment. A version segment inside the document's {@code $id}s is
 * advisory; {@link #version} together with {@link #preserveVersion} is the only way to claim one.
 * {@link #bumpFromVersion} does not claim a version — it only names which existing one the bump
 * counts from.
 *
 * @param schema the JSON Schema document (required)
 * @param bump the change class to apply to the grouping and to every member whose content changed.
 *     A member that is byte-identical mints no version at all, so the bump never inflates history.
 *     Defaults to {@code PATCH}.
 * @param version explicit version — only meaningful together with {@link #preserveVersion}
 * @param preserveVersion when {@code true}, {@code version} is adopted verbatim instead of Model
 *     Forge's version authority. Intended for the first write of an artifact — one that claims a
 *     version an artifact already holds fails as a version collision rather than being coerced.
 * @param bumpFromVersion the existing version of the grouping that {@code bump} counts from, for a
 *     caller that revises one particular version rather than the newest. Applies to the
 *     DataStructure grouping only: a member Element records a content history, so its bump always
 *     counts from its own newest version. A MINOR counts from the highest grouping version in the
 *     major of this version. {@code null} counts from the grouping's newest version.
 * @param dataStructureId when non-null, the document is imported under this UUID, typically the
 *     id of the host entity it backs, and its grouping is the DataStructure with this UUID. A pure
 *     {@code $defs} library becomes that DataStructure; a document with a shape of its own becomes
 *     the root Element with this UUID. Either way its {@code $id} is replaced, and every
 *     {@code $defs} member gets an Element URN derived from the UUID and the member key, whatever
 *     {@code $id} the document carried. The host then decides when a version starts, so an import
 *     that adds a version always adds a grouping version, also for an empty document or content
 *     identical to a stored version. {@code null} keeps the document's own identities.
 * @param overwriteVersion the stored version of the DataStructure grouping that the import
 *     replaces in place instead of adding a version; {@code latest} is refused, so an overwrite
 *     always names the version it changes. Only a pure {@code $defs} library is accepted
 *     then. A changed member Element still gets a new version, and an unchanged one keeps the
 *     version this grouping version holds. {@code null} adds a version as {@code bump} says.
 */
public record ImportSchemaCommand(
    JsonNode schema, VersionBump bump, String version, boolean preserveVersion,
    String bumpFromVersion, UUID dataStructureId, String overwriteVersion) {

    public ImportSchemaCommand {
        Objects.requireNonNull(schema, "schema");
        if (bump == null) {
            bump = VersionBump.PATCH;
        }
        if (overwriteVersion != null && (preserveVersion || bumpFromVersion != null)) {
            throw new IllegalArgumentException(
                "An overwrite keeps the version it names; it claims no version and counts from none");
        }
        if (overwriteVersion != null && !UrnParser.isVersion(overwriteVersion)) {
            throw new IllegalArgumentException("An overwrite names the exact version it replaces");
        }
    }

    /** Adding a version. */
    public ImportSchemaCommand(
        JsonNode schema, VersionBump bump, String version, boolean preserveVersion,
        String bumpFromVersion, UUID dataStructureId) {
        this(schema, bump, version, preserveVersion, bumpFromVersion, dataStructureId, null);
    }

    public ImportSchemaCommand(JsonNode schema) {
        this(schema, VersionBump.PATCH, null, false, null, null);
    }

    public ImportSchemaCommand(JsonNode schema, VersionBump bump) {
        this(schema, bump, null, false, null, null);
    }

    /** Numbering from the artifact's newest version. */
    public ImportSchemaCommand(
        JsonNode schema, VersionBump bump, String version, boolean preserveVersion) {
        this(schema, bump, version, preserveVersion, null, null);
    }

    /** Keeping the document's own identities. */
    public ImportSchemaCommand(
        JsonNode schema, VersionBump bump, String version, boolean preserveVersion,
        String bumpFromVersion) {
        this(schema, bump, version, preserveVersion, bumpFromVersion, null);
    }
}
