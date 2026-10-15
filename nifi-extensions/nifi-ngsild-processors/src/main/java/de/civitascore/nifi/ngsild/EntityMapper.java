/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.nifi.ngsild;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;

/**
 * Turns one flat record into one NGSI-LD entity in normalized form.
 *
 * <p>Only the attributes the Attribute Types property names are allowed. Any other field rejects
 * the record, because the broker would store it under a name no Data structure knows.
 *
 * <p>Entity ids and Relationship objects carry the Dataset: {@code urn:ngsi-ld:<datasetId>:...}.
 */
final class EntityMapper {

  private static final String URN_PREFIX = "urn:ngsi-ld:";
  private static final String RELATIONSHIP_NAME_PREFIX = "ref";

  /** Unreserved, reserved and percent characters of RFC 3986, besides letters and digits. */
  private static final String URI_SYMBOLS = "-._~:/?#[]@!$&'()*+,;=%";

  /** The GeoJSON geometry types, the same list as in the NGSI-LD guard plugin. */
  private static final List<String> GEOJSON_TYPES =
      List.of(
          "Point",
          "MultiPoint",
          "LineString",
          "MultiLineString",
          "Polygon",
          "MultiPolygon",
          "GeometryCollection");

  private final ObjectMapper mapper;
  private final String datasetPrefix;
  private final String entityType;
  private final String idField;
  private final String contextUrl;
  private final Map<String, AttributeType> types;
  private final String observedAtField;

  EntityMapper(
      ObjectMapper mapper,
      String datasetId,
      String entityType,
      String idField,
      String contextUrl,
      Map<String, AttributeType> types,
      String observedAtField) {
    this.mapper = mapper;
    this.datasetPrefix = URN_PREFIX + datasetId + ":";
    this.entityType = entityType;
    this.idField = idField;
    this.contextUrl = contextUrl;
    this.types = types;
    this.observedAtField = observedAtField;
  }

  /**
   * Maps the record.
   *
   * @throws IllegalArgumentException with the reason, when the record cannot become an entity
   */
  ObjectNode toEntity(JsonNode record) {
    if (record == null || !record.isObject()) {
      throw new IllegalArgumentException("the content is not a JSON object");
    }
    JsonNode id = record.get(idField);
    if (id == null || !id.isValueNode() || id.isNull() || id.asText().isBlank()) {
      throw new IllegalArgumentException("the field '" + idField + "' holds no entity id");
    }
    String observedAt = observedAt(record);

    ObjectNode entity = mapper.createObjectNode();
    entity.put("id", datasetId(idField, entityType, id.asText()));
    entity.put("type", entityType);
    for (Map.Entry<String, JsonNode> field : record.properties()) {
      String name = field.getKey();
      if (name.equals(idField) || name.equals(observedAtField)) {
        continue;
      }
      AttributeType type = types.get(name);
      if (type == null) {
        throw new IllegalArgumentException("the field '" + name + "' is not an attribute");
      }
      if (field.getValue().isNull()) {
        continue;
      }
      ObjectNode attribute = entity.putObject(name);
      attribute.put("type", type.label());
      attribute.set(type.valueKey(), value(name, type, field.getValue()));
      if (observedAt != null) {
        attribute.put("observedAt", observedAt);
      }
    }
    entity.put("@context", contextUrl);
    return entity;
  }

  private String observedAt(JsonNode record) {
    if (observedAtField == null) {
      return null;
    }
    JsonNode value = record.get(observedAtField);
    if (value == null || value.isNull()) {
      return null;
    }
    if (!value.isTextual()) {
      throw new IllegalArgumentException(
          "the field '" + observedAtField + "' is not a date-time string");
    }
    return value.asText();
  }

