package db.migration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.owasp.encoder.Encode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Turns the Data sinks of each Dataset into one Data storage per type.
 *
 * <ul>
 *   <li>One sink of a type stays as the storage: the oldest active one with a definition, else the
 *       oldest active one, else the oldest waiting one. The others are merged into it.
 *   <li>Each POSTGIS sink becomes a table of the storage, with its state; a sink that waits for the
 *       drop of its table becomes a table that waits for it. Its Layers move to the table. A Layer
 *       of another sink type has no table and is removed.
 *   <li>Each entity type of an NGSI_LD sink becomes an entity type of the storage, with its Data
 *       structure version.
 *   <li>The storage definition in Model Forge lists the tables or entity types; a FROST definition
 *       keeps only its type.
 *   <li>Each sink node names the storage by {@code :latest} and gets what its sink held: the id of
 *       the table, the port and target structure, or the id of the entity type.
 *   <li>Pipeline links and DataSet manifests point at the storage; merged sinks and their Model
 *       Forge definitions are deleted.
 * </ul>
 *
 * <p>Each Dataset is migrated on its own rows only. A case that cannot be migrated keeps its data
 * and is logged with its Dataset. The documents change in place, so the versioned URNs the portal
 * holds stay valid.
 */
@Slf4j
public class V1_2_45__merge_data_sinks_per_type extends BaseJavaMigration {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Pattern VERSIONED_URN = Pattern.compile("^(.*):(\\d+\\.\\d+\\.\\d+)$");
  private static final Pattern ANY_VERSION = Pattern.compile("^(.*):([^:]+)$");
  private static final String POSTGIS = "POSTGIS";
  private static final String NGSI_LD = "NGSI_LD";
  private static final String FROST = "FROST";

  private record Sink(
      UUID id,
      UUID dataSetId,
      String type,
      boolean active,
      boolean provisioned,
      String logicalUrn,
      String unprovisionTableName,
      String strandedUrn) {

    /**
     * The definition a node may still name: the sink's own, or, for a sink that waits for its
     * removal, the definition it left in the registry because a node still names it.
     */
    String definitionUrn() {
      return logicalUrn != null ? logicalUrn : strandedUrn;
    }
  }

  /**
   * The storage a merged sink node now names, and what the node selects in it.
   *
   * @param waitsForRemoval whether the node's sink was waiting for its removal
   */
  private record Target(
      UUID dataSetId,
      String storageLogicalUrn,
      Map<String, String> selection,
      boolean waitsForRemoval) {}

  private record Representation(UUID id, UUID versionId, ObjectNode content) {}

