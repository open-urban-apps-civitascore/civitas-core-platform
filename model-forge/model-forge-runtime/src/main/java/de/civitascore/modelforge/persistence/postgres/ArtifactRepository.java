package de.civitascore.modelforge.persistence.postgres;

import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** CRUD over the {@code model_forge.artifact} table (logical identity + current-version pointer). */
class ArtifactRepository {

    private final JdbcClient jdbc;

    ArtifactRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<ArtifactRow> findByLogicalUrn(String logicalUrn) {
        return jdbc.sql("""
                select id, logical_urn, artifact_type, name, title, description,
                       current_version, created_at, updated_at
                  from model_forge.artifact where logical_urn = :urn
                """)
            .param("urn", logicalUrn)
            .query(ArtifactRepository::map)
            .optional();
    }

    /** All logical URNs of the given functional type, ordered by name. */
    List<String> listLogicalUrnsByType(String artifactType) {
        return jdbc.sql("select logical_urn from model_forge.artifact where artifact_type = :t order by name")
            .param("t", artifactType)
            .query(String.class)
            .list();
    }

    /**
     * The stored versions of the given artifacts, each row carrying its artifact's current-version
     * pointer — everything needed to decide, without a second query, which of a set of reference
     * URNs resolves.
     *
     * <p>Filtered on {@code logical_urn}, which is unique, so this reads the requested artifacts
     * rather than scanning every version row. An artifact holding no version contributes no row,
     * which is what makes it unresolvable.
     *
     * @param logicalUrns the logical URNs to report versions for; must not be empty
     */
    List<ArtifactVersionIdentity> findVersionIdentities(List<String> logicalUrns) {
        return jdbc.sql("""
                select a.logical_urn, a.current_version, v.version
                  from model_forge.artifact a
                  join model_forge.artifact_version v on v.artifact_id = a.id
                 where a.logical_urn in (:logicalUrns)
                """)
            .param("logicalUrns", logicalUrns)
            .query(ArtifactVersionIdentity.class)
            .list();
    }

    /**
     * The authored content of the current version of each given artifact, and of the given
     * versions: one statement for many artifacts. Each artifact yields its current version and every
     * listed version it holds; the caller picks the version each request needs.
     *
     * @param logicalUrns the logical URNs to read; must not be empty
     * @param versions pinned versions to read as well; may be empty
     */
    List<ArtifactVersionContent> findVersionContents(List<String> logicalUrns, List<String> versions) {
        String select = """
                select a.logical_urn, a.current_version, v.version, r.content_jsonb as content_json
                  from model_forge.artifact a
                  join model_forge.artifact_version v        on v.artifact_id = a.id
                  join model_forge.artifact_representation r on r.version_id = v.id and r.format = v.primary_format
                 where a.logical_urn in (:logicalUrns)
                """;
        if (versions.isEmpty()) {
            return jdbc.sql(select + "   and v.version = a.current_version")
                .param("logicalUrns", logicalUrns)
                .query(ArtifactVersionContent.class)
                .list();
        }
        return jdbc.sql(select + "   and (v.version = a.current_version or v.version in (:versions))")
            .param("logicalUrns", logicalUrns)
            .param("versions", versions)
            .query(ArtifactVersionContent.class)
            .list();
    }

    /**
     * Logical URNs of the given type whose CURRENT version has a stored representation in
     * {@code format} (e.g. elements whose current version stores an XSD). Used by the
     * {@code format=xsd} list filter, where only versions that actually store XSD qualify.
     */
    List<String> listLogicalUrnsWithRepresentationFormat(String artifactType, String format) {
        return jdbc.sql("""
                select a.logical_urn
                  from model_forge.artifact a
                  join model_forge.artifact_version av
                    on av.artifact_id = a.id and av.version = a.current_version
                  join model_forge.artifact_representation ar
                    on ar.version_id = av.id and ar.format = :f
                 where a.artifact_type = :t
                 order by a.name
                """)
            .param("t", artifactType)
            .param("f", format)
            .query(String.class)
            .list();
    }

    void insert(ArtifactRow a) {
        jdbc.sql("""
                insert into model_forge.artifact
                    (id, logical_urn, artifact_type, name, title, description,
                     current_version, created_at, updated_at)
                values
                    (:id, :urn, :type, :name, :title, :description,
                     :currentVersion, :createdAt, :updatedAt)
                """)
            .param("id", a.id())
            .param("urn", a.logicalUrn())
            .param("type", a.artifactType())
            .param("name", a.name())
            .param("title", a.title())
            .param("description", a.description())
            .param("currentVersion", a.currentVersion())
            .param("createdAt", RegistryTime.toOffset(a.createdAt()))
            .param("updatedAt", RegistryTime.toOffset(a.updatedAt()))
            .update();
    }

    /** Advances the current-version pointer (and bumps {@code updated_at}). */
    void updateCurrentVersion(UUID id, String currentVersion, java.time.Instant updatedAt) {
        jdbc.sql("update model_forge.artifact set current_version = :v, updated_at = :u where id = :id")
            .param("v", currentVersion)
            .param("u", RegistryTime.toOffset(updatedAt))
            .param("id", id)
            .update();
    }

    void touch(UUID id, java.time.Instant updatedAt) {
        jdbc.sql("update model_forge.artifact set updated_at = :u where id = :id")
            .param("u", RegistryTime.toOffset(updatedAt))
            .param("id", id)
            .update();
    }

    void updateName(String logicalUrn, String name) {
        jdbc.sql("update model_forge.artifact set name = :name where logical_urn = :urn")
            .param("name", name)
            .param("urn", logicalUrn)
            .update();
    }

    /** {@code logical_urn -> name} of the held artifacts among {@code logicalUrns}. */
    Map<String, String> namesByLogicalUrn(Collection<String> logicalUrns) {
        Map<String, String> names = new LinkedHashMap<>();
        jdbc.sql("select logical_urn, name from model_forge.artifact where logical_urn in (:urns)")
            .param("urns", logicalUrns)
            .query(rs -> {
                names.put(rs.getString("logical_urn"), rs.getString("name"));
            });
        return names;
    }

    /** Deletes the model_forge.artifact (versions, representations, references and namespace rows cascade). */
    boolean deleteByLogicalUrn(String logicalUrn) {
        return jdbc.sql("delete from model_forge.artifact where logical_urn = :urn")
            .param("urn", logicalUrn)
            .update() > 0;
    }

    private static ArtifactRow map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new ArtifactRow(
            rs.getObject("id", UUID.class),
            rs.getString("logical_urn"),
            rs.getString("artifact_type"),
            rs.getString("name"),
            rs.getString("title"),
            rs.getString("description"),
            rs.getString("current_version"),
            RegistryTime.toInstant(rs.getObject("created_at", OffsetDateTime.class)),
            RegistryTime.toInstant(rs.getObject("updated_at", OffsetDateTime.class)));
    }
}
