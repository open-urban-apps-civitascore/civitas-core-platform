package db.migration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Gives every Data structure version without a model an empty model, numbered as the next major of
 * its Data structure in the order the versions were created. A number such a version had is given
 * up, since no model stood behind it.
 *
 * <p>The registry tables are written directly, so the change runs once together with the schema.
 * The rows are a copy of what storing an empty model writes, because a later change there must not
 * change what this migration wrote.
 */
@Slf4j
public class V1_2_36__empty_model_for_versions_without_one extends BaseJavaMigration {

  /** The Flyway placeholder with the logical URN of a Data structure model, without its id. */
  public static final String URN_PREFIX_PLACEHOLDER = "data-structure-urn-prefix";

  private static final int TYPE_SEGMENT = 4;
  private static final int ID_SEGMENT = 6;
  private static final ObjectMapper JSON = new ObjectMapper();

  private record Version(UUID id, UUID dataStructureId, String name, String modelLogicalUrn) {}

  private record Artifact(UUID id, String currentVersion) {}

  @Override
  public void migrate(Context context) {
    JdbcTemplate jdbc =
        new JdbcTemplate(new SingleConnectionDataSource(context.getConnection(), true));
    List<Version> versions =
        jdbc.query(
            """
            SELECT dsv.id, ds.id, ds.name, ds.model_logical_urn
            FROM data_structure_versions dsv
              JOIN data_structures ds ON ds.id = dsv.data_structure_id
            WHERE dsv.model_urn IS NULL
            ORDER BY dsv.created_at, dsv.id
            """,
            (rs, row) ->
                new Version(
                    rs.getObject(1, UUID.class),
                    rs.getObject(2, UUID.class),
                    rs.getString(3),
                    rs.getString(4)));
    jdbc.update("UPDATE data_structure_versions SET version = NULL WHERE model_urn IS NULL");

    Map<UUID, String> logicalUrns = new HashMap<>();
    for (Version version : versions) {
      String logicalUrn =
          logicalUrns.computeIfAbsent(
              version.dataStructureId(), id -> logicalUrnOf(jdbc, context, version));
      String number = storeEmptyModel(jdbc, logicalUrn, version.name());
      jdbc.update(
          "UPDATE data_structure_versions SET model_urn = ?, version = ? WHERE id = ?",
          logicalUrn + ":" + number,
          number,
          version.id());
    }
    log.info("Gave {} data structure versions an empty model", versions.size());
  }

  private static String logicalUrnOf(JdbcTemplate jdbc, Context context, Version version) {
    if (version.modelLogicalUrn() != null) {
      return version.modelLogicalUrn();
    }
    String prefix = context.getConfiguration().getPlaceholders().get(URN_PREFIX_PLACEHOLDER);
    if (prefix == null) {
      throw new IllegalStateException(
          "The Flyway placeholder " + URN_PREFIX_PLACEHOLDER + " is not set");
    }
    String logicalUrn = prefix + ":" + version.dataStructureId();
    jdbc.update(
        "UPDATE data_structures SET model_logical_urn = ? WHERE id = ?",
        logicalUrn,
        version.dataStructureId());
    return logicalUrn;
  }

  /** Adds the next major of the artifact, created at 1.0.0 when the registry holds none. */
  private static String storeEmptyModel(JdbcTemplate jdbc, String logicalUrn, String name) {
    boolean element = "element".equals(logicalUrn.split(":")[TYPE_SEGMENT]);
    String format = element ? "jsonschema" : "core-json";
    String title = element || name == null || name.isBlank() ? null : name;
    String content =
        JSON.writeValueAsString(element ? elementOf(logicalUrn) : groupingOf(logicalUrn, title));
    Artifact artifact =
        jdbc
            .query(
                "SELECT id, current_version FROM model_forge.artifact WHERE logical_urn = ?",
                (rs, row) -> new Artifact(rs.getObject(1, UUID.class), rs.getString(2)),
                logicalUrn)
            .stream()
            .findFirst()
            .orElse(null);

    UUID artifactId;
    String number;
    if (artifact == null) {
      artifactId = UUID.randomUUID();
      number = "1.0.0";
      jdbc.update(
          """
          INSERT INTO model_forge.artifact
            (id, logical_urn, artifact_type, name, title, description, current_version,
             created_at, updated_at)
          VALUES (?, ?, ?, ?, NULL, NULL, ?, now(), now())
          """,
          artifactId,
          logicalUrn,
          element ? "element" : "datastructure",
          title != null ? title : logicalUrn.split(":")[ID_SEGMENT],
          number);
      jdbc.update(
          """
          UPDATE model_forge.artifact_reference SET target_artifact_id = ?
          WHERE target_artifact_id IS NULL
            AND (target_urn = ? OR starts_with(target_urn, ? || ':'))
          """,
          artifactId,
          logicalUrn,
          logicalUrn);
    } else {
      artifactId = artifact.id();
      number = nextMajor(artifact.currentVersion());
      jdbc.update(
          """
          UPDATE model_forge.artifact
          SET current_version = ?, updated_at = now(), name = coalesce(?, name)
          WHERE id = ?
          """,
          number,
          title,
          artifactId);
    }

    UUID versionId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO model_forge.artifact_version
          (id, artifact_id, version, primary_format, title, description, created_at, created_by)
        VALUES (?, ?, ?, ?, NULL, NULL, now(), NULL)
        """,
        versionId,
        artifactId,
        number,
        format);
    jdbc.update(
        """
        INSERT INTO model_forge.artifact_representation
          (id, version_id, format, content_type, content_jsonb, content_text, content_hash,
           generation, created_at)
        VALUES (?, ?, ?, 'application/json', ?::jsonb, NULL,
          encode(sha256(convert_to(?, 'UTF8')), 'hex'), 'stored', now())
        """,
        UUID.randomUUID(),
        versionId,
        format,
        content,
        content);
    jdbc.update(
        """
        UPDATE model_forge.artifact_reference SET target_version_id = ?
        WHERE target_urn = ? AND target_version_id IS NULL
        """,
        versionId,
        logicalUrn + ":" + number);
    return number;
  }

  private static ObjectNode groupingOf(String logicalUrn, String title) {
    ObjectNode grouping = JSON.createObjectNode();
    grouping.put("$schema", "https://json-schema.org/draft/2020-12/schema");
    grouping.put("$id", logicalUrn);
    if (title != null) {
      grouping.put("title", title);
    }
    grouping.putObject("$defs");
    return grouping;
  }

  private static ObjectNode elementOf(String logicalUrn) {
    return JSON.createObjectNode().put("$id", logicalUrn);
  }

  private static String nextMajor(String currentVersion) {
    int major = currentVersion == null ? 0 : Integer.parseInt(currentVersion.split("\\.")[0]);
    return (major + 1) + ".0.0";
  }
}
