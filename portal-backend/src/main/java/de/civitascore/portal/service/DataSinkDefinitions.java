package de.civitascore.portal.service;

import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.modelregistry.PayloadKind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Reads and writes the definition of a Data storage in Model Forge: its type and the tables of a
 * POSTGIS storage or the entity types of an NGSI_LD storage. Each part carries the id of its row,
 * so a sink node and a Layer keep naming it across renames.
 */
@Component
@RequiredArgsConstructor
public class DataSinkDefinitions {

  static final String TABLES = "tables";
  static final String ENTITY_TYPES = "entityTypes";
  static final String ID = "id";
  static final String NAME = "name";
  static final String ENTITY_TYPE = "entityType";
  static final String ELEMENT = "element";

  private final ModelRegistryGateway modelRegistryGateway;

  /** A table of a POSTGIS storage as its definition names it; {@code id} is the id of its row. */
  public record TableDefinition(UUID id, String name, String element) {}

  /**
   * An entity type of an NGSI_LD storage as its definition names it; {@code id} is the id of its
   * row.
   */
  public record EntityTypeDefinition(UUID id, String entityType, String element) {}

  /** The tables the storage's definition names, in their stored order; empty without one. */
  public List<TableDefinition> tablesOf(DataSink sink) {
    return entriesOf(sink, TABLES, NAME).stream()
        .map(entry -> new TableDefinition(entry.id(), entry.name(), entry.element()))
        .toList();
  }

  /** The entity types the storage's definition names, in their stored order. */
  public List<EntityTypeDefinition> entityTypesOf(DataSink sink) {
    return entriesOf(sink, ENTITY_TYPES, ENTITY_TYPE).stream()
        .map(entry -> new EntityTypeDefinition(entry.id(), entry.name(), entry.element()))
        .toList();
  }

  /** The Data structure version of each part by the id of its row. */
  public Map<UUID, String> elementsById(DataSink sink) {
    Map<UUID, String> elements = new HashMap<>();
    entriesOf(
            sink,
            sink.getDataSinkType() == DataSinkType.NGSI_LD ? ENTITY_TYPES : TABLES,
            sink.getDataSinkType() == DataSinkType.NGSI_LD ? ENTITY_TYPE : NAME)
        .stream()
        .filter(entry -> entry.id() != null)
        .forEach(entry -> elements.put(entry.id(), entry.element()));
    return elements;
  }

  /** The Data structure version of each table by name, matched as PostgreSQL matches names. */
  public Map<String, String> elementsByName(DataSink sink) {
    Map<String, String> elements = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    tablesOf(sink).forEach(table -> elements.put(table.name(), table.element()));
    return elements;
  }

  /** The Data structure version of the named table, matched as PostgreSQL matches names. */
  public Optional<String> elementOf(DataSink sink, String tableName) {
    return Optional.ofNullable(elementsByName(sink).get(tableName));
  }

  /**
   * Stores the definition of a POSTGIS storage with these tables, or of any other storage without
   * parts, and mirrors the assigned pin onto the storage. Writes nothing when it did not change.
   */
  public void store(DataSink sink, List<TableDefinition> tables) {
    Map<String, Object> payload = basePayload(sink);
    if (sink.getDataSinkType() == DataSinkType.POSTGIS) {
      payload.put(
          TABLES,
          tables.stream()
              .map(table -> part(table.id(), NAME, table.name(), table.element()))
              .toList());
    }
    write(sink, payload);
  }

  /** Stores the definition of an NGSI_LD storage with these entity types. */
  public void storeEntityTypes(DataSink sink, List<EntityTypeDefinition> entityTypes) {
    Map<String, Object> payload = basePayload(sink);
    payload.put(
        ENTITY_TYPES,
        entityTypes.stream()
            .map(type -> part(type.id(), ENTITY_TYPE, type.entityType(), type.element()))
            .toList());
    write(sink, payload);
  }

  private static Map<String, Object> part(UUID id, String nameKey, String name, String element) {
    Map<String, Object> part = new LinkedHashMap<>();
    if (id != null) {
      part.put(ID, id.toString());
    }
    part.put(nameKey, name);
    part.put(ELEMENT, element);
    return part;
  }

  private static Map<String, Object> basePayload(DataSink sink) {
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("connectionType", sink.getDataSinkType().name().toLowerCase(Locale.ROOT));
    return payload;
  }

  private void write(DataSink sink, Map<String, Object> payload) {
    if (sink.getConfigurationUrn() != null
        && modelRegistryGateway.isUnchanged(sink.getConfigurationUrn(), payload, null)) {
      return;
    }
    ModelRegistryGateway.ModelPin pin =
        modelRegistryGateway.storePayload(
            PayloadKind.DATA_SINK,
            Optional.ofNullable(sink.getConfigurationLogicalUrn()),
            sink.getId(),
            sink.getDataSinkType().name().toLowerCase(Locale.ROOT) + "-storage",
            payload,
            null);
    if (sink.getConfigurationLogicalUrn() == null) {
      sink.setConfigurationLogicalUrn(pin.logicalUrn());
    }
    sink.setConfigurationUrn(pin.versionedUrn());
  }

  private record Entry(UUID id, String name, String element) {}

  /** The entries of a list in the definition; malformed entries are skipped. */
  private List<Entry> entriesOf(DataSink sink, String list, String key) {
    if (sink.getConfigurationUrn() == null) {
      return List.of();
    }
    Object entries =
        modelRegistryGateway
            .fetchPayload(sink.getConfigurationUrn())
            .map(ModelRegistryGateway.RegistryDocument::content)
            .map(content -> content.get(list))
            .orElse(null);
    if (!(entries instanceof List<?> raw)) {
      return List.of();
    }
    List<Entry> parsed = new ArrayList<>();
    for (Object entry : raw) {
      if (entry instanceof Map<?, ?> map
          && map.get(key) instanceof String name
          && map.get(ELEMENT) instanceof String element) {
        parsed.add(new Entry(idOf(map.get(ID)), name, element));
      }
    }
    return parsed;
  }

  private static UUID idOf(Object raw) {
    if (!(raw instanceof String text)) {
      return null;
    }
    try {
      return UUID.fromString(text);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
