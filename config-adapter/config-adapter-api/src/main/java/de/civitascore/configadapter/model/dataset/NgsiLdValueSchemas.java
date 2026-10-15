/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.model.dataset;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The validation data of one NGSI-LD entity type for the guard plugin: the NGSI-LD attribute type
 * per attribute, the JSON Schema of each attribute <b>value</b>, and the required attributes.
 *
 * <p>The plugin normalizes the payload forms (normalized, concise, keyValues) itself and validates
 * only the values. The APISIX validator implements draft-07, so a value schema holds only the
 * keywords of {@link #KEYWORDS}, which mean the same in draft-07 and 2020-12. Other keywords are
 * dropped; the value is then validated less strictly, never more strictly.
 *
 * <p>Value schema per NGSI-LD attribute type:
 *
 * <ul>
 *   <li>{@code Property}: the reduced Data structure property; a local {@code $ref} is resolved,
 *       another {@code $ref} gives no schema;
 *   <li>{@code GeoProperty}: {@code {"type":"object","required":["type"]}};
 *   <li>{@code Relationship}: {@code {"type":"string"}};
 *   <li>{@code LanguageProperty}: {@code {"type":"object"}}.
 * </ul>
 */
public final class NgsiLdValueSchemas {

  /** JSON Schema keywords kept in a value schema. */
  public static final Set<String> KEYWORDS =
      Set.of(
          "type",
          "enum",
          "minimum",
          "maximum",
          "minLength",
          "maxLength",
          "pattern",
          "format",
          "items",
          "properties",
          "required",
          "additionalProperties");

  /** Depth limit for nested and referenced schemas; deeper parts get no schema. */
  private static final int MAX_DEPTH = 16;

  private static final String[] LOCAL_DEF_PREFIXES = {"#/$defs/", "#/definitions/"};

  private NgsiLdValueSchemas() {}

  /**
   * The validation data of an entity type.
   *
   * @param attributes NGSI-LD attribute type per attribute name, in declaration order
   * @param valueSchemas value JSON Schema per attribute name; an attribute without an entry is not
   *     validated
   * @param required the required attribute names, in declaration order
   */
  public record EntityTypeSchemas(
      Map<String, String> attributes,
      Map<String, Map<String, Object>> valueSchemas,
      List<String> required) {
    public EntityTypeSchemas {
      attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
      valueSchemas = Collections.unmodifiableMap(new LinkedHashMap<>(valueSchemas));
      required = List.copyOf(required);
    }
  }

  /**
   * Builds the validation data from a Data structure JSON Schema.
   *
   * @throws IllegalArgumentException if the schema has no usable definition, or a property carries
   *     an unknown {@value NgsiLdSchema#NGSI_TYPE_MARKER} value
   */
  public static EntityTypeSchemas of(Map<String, Object> jsonSchema) {
    Map<String, String> attributes = NgsiLdSchema.attributeTypes(jsonSchema);
    DataStructureSchema.ResolvedDefinition definition =
        DataStructureSchema.resolveDefinition(jsonSchema);
    Map<String, Object> definitions = definitions(jsonSchema);

    Map<String, Map<String, Object>> valueSchemas = new LinkedHashMap<>();
    for (Map.Entry<String, String> attribute : attributes.entrySet()) {
      String name = attribute.getKey();
      Map<String, Object> schema =
          switch (attribute.getValue()) {
            case NgsiLdSchema.GEO_PROPERTY -> Map.of("type", "object", "required", List.of("type"));
            case NgsiLdSchema.RELATIONSHIP -> Map.of("type", "string");
            case NgsiLdSchema.LANGUAGE_PROPERTY -> Map.of("type", "object");
            default -> reduce(mapValue(definition.properties().get(name)), definitions, 0);
          };
      if (!schema.isEmpty()) {
        valueSchemas.put(name, schema);
      }
    }

    List<String> required = new ArrayList<>();
    for (String name : attributes.keySet()) {
      if (definition.required().contains(name)) {
        required.add(name);
      }
    }
    return new EntityTypeSchemas(attributes, valueSchemas, required);
  }

  /** The schema reduced to {@link #KEYWORDS}; empty if nothing is left. */
  private static Map<String, Object> reduce(
      Map<String, Object> spec, Map<String, Object> definitions, int depth) {
    if (depth > MAX_DEPTH) {
      return Map.of();
    }
    Object ref = spec.get("$ref");
    if (ref != null) {
      Map<String, Object> target = mapValue(definitions.get(localDefName(ref)));
      return target.isEmpty() ? Map.of() : reduce(target, definitions, depth + 1);
    }
    Map<String, Object> reduced = new LinkedHashMap<>();
    for (Map.Entry<String, Object> entry : spec.entrySet()) {
      String keyword = entry.getKey();
      Object value = entry.getValue();
      if (!KEYWORDS.contains(keyword)) {
        continue;
      }
      switch (keyword) {
        case "items" -> {
          if (value instanceof Map<?, ?>) {
            putIfNotEmpty(reduced, keyword, reduce(mapValue(value), definitions, depth + 1));
          }
        }
        case "properties" -> {
          Map<String, Object> properties = new LinkedHashMap<>();
          for (Map.Entry<String, Object> property : mapValue(value).entrySet()) {
            // An empty schema accepts every value, but keeps the name for additionalProperties.
            properties.put(
                property.getKey(), reduce(mapValue(property.getValue()), definitions, depth + 1));
          }
          reduced.put(keyword, properties);
        }
        case "additionalProperties" -> {
          if (value instanceof Boolean) {
            reduced.put(keyword, value);
          } else if (value instanceof Map<?, ?>) {
            reduced.put(keyword, reduce(mapValue(value), definitions, depth + 1));
          }
        }
        default -> reduced.put(keyword, value);
      }
    }
    return reduced;
  }

  private static void putIfNotEmpty(
      Map<String, Object> target, String key, Map<String, Object> value) {
    if (!value.isEmpty()) {
      target.put(key, value);
    }
  }

  private static String localDefName(Object ref) {
    if (ref instanceof String s) {
      for (String prefix : LOCAL_DEF_PREFIXES) {
        if (s.startsWith(prefix)) {
          return s.substring(prefix.length());
        }
      }
    }
    return null;
  }

  private static Map<String, Object> definitions(Map<String, Object> schema) {
    Map<String, Object> merged = new LinkedHashMap<>(mapValue(schema.get("definitions")));
    merged.putAll(mapValue(schema.get("$defs")));
    return merged;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> mapValue(Object value) {
    return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
  }
}