  @Override
  public void migrate(Context context) {
    JdbcTemplate jdbc =
        new JdbcTemplate(new SingleConnectionDataSource(context.getConnection(), true));
    boolean hasRegistry =
        Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT to_regclass('model_forge.artifact') IS NOT NULL", Boolean.class));

    Map<String, List<Sink>> groups = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT id, dataset_id, data_sink_type, state, provisioned, configuration_logical_urn,
               unprovision_table_name
        FROM data_sinks
        ORDER BY dataset_id, data_sink_type, (state = 'ACTIVE') DESC,
                 (configuration_logical_urn IS NOT NULL) DESC, created_at, id
        """,
        rs -> {
          UUID id = rs.getObject(1, UUID.class);
          String logicalUrn = rs.getString(6);
          Sink sink =
              new Sink(
                  id,
                  rs.getObject(2, UUID.class),
                  rs.getString(3),
                  "ACTIVE".equals(rs.getString(4)),
                  rs.getBoolean(5),
                  logicalUrn,
                  rs.getString(7),
                  logicalUrn == null && hasRegistry ? strandedDefinition(jdbc, id) : null);
          groups
              .computeIfAbsent(sink.dataSetId() + "/" + sink.type(), _ -> new ArrayList<>())
              .add(sink);
        });

    Map<String, Target> targets = new HashMap<>();
    Map<String, String> survivorByMerged = new HashMap<>();
    for (List<Sink> group : groups.values()) {
      migrateGroup(jdbc, hasRegistry, group, targets, survivorByMerged);
    }
    if (hasRegistry) {
      rewritePipelines(jdbc, targets);
      rewriteManifests(jdbc, survivorByMerged);
    }
  }

  private static void migrateGroup(
      JdbcTemplate jdbc,
      boolean hasRegistry,
      List<Sink> group,
      Map<String, Target> targets,
      Map<String, String> survivorByMerged) {
    Sink survivor = group.getFirst();
    UUID dataSetId = survivor.dataSetId();
    Map<UUID, ObjectNode> configs = new HashMap<>();
    if (hasRegistry) {
      group.stream()
          .filter(sink -> sink.logicalUrn() != null)
          .forEach(sink -> {
            Representation current = currentRepresentation(jdbc, sink.logicalUrn());
            if (current != null) {
              configs.put(sink.id(), current.content());
            } else {
              log.warn(
                  "Dataset {}: data sink {} names a definition the registry does not hold",
                  dataSetId,
                  sink.id());
            }
          });
    }

    Map<UUID, UUID> tableBySink = new HashMap<>();
    List<String[]> definedParts = new ArrayList<>();
    if (POSTGIS.equals(survivor.type())) {
      Map<String, UUID> tableByName = new HashMap<>();
      for (Sink sink : group) {
        ObjectNode config = configs.get(sink.id());
        String name = sink.active() ? text(config, "tableName") : sink.unprovisionTableName();
        if (name == null) {
          if (sink.active()) {
            log.warn(
                "Dataset {}: POSTGIS data sink {} has no readable configuration with a table name;"
                    + " it gets no table, and its Layers are removed",
                dataSetId,
                sink.id());
          } else {
            log.warn(
                "Dataset {}: POSTGIS data sink {} waits for its removal without a table name; its"
                    + " table is not dropped",
                dataSetId,
                sink.id());
          }
          continue;
        }
        String key = name.toLowerCase(Locale.ROOT);
        UUID tableId = tableByName.get(key);
        if (tableId != null) {
          log.warn(
              "Dataset {}: data sink {} names table {} like another data sink; both now use one"
                  + " table",
              dataSetId,
              sink.id(),
              Encode.forJava(name));
        } else {
          tableId = UUID.randomUUID();
          tableByName.put(key, tableId);
          jdbc.update(
              """
              INSERT INTO data_sink_tables
                (id, created_at, dataset_id, data_sink_id, name, provisioned, state)
              VALUES (?, now(), ?, ?, ?, ?, ?)
              """,
              tableId,
              dataSetId,
              survivor.id(),
              name,
              sink.provisioned() || !sink.active(),
              sink.active() ? "ACTIVE" : "PENDING_UNPROVISION");
          if (sink.active() && text(config, "element") != null) {
            definedParts.add(new String[] {name, text(config, "element"), tableId.toString()});
          } else if (sink.active()) {
            log.warn(
                "Dataset {}: table {} of data sink {} has no Data structure version; the release"
                    + " fails until the table gets one",
                dataSetId,
                Encode.forJava(name),
                sink.id());
          }
        }
        tableBySink.put(sink.id(), tableId);
      }
      for (Sink sink : group) {
        UUID tableId = tableBySink.get(sink.id());
        if (tableId != null) {
          jdbc.update(
              "UPDATE layers SET data_sink_table_id = ? WHERE datasink_id = ?", tableId, sink.id());
        } else {
          deleteLayersOf(jdbc, sink.id());
        }
      }
    }

    Map<String, String> entityTypeIds = new HashMap<>();
    if (NGSI_LD.equals(survivor.type())) {
      List<String[]> entityTypes = migrateEntityTypes(jdbc, survivor, group, configs);
      entityTypes.forEach(part -> entityTypeIds.put(part[0], part[2]));
      definedParts.addAll(entityTypes);
    }
    if (!POSTGIS.equals(survivor.type())) {
      for (Sink sink : group) {
        int removed = deleteLayersOf(jdbc, sink.id());
        if (removed > 0) {
          log.warn(
              "Dataset {}: {} Layers of {} data sink {} have no table and are removed",
              dataSetId,
              removed,
              sink.type(),
              sink.id());
        }
      }
    }

    for (Sink sink : group) {
      if (sink.definitionUrn() != null) {
        Map<String, String> selection =
            sink.active() || !POSTGIS.equals(sink.type())
                ? selectionOf(survivor.type(), configs.get(sink.id()))
                : new LinkedHashMap<>();
        if (POSTGIS.equals(sink.type()) && tableBySink.containsKey(sink.id())) {
          selection.put("tableId", tableBySink.get(sink.id()).toString());
        }
        String entityType = text(configs.get(sink.id()), "entityType");
        if (NGSI_LD.equals(sink.type()) && entityTypeIds.containsKey(entityType)) {
          selection.put("entityTypeId", entityTypeIds.get(entityType));
        }
        targets.put(
            sink.definitionUrn(),
            new Target(dataSetId, survivor.logicalUrn(), selection, !sink.active()));
      }
    }

    boolean provisioned = group.stream().anyMatch(Sink::provisioned);
    jdbc.update("UPDATE data_sinks SET provisioned = ? WHERE id = ?", provisioned, survivor.id());
    if (hasRegistry && survivor.logicalUrn() != null) {
      rewriteDefinition(jdbc, survivor, definedParts);
    }

    for (Sink merged : group.subList(1, group.size())) {
      if (!merged.active() && FROST.equals(merged.type())) {
        log.warn(
            "Dataset {}: removed FROST data sink {} is merged into the active one; its data stays",
            dataSetId,
            merged.id());
      } else if (!merged.active() && NGSI_LD.equals(merged.type())) {
        log.warn(
            "Dataset {}: removed NGSI_LD data sink {} is merged into the active one; the next"
                + " release deletes its entities of types the active one does not have",
            dataSetId,
            merged.id());
      }
      jdbc.update(
          """
          INSERT INTO pipeline_data_sinks (pipeline_id, data_sink_id)
          SELECT pipeline_id, ? FROM pipeline_data_sinks WHERE data_sink_id = ?
          ON CONFLICT DO NOTHING
          """,
          survivor.id(),
          merged.id());
      // The Layer column to the Data sink still exists here and must not block the delete.
      jdbc.update(
          "UPDATE layers SET datasink_id = ? WHERE datasink_id = ?", survivor.id(), merged.id());
      jdbc.update("DELETE FROM data_sinks WHERE id = ?", merged.id());
      if (merged.definitionUrn() != null && survivor.logicalUrn() == null) {
        log.warn(
            "Dataset {}: data sink {} is merged into data sink {} without a definition; its"
                + " definition stays for the sink nodes that name it",
            dataSetId,
            merged.id(),
            survivor.id());
      } else if (merged.definitionUrn() != null) {
        survivorByMerged.put(merged.definitionUrn(), survivor.logicalUrn());
        if (hasRegistry) {
          jdbc.update(
              "DELETE FROM model_forge.artifact WHERE logical_urn = ?", merged.definitionUrn());
        }
      }
    }
    if (group.size() > 1) {
      log.info(
          "Dataset {}: merged {} {} data sinks into data sink {}",
          dataSetId,
          group.size(),
          survivor.type(),
          survivor.id());
    }
  }

  /**
   * One entity type per name, with the version the first active sink names; the save of a sink kept
   * one version per entity type, so a second version is logged and dropped.
   */
  private static List<String[]> migrateEntityTypes(
      JdbcTemplate jdbc, Sink survivor, List<Sink> group, Map<UUID, ObjectNode> configs) {
    Map<String, String> elementByType = new LinkedHashMap<>();
    Map<String, Boolean> provisionedByType = new HashMap<>();
    for (Sink sink : group) {
      ObjectNode config = configs.get(sink.id());
      String entityType = text(config, "entityType");
      String element = text(config, "element");
      if (!sink.active()) {
        continue;
      }
      if (entityType == null || element == null) {
        log.warn(
            "Dataset {}: NGSI_LD data sink {} has no readable entity type and version; it gets no"
                + " entity type, and its entities stay",
            survivor.dataSetId(),
            sink.id());
        continue;
      }
      String known = elementByType.putIfAbsent(entityType, element);
      if (known != null && !known.equals(element)) {
        log.warn(
            "Dataset {}: entity type {} of data sink {} has another Data structure version; the"
                + " storage keeps {}",
            survivor.dataSetId(),
            Encode.forJava(entityType),
            sink.id(),
            Encode.forJava(known));
      }
      provisionedByType.merge(entityType, sink.provisioned(), Boolean::logicalOr);
    }
    List<String[]> parts = new ArrayList<>();
    elementByType.forEach((entityType, element) -> {
      UUID id = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO data_sink_entity_types
            (id, created_at, dataset_id, data_sink_id, entity_type, provisioned)
          VALUES (?, now(), ?, ?, ?, ?)
          """,
          id,
          survivor.dataSetId(),
          survivor.id(),
          entityType,
          provisionedByType.get(entityType));
      parts.add(new String[] {entityType, element, id.toString()});
    });
    return parts;
  }

  /** The definition a removed sink left behind, named by the sink's id. */
  private static String strandedDefinition(JdbcTemplate jdbc, UUID sinkId) {
    List<String> urns =
        jdbc.queryForList(
            """
            SELECT logical_urn FROM model_forge.artifact
            WHERE artifact_type = 'datasink' AND logical_urn LIKE ?
            """,
            String.class,
            "%:" + sinkId);
    return urns.size() == 1 ? urns.getFirst() : null;
  }

  /** What a node of the merged sink selects, from the sink's former configuration. */
  private static Map<String, String> selectionOf(String type, ObjectNode config) {
    Map<String, String> selection = new LinkedHashMap<>();
    // A table or an entity type is named by the id of its row, known once the row exists.
    if (FROST.equals(type)) {
      putIfPresent(selection, "port", text(config, "port"));
      putIfPresent(selection, "element", text(config, "element"));
    }
    return selection;
  }

  /**
   * @param parts the {@code [name, element, id]} entries of the tables of a POSTGIS storage or the
   *     entity types of an NGSI_LD storage
   */
  private static void rewriteDefinition(JdbcTemplate jdbc, Sink survivor, List<String[]> parts) {
    ObjectNode content = JSON.createObjectNode();
    content.put("connectionType", survivor.type().toLowerCase(Locale.ROOT));
    String list = POSTGIS.equals(survivor.type()) ? "tables" : "entityTypes";
    String key = POSTGIS.equals(survivor.type()) ? "name" : "entityType";
    if (!parts.isEmpty() || POSTGIS.equals(survivor.type())) {
      ArrayNode array = content.putArray(list);
      parts.stream()
          .sorted(Comparator.comparing(part -> part[0]))
          .forEach(part ->
              array.addObject().put("id", part[2]).put(key, part[0]).put("element", part[1]));
    }
    for (Representation representation : representations(jdbc, survivor.logicalUrn())) {
      ObjectNode stamped = content.deepCopy();
      copyIfPresent(representation.content(), stamped, "$schema", "id", "title", "description");
      updateContent(jdbc, representation.id(), stamped);
      jdbc.update(
          """
          DELETE FROM model_forge.artifact_reference
          WHERE from_version_id = ? AND reference_type = 'datasink-element'
          """,
          representation.versionId());
      int sort = 0;
      for (JsonNode part : stamped.path(list)) {
        insertReference(
            jdbc,
            representation.versionId(),
            part.get("element").asString(),
            "datasink-element",
            part.get(key).asString(),
            sort++);
      }
    }
  }

  /**
   * Points every sink node of a merged sink at its storage by {@code :latest} and gives it what its
   * sink held, then derives the node edges again. Only a Pipeline of the sink's Dataset changes.
   */
  private static void rewritePipelines(JdbcTemplate jdbc, Map<String, Target> targets) {
    Map<UUID, String> pipelineUrns = new HashMap<>();
    Map<UUID, UUID> pipelineDataSets = new HashMap<>();
    List<Representation> pipelines =
        jdbc.query(
            """
            SELECT r.id, r.version_id, r.content_jsonb::text, a.logical_urn, p.dataset_id
            FROM model_forge.artifact a
              JOIN model_forge.artifact_version v ON v.artifact_id = a.id
              JOIN model_forge.artifact_representation r ON r.version_id = v.id
              LEFT JOIN pipelines p ON p.model_logical_urn = a.logical_urn
            WHERE a.artifact_type = 'pipeline'
              AND jsonb_typeof(r.content_jsonb -> 'nodes') = 'array'
            """,
            (rs, row) -> {
              pipelineUrns.put(rs.getObject(2, UUID.class), rs.getString(4));
              pipelineDataSets.put(rs.getObject(2, UUID.class), rs.getObject(5, UUID.class));
              return new Representation(
                  rs.getObject(1, UUID.class),
                  rs.getObject(2, UUID.class),
                  (ObjectNode) JSON.readTree(rs.getString(3)));
            });
    int rewritten = 0;
    for (Representation pipeline : pipelines) {
      boolean changed = false;
      for (JsonNode node : pipeline.content().get("nodes")) {
        if (!(node instanceof ObjectNode object) || !"sink".equals(text(object, "kind"))) {
          continue;
        }
        Target target = targets.get(logicalOf(text(object, "sinkRef")));
        if (target == null) {
          continue;
        }
        if (!target.dataSetId().equals(pipelineDataSets.get(pipeline.versionId()))) {
          log.warn(
              "Dataset {}: sink node {} of Pipeline {} of another Dataset names a data sink of this"
                  + " Dataset; it is left unchanged",
              target.dataSetId(),
              Encode.forJava(text(object, "id")),
              Encode.forJava(pipelineUrns.get(pipeline.versionId())));
          continue;
        }
        if (target.storageLogicalUrn() == null) {
          log.warn(
              "Dataset {}: sink node {} of Pipeline {} names a data sink without a definition; it"
                  + " is left unchanged",
              target.dataSetId(),
              Encode.forJava(text(object, "id")),
              Encode.forJava(pipelineUrns.get(pipeline.versionId())));
          continue;
        }
        object.put("sinkRef", target.storageLogicalUrn() + ":latest");
        target.selection().forEach(object::put);
        if (target.waitsForRemoval()) {
          log.warn(
              "Dataset {}: sink node {} of Pipeline {} wrote into a data sink that waits for its"
                  + " removal; it now selects what waits for the next release, remove the node",
              target.dataSetId(),
              Encode.forJava(text(object, "id")),
              Encode.forJava(pipelineUrns.get(pipeline.versionId())));
        }
        if (target.selection().isEmpty()) {
          log.warn(
              "Dataset {}: sink node {} of Pipeline {} gets no selection, because its data sink"
                  + " had no readable configuration; complete the node before the release",
              target.dataSetId(),
              Encode.forJava(text(object, "id")),
              Encode.forJava(pipelineUrns.get(pipeline.versionId())));
        }
        changed = true;
      }
      if (!changed) {
        continue;
      }
      rewritten++;
      updateContent(jdbc, pipeline.id(), pipeline.content());
      jdbc.update(
          """
          DELETE FROM model_forge.artifact_reference
          WHERE from_version_id = ?
            AND ((reference_type = 'pipeline-node' AND reference_name = 'sink')
                 OR reference_type = 'sink-node-element')
          """,
          pipeline.versionId());
      int sort = 1000;
      for (JsonNode node : pipeline.content().get("nodes")) {
        if (!"sink".equals(text(node, "kind"))) {
          continue;
        }
        if (text(node, "sinkRef") != null) {
          insertReference(
              jdbc, pipeline.versionId(), text(node, "sinkRef"), "pipeline-node", "sink", sort++);
        }
        if (text(node, "element") != null) {
          insertReference(
              jdbc,
              pipeline.versionId(),
              text(node, "element"),
              "sink-node-element",
              text(node, "id"),
              sort++);
        }
      }
    }
    log.info("Pointed the sink nodes of {} Pipeline versions at their Data storage", rewritten);
  }

  /** Replaces a merged sink in each DataSet manifest by its storage. */
  private static void rewriteManifests(JdbcTemplate jdbc, Map<String, String> survivorByMerged) {
    if (survivorByMerged.isEmpty()) {
      return;
    }
    List<Representation> manifests =
        jdbc.query(
            """
            SELECT r.id, r.version_id, r.content_jsonb::text
            FROM model_forge.artifact a
              JOIN model_forge.artifact_version v ON v.artifact_id = a.id
              JOIN model_forge.artifact_representation r ON r.version_id = v.id
            WHERE a.artifact_type = 'dataset'
              AND jsonb_typeof(r.content_jsonb -> 'dataSinkRefs') = 'array'
            """,
            (rs, row) ->
                new Representation(
                    rs.getObject(1, UUID.class),
                    rs.getObject(2, UUID.class),
                    (ObjectNode) JSON.readTree(rs.getString(3))));
    Set<String> survivors = new HashSet<>(survivorByMerged.values());
    for (Representation manifest : manifests) {
      Set<String> refs = new LinkedHashSet<>();
      boolean changed = false;
      for (JsonNode ref : manifest.content().get("dataSinkRefs")) {
        String urn = ref.asString();
        String replacement = survivorByMerged.get(logicalOf(urn));
        changed |= replacement != null;
        // A survivor that the manifest names pinned is named in its unpinned form once.
        refs.add(
            replacement != null
                ? replacement
                : survivors.contains(logicalOf(urn)) ? logicalOf(urn) : urn);
      }
      if (!changed) {
        continue;
      }
      ArrayNode array = manifest.content().putArray("dataSinkRefs");
      refs.forEach(array::add);
      updateContent(jdbc, manifest.id(), manifest.content());
      jdbc.update(
          """
          DELETE FROM model_forge.artifact_reference
          WHERE from_version_id = ? AND reference_type = 'dataset-ref'
            AND reference_name = 'datasink'
          """,
          manifest.versionId());
      int sort = 1000;
      for (String urn : refs) {
        insertReference(jdbc, manifest.versionId(), urn, "dataset-ref", "datasink", sort++);
      }
    }
  }

  private static Representation currentRepresentation(JdbcTemplate jdbc, String logicalUrn) {
    List<Representation> found =
        jdbc.query(
            """
            SELECT r.id, r.version_id, r.content_jsonb::text
            FROM model_forge.artifact a
              JOIN model_forge.artifact_version v
                ON v.artifact_id = a.id AND v.version = a.current_version
              JOIN model_forge.artifact_representation r ON r.version_id = v.id
            WHERE a.logical_urn = ? AND jsonb_typeof(r.content_jsonb) = 'object'
            """,
            (rs, row) ->
                new Representation(
                    rs.getObject(1, UUID.class),
                    rs.getObject(2, UUID.class),
                    (ObjectNode) JSON.readTree(rs.getString(3))),
            logicalUrn);
    return found.isEmpty() ? null : found.getFirst();
  }

  private static List<Representation> representations(JdbcTemplate jdbc, String logicalUrn) {
    return jdbc.query(
        """
        SELECT r.id, r.version_id, r.content_jsonb::text
        FROM model_forge.artifact a
          JOIN model_forge.artifact_version v ON v.artifact_id = a.id
          JOIN model_forge.artifact_representation r ON r.version_id = v.id
        WHERE a.logical_urn = ? AND jsonb_typeof(r.content_jsonb) = 'object'
        """,
        (rs, row) ->
            new Representation(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                (ObjectNode) JSON.readTree(rs.getString(3))),
        logicalUrn);
  }

  private static void updateContent(JdbcTemplate jdbc, UUID representationId, JsonNode content) {
    String json = JSON.writeValueAsString(content);
    jdbc.update(
        """
        UPDATE model_forge.artifact_representation
        SET content_jsonb = ?::jsonb,
            content_text = CASE WHEN content_text IS NULL THEN NULL ELSE (?::jsonb)::text END,
            content_hash = encode(sha256(convert_to((?::jsonb)::text, 'UTF8')), 'hex')
        WHERE id = ?
        """,
        json,
        json,
        json,
        representationId);
  }

  /** Inserts an edge resolved as Model Forge resolves it: a pinned target names its version. */
  private static void insertReference(
      JdbcTemplate jdbc, UUID fromVersionId, String targetUrn, String type, String name, int sort) {
    Matcher versioned = VERSIONED_URN.matcher(targetUrn);
    String logicalUrn = logicalOf(targetUrn);
    String version = versioned.matches() ? versioned.group(2) : null;
    jdbc.update(
        """
        INSERT INTO model_forge.artifact_reference
          (id, from_version_id, target_urn, target_artifact_id, target_version_id,
           reference_type, reference_name, sort_order, created_at)
        VALUES (?, ?, ?,
          (SELECT id FROM model_forge.artifact WHERE logical_urn = ?),
          (SELECT av.id FROM model_forge.artifact_version av
             JOIN model_forge.artifact a ON a.id = av.artifact_id
           WHERE a.logical_urn = ? AND av.version = ?),
          ?, ?, ?, now())
        """,
        UUID.randomUUID(),
        fromVersionId,
        targetUrn,
        logicalUrn,
        logicalUrn,
        version,
        type,
        name,
        sort);
  }

  /** Returns how many Layers were removed. */
  private static int deleteLayersOf(JdbcTemplate jdbc, UUID sinkId) {
    jdbc.update(
        "DELETE FROM layer_alternative_styles WHERE layer_id IN"
            + " (SELECT id FROM layers WHERE datasink_id = ?)",
        sinkId);
    return jdbc.update("DELETE FROM layers WHERE datasink_id = ?", sinkId);
  }

  /** The URN without its version; a URN that names none stays as it is. */
  private static String logicalOf(String urn) {
    if (urn == null) {
      return null;
    }
    Matcher withVersion = ANY_VERSION.matcher(urn);
    if (withVersion.matches()
        && (withVersion.group(2).equals("latest") || VERSIONED_URN.matcher(urn).matches())) {
      return withVersion.group(1);
    }
    return urn;
  }

  private static String text(JsonNode node, String field) {
    JsonNode value = node == null ? null : node.get(field);
    return value != null && value.isString() && !value.asString().isBlank()
        ? value.asString()
        : null;
  }

  private static void putIfPresent(Map<String, String> map, String key, String value) {
    if (value != null) {
      map.put(key, value);
    }
  }

  private static void copyIfPresent(ObjectNode from, ObjectNode to, String... fields) {
    for (String field : fields) {
      if (from.has(field)) {
        to.set(field, from.get(field));
      }
    }
  }
}
