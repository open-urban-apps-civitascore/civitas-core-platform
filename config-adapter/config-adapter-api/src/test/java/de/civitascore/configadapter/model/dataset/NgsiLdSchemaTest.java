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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NgsiLdSchemaTest {

  private static Map<String, Object> schema(Map<String, Object> properties) {
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("type", "object");
    schema.put("properties", properties);
    return schema;
  }

  private static Map<String, Object> ordered(Object... keyValues) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < keyValues.length; i += 2) {
      map.put((String) keyValues[i], keyValues[i + 1]);
    }
    return map;
  }

  @Test
  void derivesAttributeTypesInDeclarationOrder() {
    Map<String, Object> schema =
        schema(
            ordered(
                "id", Map.of("type", "string"),
                "type", Map.of("type", "string"),
                "temperature", Map.of("type", "number"),
                "refDevice", Map.of("type", "string", "format", "uri"),
                "refSensors",
                    Map.of("type", "array", "items", Map.of("type", "string", "format", "uri")),
                "location", Map.of("$ref", "https://geojson.org/schema/Point.json"),
                "name", Map.of("type", "string", NgsiLdSchema.NGSI_TYPE_MARKER, "LanguageProperty"),
                "owner", Map.of("type", "string", NgsiLdSchema.NGSI_TYPE_MARKER, "Relationship")));

    Map<String, String> types = NgsiLdSchema.attributeTypes(schema);

    assertEquals(
        List.of("temperature", "refDevice", "refSensors", "location", "name", "owner"),
        List.copyOf(types.keySet()));
    assertEquals("Property", types.get("temperature"));
    assertEquals("Relationship", types.get("refDevice"));
    assertEquals("Relationship", types.get("refSensors"));
    assertEquals("GeoProperty", types.get("location"));
    assertEquals("LanguageProperty", types.get("name"));
    assertEquals("Relationship", types.get("owner"));
  }

  /**
   * R-10: a Data structure in the style of the Smart Data Models has the members id, type and
   * {@code @context} of the entity. They are no attributes.
   */
  @Test
  void excludesTheEntityMembersIdTypeAndContext() {
    Map<String, Object> schema =
        schema(
            ordered(
                "id", Map.of("type", "string"),
                "type", Map.of("type", "string", "enum", List.of("WeatherObserved")),
                "@context", Map.of("type", "array"),
                "temperature", Map.of("type", "number")));

    assertEquals(List.of("temperature"), List.copyOf(NgsiLdSchema.attributeTypes(schema).keySet()));
  }

  /** W-4: a member name of an NGSI-LD entity or attribute is no attribute name. */
  @Test
  void rejectsMemberNamesOfNgsiLdAsAttributes() {
    for (String name :
        List.of(
            "value", "object", "observedAt", "unitCode", "datasetId", "lastN", "jsonldContext")) {
      Map<String, Object> schema =
          schema(ordered("temperature", Map.of("type", "number"), name, Map.of("type", "string")));
      assertThrows(IllegalArgumentException.class, () -> NgsiLdSchema.attributeTypes(schema), name);
    }
    // core terms that are no members stay attributes (they keep the core IRI)
    assertEquals(
        List.of("status", "description"),
        List.copyOf(
            NgsiLdSchema.attributeTypes(
                    schema(
                        ordered(
                            "status", Map.of("type", "string"),
                            "description", Map.of("type", "string"))))
                .keySet()));
  }

  @Test
  void explicitMarkerWinsOverGeometryAndRelationshipRules() {
    Map<String, Object> schema =
        schema(
            ordered(
                "location",
                Map.of(
                    "$ref",
                    "https://geojson.org/schema/Point.json",
                    NgsiLdSchema.NGSI_TYPE_MARKER,
                    "Property"),
                "refDevice",
                Map.of(
                    "type", "string", "format", "uri", NgsiLdSchema.NGSI_TYPE_MARKER, "Property")));

    Map<String, String> types = NgsiLdSchema.attributeTypes(schema);

    assertEquals("Property", types.get("location"));
    assertEquals("Property", types.get("refDevice"));
  }

  @Test
  void refPrefixWithoutUriFormatStaysProperty() {
    Map<String, Object> schema =
        schema(
            ordered(
                "refCount", Map.of("type", "integer"),
                "device", Map.of("type", "string", "format", "uri")));

    Map<String, String> types = NgsiLdSchema.attributeTypes(schema);

    assertEquals("Property", types.get("refCount"));
    assertEquals("Property", types.get("device"));
  }

  @Test
  void nonGeometryGeoJsonRefAndLocalRefStayProperty() {
    Map<String, Object> schema =
        schema(
            ordered(
                "feature", Map.of("$ref", "https://geojson.org/schema/Feature.json"),
                "address", Map.of("$ref", "#/$defs/Point")));
    schema.put("$defs", Map.of("Point", Map.of("type", "object")));

    Map<String, String> types = NgsiLdSchema.attributeTypes(schema);

    assertEquals("Property", types.get("feature"));
    assertEquals("Property", types.get("address"));
  }

  @Test
  void resolvesInheritanceThroughAllOf() {
    Map<String, Object> base =
        Map.of("properties", ordered("refDevice", Map.of("type", "string", "format", "uri")));
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("$defs", Map.of("Base", base));
    schema.put(
        "allOf",
        List.of(
            Map.of("$ref", "#/$defs/Base"),
            Map.of("properties", ordered("temperature", Map.of("type", "number")))));

    Map<String, String> types = NgsiLdSchema.attributeTypes(schema);

    assertEquals(List.of("refDevice", "temperature"), List.copyOf(types.keySet()));
    assertEquals("Relationship", types.get("refDevice"));
  }

  /** "Multiple data types" of geometries only: the value is always a geometry. */
  @Test
  void anyOfOfGeometriesOnlyIsGeoProperty() {
    Map<String, Object> schema =
        schema(
            ordered(
                "location",
                Map.of(
                    "anyOf",
                    List.of(
                        Map.of("$ref", "https://geojson.org/schema/Point.json"),
                        Map.of(
                            "$ref",
                            "https://geojson.org/schema/Polygon.json",
                            "crs",
                            "EPSG:25832")))));

    assertEquals("GeoProperty", NgsiLdSchema.attributeTypes(schema).get("location"));
  }

  /** An empty anyOf, an anyOf without a geometry and a list of geometries stay Property. */
  @Test
  void anyOfWithoutAGeometryAndAListOfGeometriesStayProperty() {
    Map<String, Object> point = Map.of("$ref", "https://geojson.org/schema/Point.json");
    Map<String, Object> schema =
        schema(
            ordered(
                "reading",
                    Map.of("anyOf", List.of(Map.of("type", "number"), Map.of("type", "string"))),
                "empty", Map.of("anyOf", List.of()),
                "list",
                    Map.of(
                        "type",
                        "array",
                        "items",
                        Map.of("anyOf", List.of(point, Map.of("type", "string"))))));

    Map<String, String> types = NgsiLdSchema.attributeTypes(schema);

    assertEquals("Property", types.get("reading"));
    assertEquals("Property", types.get("empty"));
    assertEquals("Property", types.get("list"));
  }

  /**
   * NGSI-LD reads a GeoJSON geometry in concise form as a GeoProperty, so one attribute cannot hold
   * a geometry and another value. A GeoJSON Feature is no geometry.
   */
  @ParameterizedTest
  @ValueSource(strings = {"string", "https://geojson.org/schema/Feature.json"})
  void anyOfOfAGeometryAndAnotherValueIsRejected(String other) {
    Map<String, Object> otherBranch =
        other.startsWith("https://") ? Map.of("$ref", other) : Map.of("type", other);
    Map<String, Object> schema =
        schema(
            ordered(
                "location",
                Map.of(
                    "anyOf",
                    List.of(
                        Map.of("$ref", "https://geojson.org/schema/Point.json"), otherBranch))));

    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> NgsiLdSchema.attributeTypes(schema));
    assertTrue(e.getMessage().contains("'location' allows a geometry and also a value"));
  }

  @Test
  void theMarkerDecidesAlsoForAnAnyOfOfAGeometryAndAnotherValue() {
    Map<String, Object> schema =
        schema(
            ordered(
                "location",
                Map.of(
                    "anyOf",
                    List.of(
                        Map.of("$ref", "https://geojson.org/schema/Point.json"),
                        Map.of("type", "string")),
                    NgsiLdSchema.NGSI_TYPE_MARKER,
                    "Property")));

    assertEquals("Property", NgsiLdSchema.attributeTypes(schema).get("location"));
  }

  @Test
  void rejectsUnknownMarkerValue() {
    Map<String, Object> schema =
        schema(ordered("x", Map.of("type", "string", NgsiLdSchema.NGSI_TYPE_MARKER, "Foo")));

    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> NgsiLdSchema.attributeTypes(schema));
    assertTrue(e.getMessage().contains("x-core-ngsi-type"));
  }

  @Test
  void rejectsNullAndEmptySchema() {
    assertThrows(IllegalArgumentException.class, () -> NgsiLdSchema.attributeTypes(null));
    assertThrows(
        IllegalArgumentException.class,
        () -> NgsiLdSchema.attributeTypes(Map.of("$defs", Map.of())));
  }

  @Test
  void idFieldIsPrimaryKeyMarkerElseId() {
    Map<String, Object> marked =
        schema(
            ordered(
                "stationCode", Map.of("type", "string", "x-core-primaryKey", true),
                "temperature", Map.of("type", "number")));
    Map<String, Object> unmarked = schema(ordered("temperature", Map.of("type", "number")));

    assertEquals("stationCode", NgsiLdSchema.idField(marked));
    assertEquals("id", NgsiLdSchema.idField(unmarked));
    assertEquals("id", NgsiLdSchema.idField(null));
  }

  @Test
  void attributesKeepPrimaryKeyFieldOtherThanId() {
    Map<String, Object> marked =
        schema(ordered("stationCode", Map.of("type", "string", "x-core-primaryKey", true)));

    assertEquals(Map.of("stationCode", "Property"), NgsiLdSchema.attributeTypes(marked));
  }

  @Test
  void apiStandardsPatternAcceptsNgsiLd() {
    assertTrue(ApiStandards.NGSI_LD.matches(ApiStandards.PATTERN));
    assertEquals(ApiStandard.NGSI_LD.name(), ApiStandards.NGSI_LD);
  }
}