  private JsonNode value(String name, AttributeType type, JsonNode value) {
    if (type == AttributeType.RELATIONSHIP) {
      if (!value.isValueNode() || value.asText().isBlank()) {
        throw new IllegalArgumentException("the field '" + name + "' holds no entity id");
      }
      return mapper.getNodeFactory().textNode(datasetId(name, targetType(name), value.asText()));
    }
    if (type != AttributeType.GEO_PROPERTY) {
      return value;
    }
    JsonNode geometry = value;
    if (value.isTextual()) {
      try {
        geometry = mapper.readTree(value.asText());
      } catch (JsonProcessingException e) {
        throw new IllegalArgumentException("the field '" + name + "' is not GeoJSON", e);
      }
    }
    if (!isGeoJson(geometry)) {
      throw new IllegalArgumentException(
          "the field '"
              + name
              + "' is not GeoJSON: it must be an object whose type is one of "
              + String.join(", ", GEOJSON_TYPES));
    }
    return geometry;
  }

  /** Same rule as the plugin: an object with a GeoJSON geometry type. */
  private static boolean isGeoJson(JsonNode value) {
    if (value == null || !value.isObject()) {
      return false;
    }
    JsonNode type = value.get("type");
    return type != null && type.isTextual() && GEOJSON_TYPES.contains(type.asText());
  }

  /**
   * Builds an id within the Dataset, the same rule as {@code NgsiLdIds.entityId} of the config
   * adapter (contract section 12, H-3 and H-9):
   *
   * <ol>
   *   <li>a value with the Dataset prefix whose type part is the type and whose local part is not
   *       empty stays. Any other value with the Dataset prefix loses the prefix, and rule 3 applies
   *       to the rest;
   *   <li>{@code urn:ngsi-ld:<type>:<local>} gets the Dataset after {@code urn:ngsi-ld:};
   *   <li>any other value becomes {@code urn:ngsi-ld:<datasetId>:<type>:<value>}.
   * </ol>
   *
   * <p>So the type part of the id is always the type (G-3).
   *
   * @param field the record field the value comes from, for the error message
   * @throws IllegalArgumentException when the value has whitespace or a character not allowed in a
   *     URI, or when nothing follows the Dataset prefix
   */
  private String datasetId(String field, String type, String value) {
    requireUriCharacters(field, value);
    String typePart = type + ":";
    String local = value;
    if (value.startsWith(datasetPrefix)) {
      String rest = value.substring(datasetPrefix.length());
      if (rest.startsWith(typePart) && rest.length() > typePart.length()) {
        return value;
      }
      if (rest.isEmpty()) {
        throw new IllegalArgumentException(
            "the field '"
                + field
                + "' is not a valid entity id: nothing follows the Dataset prefix");
      }
      local = rest;
    } else if (value.startsWith(URN_PREFIX + typePart)
        && value.length() > URN_PREFIX.length() + typePart.length()) {
      return datasetPrefix + value.substring(URN_PREFIX.length());
    }
    return datasetPrefix + typePart + local;
  }

  /** Rejects whitespace and every character that RFC 3986 does not allow in a URI. */
  private static void requireUriCharacters(String field, String value) {
    for (int i = 0; i < value.length(); i++) {
      if (!isUriCharacter(value.charAt(i))) {
        throw new IllegalArgumentException(
            "the field '"
                + field
                + "' is not a valid entity id: it has whitespace or a character not allowed in a"
                + " URI");
      }
    }
  }

  private static boolean isUriCharacter(char c) {
    return c >= 'a' && c <= 'z'
        || c >= 'A' && c <= 'Z'
        || c >= '0' && c <= '9'
        || URI_SYMBOLS.indexOf(c) >= 0;
  }

  /** The entity type a Relationship points to: the attribute name without "ref". */
  private static String targetType(String name) {
    return name.startsWith(RELATIONSHIP_NAME_PREFIX)
            && name.length() > RELATIONSHIP_NAME_PREFIX.length()
        ? name.substring(RELATIONSHIP_NAME_PREFIX.length())
        : name;
  }
}
