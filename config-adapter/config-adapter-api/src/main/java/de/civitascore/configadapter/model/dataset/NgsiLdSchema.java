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

import de.civitascore.configadapter.model.postgis.GeometryType;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Maps a DataStructure JSON Schema onto NGSI-LD. The APISIX adapter and the NiFi adapter both read
 * the attribute types from here, so the guard plugin validation and the entity writer agree on one
 * attribute set. The entity id rule is in {@link NgsiLdIds}.
 *
 * <p>Rules for the NGSI-LD attribute type of a property, in order:
 *
 * <ol>
 *   <li>the property carries {@value #NGSI_TYPE_MARKER} with one of the four NGSI-LD attribute
 *       types → that type;
 *   <li>the property is a {@code $ref} to a GeoJSON geometry schema, or an {@code anyOf} ("Multiple
 *       data types") in which every branch is such a {@code $ref} → {@code GeoProperty};
 *   <li>the name starts with {@code ref} and the value is a {@code format: uri} string (or an array
 *       of such strings) → {@code Relationship};
 *   <li>otherwise → {@code Property}.
 * </ol>
 *
 * <p>An {@code anyOf} that allows a geometry and also a value that is no geometry is rejected
 * (unless the property carries {@value #NGSI_TYPE_MARKER}): NGSI-LD reads a GeoJSON geometry in
 * concise form as a {@code GeoProperty}, so the guard plugin and the entity writer refuse it in a
 * {@code Property}, and a text in a {@code GeoProperty}. A list of such values stays a {@code
 * Property}.
 *
 * <p>The properties {@code id} and {@code type} are the entity id and type, not attributes. Any
 * other member name of an NGSI-LD entity or attribute ({@code value}, {@code observedAt}, …, see
 * {@link NgsiLdCoreTerms#isReservedAttributeName(String)}) is rejected as an attribute name (W-4),
 * and so is a core term that the broker does not define ({@link
 * NgsiLdCoreTerms#isNotInBrokerCore(String)}, X-6). The definition is resolved through {@link
 * DataStructureSchema#resolveDefinition(Map)}, like the PostGIS table mapper does.
 */
public final class NgsiLdSchema {

  /** JSON Schema extension keyword that sets the NGSI-LD attribute type explicitly. */
  public static final String NGSI_TYPE_MARKER = "x-core-ngsi-type";

  public static final String PROPERTY = "Property";
  public static final String RELATIONSHIP = "Relationship";
  public static final String GEO_PROPERTY = "GeoProperty";
  public static final String LANGUAGE_PROPERTY = "LanguageProperty";

  /** The four NGSI-LD attribute types this platform supports. */
  public static final Set<String> ATTRIBUTE_TYPES =
      Set.of(PROPERTY, RELATIONSHIP, GEO_PROPERTY, LANGUAGE_PROPERTY);

  /** Default entity id field when the schema marks no primary key. */
  public static final String DEFAULT_ID_FIELD = "id";

  /** Members of the entity, not attributes. A Smart Data Models schema can declare them (R-10). */
  private static final Set<String> ENTITY_MEMBERS = Set.of("id", "type", "@context");

  private static final String RELATIONSHIP_PREFIX = "ref";
  private static final String GEOJSON_SCHEMA_MARKER = "geojson.org/schema/";

  private NgsiLdSchema() {}

  /**
   * The NGSI-LD attribute type per attribute name, in declaration order. {@code id}, {@code type}
   * and {@code @context} are excluded.
   *
   * @throws IllegalArgumentException if the schema has no usable definition, a property carries an
   *     unknown {@value #NGSI_TYPE_MARKER} value, or a property name is a member name of NGSI-LD
   */
  public static Map<String, String> attributeTypes(Map<String, Object> jsonSchema) {
    if (jsonSchema == null) {
      throw new IllegalArgumentException("dataStructure JSON Schema must not be null");
    }
    Map<String, Object> properties = DataStructureSchema.resolveDefinition(jsonSchema).properties();
    if (properties.isEmpty()) {
      throw new IllegalArgumentException(
          "dataStructure JSON Schema has no usable definition with properties; cannot derive"
              + " NGSI-LD attributes");
    }
    LinkedHashMap<String, String> types = new LinkedHashMap<>();
    for (Map.Entry<String, Object> property : properties.entrySet()) {
      String name = property.getKey();
      if (ENTITY_MEMBERS.contains(name)) {
        continue;
      }
      if (NgsiLdCoreTerms.isReservedAttributeName(name)) {
        throw new IllegalArgumentException(
            "dataStructure property '"
                + name
                + "' is a member name of NGSI-LD and cannot be an NGSI-LD attribute");
      }
      if (NgsiLdCoreTerms.isNotInBrokerCore(name)) {
        throw new IllegalArgumentException(
            "dataStructure property '"
                + name
                + "' is a term of the NGSI-LD core context that the broker does not define and"
                + " cannot be an NGSI-LD attribute");
      }
      types.put(name, attributeType(name, mapValue(property.getValue())));
    }
    return Collections.unmodifiableMap(types);
  }

  /**
   * The record field that holds the entity id: the single {@code x-core-primaryKey} property (the
   * first one, if the schema marks a composite key), else {@value #DEFAULT_ID_FIELD}.
   */
  public static String idField(Map<String, Object> jsonSchema) {
    List<String> primaryKey = DataStructureSchema.primaryKeyColumns(jsonSchema);
    return primaryKey.isEmpty() ? DEFAULT_ID_FIELD : primaryKey.get(0);
  }

  private static String attributeType(String name, Map<String, Object> spec) {
    Object explicit = spec.get(NGSI_TYPE_MARKER);
    if (explicit != null) {
      if (explicit instanceof String type && ATTRIBUTE_TYPES.contains(type)) {
        return type;
      }
      throw new IllegalArgumentException(
          "Property '"
              + name
              + "' has an unknown "
              + NGSI_TYPE_MARKER
              + " value '"
              + explicit
              + "'; allowed: "
              + ATTRIBUTE_TYPES);
    }
    if (isGeoJsonGeometry(stringValue(spec.get("$ref")))) {
      return GEO_PROPERTY;
    }
    long geometryBranches = geometryBranchCount(spec);
    if (geometryBranches > 0 && geometryBranches == anyOfBranches(spec).size()) {
      return GEO_PROPERTY;
    }
    if (geometryBranches > 0) {
      throw new IllegalArgumentException(
          "dataStructure property '"
              + name
              + "' allows a geometry and also a value that is no geometry; an NGSI-LD attribute is"
              + " either a GeoProperty (only geometries) or a Property (no geometry)");
    }
    if (name.startsWith(RELATIONSHIP_PREFIX) && isUriValue(spec)) {
      return RELATIONSHIP;
    }
    return PROPERTY;
  }

  /** The branches of the {@code anyOf} of a property, or an empty list. */
  private static List<?> anyOfBranches(Map<String, Object> spec) {
    return spec.get("anyOf") instanceof List<?> branches ? branches : List.of();
  }

  /** The number of {@code anyOf} branches that are a GeoJSON geometry ref. */
  private static long geometryBranchCount(Map<String, Object> spec) {
    return anyOfBranches(spec).stream()
        .filter(branch -> isGeoJsonGeometry(stringValue(mapValue(branch).get("$ref"))))
        .count();
  }

  /** Same detection as the PostGIS table mapper: a GeoJSON schema ref naming a geometry type. */
  private static boolean isGeoJsonGeometry(String ref) {
    if (ref == null) {
      return false;
    }
    int marker = ref.indexOf(GEOJSON_SCHEMA_MARKER);
    if (marker < 0) {
      return false;
    }
    String name = ref.substring(marker + GEOJSON_SCHEMA_MARKER.length());
    if (name.endsWith(".json")) {
      name = name.substring(0, name.length() - ".json".length());
    }
    for (GeometryType type : GeometryType.values()) {
      if (type.name().equals(name.toUpperCase(Locale.ROOT))) {
        return true;
      }
    }
    return false;
  }

  private static boolean isUriValue(Map<String, Object> spec) {
    if ("uri".equals(stringValue(spec.get("format")))) {
      return true;
    }
    return "array".equals(stringValue(spec.get("type")))
        && "uri".equals(stringValue(mapValue(spec.get("items")).get("format")));
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> mapValue(Object value) {
    return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
  }

  private static String stringValue(Object value) {
    return value instanceof String s ? s : null;
  }
}
