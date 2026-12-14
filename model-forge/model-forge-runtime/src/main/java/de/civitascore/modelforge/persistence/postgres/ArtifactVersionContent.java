package de.civitascore.modelforge.persistence.postgres;

/**
 * One stored version of an artifact with its authored content, as a bulk read returns it.
 *
 * @param logicalUrn the artifact's version-free identity
 * @param currentVersion the version a logical or {@code :latest} reference to it resolves to
 * @param version this row's own version
 * @param contentJson the authored ({@code primary_format}) representation of this version
 */
record ArtifactVersionContent(
    String logicalUrn, String currentVersion, String version, String contentJson) {}
