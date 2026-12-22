/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.postgis.ddl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.civitascore.configadapter.model.postgis.ColumnConfig;
import de.civitascore.configadapter.model.postgis.ColumnType;
import de.civitascore.configadapter.model.postgis.GeometryColumnConfig;
import de.civitascore.configadapter.model.postgis.GeometryType;
import de.civitascore.configadapter.postgis.ddl.DataStructureTableMapper.TableColumns;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class DataStructureTableMapperTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static Map<String, Object> json(String json) {
    try {
      return MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static Map<String, ColumnConfig> byName(TableColumns derived) {
    return derived.columns().stream()
        .collect(Collectors.toMap(ColumnConfig::name, Function.identity()));
  }

  @Test
  void definitionWithRequiredMapsToNotNullColumns() {
    Map<String, Object> schema =
        json(
            """
            { "$id": "urn:core:datastructure:08e34478-8aa3-42a5-9431-d805e209ceec",
              "title": "Observation",
              "definitions": {
                "Observation": {
                  "type": "object",
                  "properties": {
                    "station_id": { "type": "string" },
                    "temperature": { "type": "string" }
                  },
                  "required": ["station_id", "temperature"]
                } } }
            """);

    Map<String, ColumnConfig> named =
        byName(DataStructureTableMapper.deriveColumns(schema, Set.of()));

    assertEquals(2, named.size());
    assertEquals(ColumnType.TEXT, named.get("station_id").type());
    assertEquals(false, named.get("station_id").nullable());
    assertEquals(false, named.get("temperature").nullable());
  }

  @Test
  void primaryKeyColumnIsForcedNotNullEvenWhenNotInRequired() {
    // a field marked x-core-primaryKey must be NOT NULL even if `required` omits it; an unmarked,
    // non-required field stays nullable. (The PK column LIST itself is derived by
    // DataStructureSchema.)
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "id":   { "type": "string", "x-core-primaryKey": true },
                "name": { "type": "string" } } }
            """);

    Map<String, ColumnConfig> named =
        byName(DataStructureTableMapper.deriveColumns(schema, Set.of()));

    assertEquals(false, named.get("id").nullable());
    assertTrue(named.get("name").isNullable());
  }

  @Test
  void compositePrimaryKeyColumnsAreAllNotNull() {
    // every x-core-primaryKey column is forced NOT NULL, not just the first
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "tenant": { "type": "string", "x-core-primaryKey": true },
                "id":     { "type": "string", "x-core-primaryKey": true },
                "v":      { "type": "string" } } }
            """);

    Map<String, ColumnConfig> named =
        byName(DataStructureTableMapper.deriveColumns(schema, Set.of()));

    assertEquals(false, named.get("tenant").nullable());
    assertEquals(false, named.get("id").nullable());
    assertTrue(named.get("v").isNullable());
  }

  @Test
  void rootPropertiesWithFormatsAndScalarTypes() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "id":       { "type": "string", "format": "uuid" },
                "observed": { "type": "string", "format": "date-time" },
                "day":      { "type": "string", "format": "date" },
                "count":    { "type": "integer" },
                "value":    { "type": "number" },
                "active":   { "type": "boolean" },
                "extra":    { "type": "object" } } }
            """);

    Map<String, ColumnConfig> named =
        byName(DataStructureTableMapper.deriveColumns(schema, Set.of()));

    assertEquals(ColumnType.UUID, named.get("id").type());
    assertEquals(ColumnType.TIMESTAMPTZ, named.get("observed").type());
    assertEquals(ColumnType.DATE, named.get("day").type());
    assertEquals(ColumnType.BIGINT, named.get("count").type());
    assertEquals(ColumnType.DOUBLE_PRECISION, named.get("value").type());
    assertEquals(ColumnType.BOOLEAN, named.get("active").type());
    assertEquals(ColumnType.JSONB, named.get("extra").type());
    assertTrue(named.get("id").isNullable());
  }

  @Test
  void anyOfTakesTheSharedTypeOfItsBranches() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "mixed":    { "anyOf": [ { "type": "string" }, { "type": "number" },
                                         { "type": "boolean" } ] },
                "numeric":  { "anyOf": [ { "type": "integer" }, { "type": "number" } ] },
                "same":     { "anyOf": [ { "type": "integer" }, { "type": "integer" } ] },
                "dates":    { "anyOf": [ { "type": "string", "format": "date" },
                                         { "type": "string", "format": "date-time" } ] },
                "times":    { "anyOf": [ { "type": "string", "format": "date-time" } ] },
                "empty":    { "anyOf": [] } },
              "required": ["mixed"] }
            """);

    Map<String, ColumnConfig> named =
        byName(DataStructureTableMapper.deriveColumns(schema, Set.of()));

    assertEquals(ColumnType.TEXT, named.get("mixed").type());
    assertEquals(Boolean.FALSE, named.get("mixed").nullable());
    assertEquals(ColumnType.TEXT, named.get("numeric").type());
    assertEquals(ColumnType.BIGINT, named.get("same").type());
    assertEquals(ColumnType.TEXT, named.get("dates").type());
    assertEquals(ColumnType.TIMESTAMPTZ, named.get("times").type());
    assertEquals(ColumnType.TEXT, named.get("empty").type());
  }

  @Test
  void textColumnOfAnAnyOfGetsGeneratedTypedColumnsAfterTheStoredColumns() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "result":  { "anyOf": [ { "type": "string" }, { "type": "integer" },
                                        { "type": "number" }, { "type": "boolean" } ] },
                "flag":    { "anyOf": [ { "type": "string" }, { "type": "boolean" } ] },
                "numeric": { "anyOf": [ { "type": "integer" }, { "type": "number" } ] },
                "dates":   { "anyOf": [ { "type": "string", "format": "date" },
                                        { "type": "string", "format": "date-time" },
                                        { "type": "string", "format": "uuid" } ] },
                "name":    { "type": "string" } } }
            """);

    List<ColumnConfig> columns = DataStructureTableMapper.deriveColumns(schema, Set.of()).columns();

    assertEquals(
        List.of(
            "result",
            "flag",
            "numeric",
            "dates",
            "name",
            "result_integer",
            "result_number",
            "result_boolean",
            "flag_boolean",
            "numeric_integer",
            "numeric_number",
            "dates_date",
            "dates_datetime",
            "dates_uuid"),
        columns.stream().map(ColumnConfig::name).toList());
    Map<String, ColumnConfig> named =
        columns.stream().collect(Collectors.toMap(ColumnConfig::name, Function.identity()));
    // Each typed column has the column type that the branch type has on its own.
    assertEquals(ColumnType.BIGINT, named.get("result_integer").type());
    assertEquals(ColumnType.DOUBLE_PRECISION, named.get("result_number").type());
    assertEquals("result", named.get("result_number").generatedFrom());
    assertEquals(ColumnType.BOOLEAN, named.get("result_boolean").type());
    assertEquals("flag", named.get("flag_boolean").generatedFrom());
    assertEquals(ColumnType.DATE, named.get("dates_date").type());
    assertEquals(ColumnType.TIMESTAMPTZ, named.get("dates_datetime").type());
    assertEquals(ColumnType.UUID, named.get("dates_uuid").type());
    assertNull(named.get("result").generatedFrom());
  }

  @Test
  void geometryBranchOfAnAnyOfGetsAGeneratedGeometryColumnWithItsCrs() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "where": { "anyOf": [ { "type": "string" },
                                      { "$ref": "https://geojson.org/schema/Point.json",
                                        "crs": "EPSG:25832" },
                                      { "$ref": "https://geojson.org/schema/Polygon.json" } ] } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(List.of("where"), derived.columns().stream().map(ColumnConfig::name).toList());
    assertEquals(ColumnType.TEXT, derived.columns().get(0).type());
    assertEquals(
        List.of(
            GeometryColumnConfig.generated("where_point", GeometryType.POINT, 25832, "where"),
            GeometryColumnConfig.generated("where_polygon", GeometryType.POLYGON, 4326, "where")),
        derived.geometryColumns());
  }

  @Test
  void anyOfPropertyWhoseTypedColumnNameIsTooLongIsRejected() {
    // PostgreSQL cuts "<63 bytes>_number" back to the source column name: CREATE TABLE would fail
    // with a duplicate column. A 56-byte name still fits with "_number" (63 bytes).
    String tooLong = "r".repeat(57);
    String fits = "f".repeat(56);
    Map<String, Object> schema =
        json(
            "{ \"properties\": { \""
                + tooLong
                + "\": { \"anyOf\": [ { \"type\": \"string\" }, { \"type\": \"number\" } ] } } }");

    IllegalArgumentException error =
        assertThrows(
            IllegalArgumentException.class,
            () -> DataStructureTableMapper.deriveColumns(schema, Set.of()));
    assertTrue(error.getMessage().contains("too long"), error.getMessage());
    assertEquals(
        List.of(fits, fits + "_number"),
        DataStructureTableMapper.deriveColumns(
                json(
                    "{ \"properties\": { \""
                        + fits
                        + "\": { \"anyOf\": [ { \"type\": \"string\" },"
                        + " { \"type\": \"number\" } ] } } }"),
                Set.of())
            .columns()
            .stream()
            .map(ColumnConfig::name)
            .toList());
  }

  @Test
  void typedColumnNameThatAnotherPropertyUsesIsRejected() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "result":        { "anyOf": [ { "type": "string" }, { "type": "number" } ] },
                "result_number": { "type": "number" } } }
            """);

    IllegalArgumentException error =
        assertThrows(
            IllegalArgumentException.class,
            () -> DataStructureTableMapper.deriveColumns(schema, Set.of()));
    assertTrue(error.getMessage().contains("'result_number'"), error.getMessage());
  }

  @Test
  void typedColumnNameOfAnExplicitGeometryColumnIsRejected() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "location": { "anyOf": [
                    { "type": "string" },
                    { "$ref": "https://geojson.org/schema/Point.json" } ] } } }
            """);

    IllegalArgumentException error =
        assertThrows(
            IllegalArgumentException.class,
            () -> DataStructureTableMapper.deriveColumns(schema, Set.of("location_point")));
    assertTrue(error.getMessage().contains("'location_point'"), error.getMessage());
    assertTrue(error.getMessage().contains("sink configuration"), error.getMessage());
  }

  @Test
  void missingOrUnknownScalarTypeFallsBackToText() {
    // A property with no type, an unknown type, or an empty type falls back to TEXT rather than
    // failing.
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "no_type":      { "description": "a property without a type" },
                "weird_type":   { "type": "telephone" },
                "empty_string": { "type": "" } } }
            """);

    Map<String, ColumnConfig> named =
        byName(DataStructureTableMapper.deriveColumns(schema, Set.of()));

    assertEquals(ColumnType.TEXT, named.get("no_type").type());
    assertEquals(ColumnType.TEXT, named.get("weird_type").type());
    assertEquals(ColumnType.TEXT, named.get("empty_string").type());
  }

  @Test
  void geojsonRefBecomesGeometryColumnWithDefaultSrid() {
    // The editor emits a geometry attribute as a GeoJSON $ref; the schema carries no SRID, so 4326.
    Map<String, Object> schema =
        json(
            """
            { "title": "GeoProbe",
              "type": "object",
              "properties": {
                "station_id": { "type": "string" },
                "location":   { "$ref": "https://geojson.org/schema/Point.json" }
              },
              "required": ["location"] }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(1, derived.columns().size());
    assertEquals("station_id", derived.columns().get(0).name());
    assertEquals(1, derived.geometryColumns().size());
    var geometry = derived.geometryColumns().get(0);
    assertEquals("location", geometry.name());
    assertEquals(GeometryType.POINT, geometry.geometryType());
    assertEquals(4326, geometry.srid());
    assertEquals(false, geometry.nullable());
  }

  @Test
  void geometrySridIsReadFromThePropertyCrs() {
    // The data structure's CRS rides on the geometry property as `crs` (EPSG form); default is
    // 4326.
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "location": { "$ref": "https://geojson.org/schema/Point.json", "crs": "EPSG:25832" } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(25832, derived.geometryColumns().get(0).srid());
  }

  @Test
  void geometryDefaultsTo4326WhenCrsAbsentOrUnparsable() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "a": { "$ref": "https://geojson.org/schema/Point.json" },
                "b": { "$ref": "https://geojson.org/schema/Point.json", "crs": "OGC:CRS84" } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(2, derived.geometryColumns().size());
    derived.geometryColumns().forEach(g -> assertEquals(4326, g.srid()));
  }

  @Test
  void geojsonRefTypeIsCaseAndExtensionTolerant() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "area": { "$ref": "https://geojson.org/schema/MultiPolygon.json" } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(GeometryType.MULTIPOLYGON, derived.geometryColumns().get(0).geometryType());
  }

  @Test
  void localRefMapsToJsonbAndIsNeverGeometry() {
    // Local $defs/definitions refs are nested objects → JSONB, even when a type is named like a
    // geometry ("Point"): only GeoJSON-host refs are geometry.
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "address": { "$ref": "#/$defs/Address" },
                "point":   { "$ref": "#/$defs/Point" } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    Map<String, ColumnConfig> named = byName(derived);
    assertEquals(ColumnType.JSONB, named.get("address").type());
    assertEquals(ColumnType.JSONB, named.get("point").type());
    assertTrue(derived.geometryColumns().isEmpty());
  }

  @Test
  void definitionIsSelectedFromDollarDefs() {
    // Draft 2020-12 keeps named types under $defs; a schema with no root properties resolves there.
    Map<String, Object> schema =
        json(
            """
            { "title": "Observation",
              "$defs": {
                "Observation": {
                  "type": "object",
                  "properties": { "station_id": { "type": "string" } },
                  "required": ["station_id"]
                } } }
            """);

    Map<String, ColumnConfig> named =
        byName(DataStructureTableMapper.deriveColumns(schema, Set.of()));

    assertEquals(1, named.size());
    assertEquals(ColumnType.TEXT, named.get("station_id").type());
    assertEquals(false, named.get("station_id").nullable());
  }

  @Test
  void selectsThePropertyCarryingDefinitionAmongInlinedTypeDefinitions() {
    // Inlined referenced types (no properties) must not shadow the table definition, even when
    // the title matches neither.
    Map<String, Object> schema =
        json(
            """
            { "title": "GeoProbeLocal",
              "definitions": {
                "Point":       { "type": "object" },
                "Observation": { "properties": { "value": { "type": "number" } } } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(1, derived.columns().size());
    assertEquals("value", derived.columns().get(0).name());
  }

  @Test
  void selectsDefinitionMatchingTitleAmongSeveral() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Observation",
              "definitions": {
                "Station":     { "properties": { "name": { "type": "string" } } },
                "Observation": { "properties": { "value": { "type": "number" } } } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(1, derived.columns().size());
    assertEquals("value", derived.columns().get(0).name());
  }

  @Test
  void excludesExplicitGeometryColumnNames() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "station_id": { "type": "string" },
                "location":   { "type": "string" } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of("location"));

    assertEquals(1, derived.columns().size());
    assertEquals("station_id", derived.columns().get(0).name());
  }

  @Test
  void emptyDefinitionsIsRejected() {
    Map<String, Object> schema =
        json("{ \"$id\": \"urn:x\", \"title\": \"T\", \"definitions\": {} }");

    IllegalArgumentException error =
        assertThrows(
            IllegalArgumentException.class,
            () -> DataStructureTableMapper.deriveColumns(schema, Set.of()));
    assertTrue(error.getMessage().contains("empty definitions"));
  }

  @Test
  void definitionWithoutPropertiesIsRejected() {
    Map<String, Object> schema =
        json("{ \"definitions\": { \"Observation\": { \"type\": \"object\" } } }");

    IllegalArgumentException error =
        assertThrows(
            IllegalArgumentException.class,
            () -> DataStructureTableMapper.deriveColumns(schema, Set.of()));
    assertTrue(error.getMessage().contains("no usable definition"));
  }

  @Test
  void derivesPrimaryKeyFromXCorePrimaryKeyMarker() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "station_id": { "type": "string", "x-core-primaryKey": true },
                "temperature": { "type": "number" } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(List.of("station_id"), derived.primaryKey());
  }

  @Test
  void derivesCompositePrimaryKeyInPropertyOrder() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "tenant_id": { "type": "string", "x-core-primaryKey": true },
                "value":     { "type": "number" },
                "station_id": { "type": "string", "x-core-primaryKey": true } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(List.of("tenant_id", "station_id"), derived.primaryKey());
  }

  @Test
  void emptyPrimaryKeyWhenNoMarkerPresent() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "station_id": { "type": "string" },
                "temperature": { "type": "number" } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertTrue(derived.primaryKey().isEmpty());
  }

  @Test
  void excludedPropertyIsNotPartOfPrimaryKey() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "location":   { "type": "string", "x-core-primaryKey": true },
                "station_id": { "type": "string", "x-core-primaryKey": true } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of("location"));

    assertEquals(List.of("station_id"), derived.primaryKey());
  }

  @Test
  void ignoresPrimaryKeyMarkerWithFalseOrNonBooleanValue() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "a": { "type": "string", "x-core-primaryKey": false },
                "b": { "type": "string", "x-core-primaryKey": "true" },
                "c": { "type": "string", "x-core-primaryKey": 1 } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertTrue(derived.primaryKey().isEmpty());
  }

  @Test
  void ignoresPrimaryKeyMarkerOnGeometryColumn() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "location":   { "$ref": "https://geojson.org/schema/Point.json",
                                "x-core-primaryKey": true },
                "station_id": { "type": "string", "x-core-primaryKey": true } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    // The geometry property is dropped from the PK (it cannot back a B-tree key) but still
    // becomes a geometry column; only the scalar marker survives.
    assertEquals(List.of("station_id"), derived.primaryKey());
    assertEquals(1, derived.geometryColumns().size());
    assertEquals("location", derived.geometryColumns().get(0).name());
  }

  @Test
  void ignoresPrimaryKeyMarkerOnJsonbColumn() {
    Map<String, Object> schema =
        json(
            """
            { "properties": {
                "payload":    { "type": "object", "x-core-primaryKey": true },
                "tags":       { "type": "array", "x-core-primaryKey": true },
                "station_id": { "type": "string", "x-core-primaryKey": true } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(List.of("station_id"), derived.primaryKey());
  }

  @Test
  void derivesPrimaryKeyFromMarkerInsideDefinition() {
    Map<String, Object> schema =
        json(
            """
            { "$id": "urn:core:datastructure:1",
              "title": "Observation",
              "$defs": {
                "Observation": {
                  "type": "object",
                  "properties": {
                    "station_id": { "type": "string", "x-core-primaryKey": true },
                    "temperature": { "type": "number" } } } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(List.of("station_id"), derived.primaryKey());
  }

  @Test
  void resolvesAllOfInheritanceMergingParentAndSubclassColumns() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Dog",
              "allOf": [
                { "$ref": "#/$defs/Animal" },
                { "type": "object",
                  "properties": {
                    "breed":   { "type": "string" },
                    "goodBoy": { "type": "boolean" } } } ],
              "$defs": {
                "Animal": {
                  "type": "object",
                  "properties": {
                    "id":   { "type": "string", "format": "uuid" },
                    "name": { "type": "string" } } } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(
        List.of("id", "name", "breed", "goodBoy"),
        derived.columns().stream().map(ColumnConfig::name).toList());
    Map<String, ColumnConfig> named = byName(derived);
    assertEquals(ColumnType.UUID, named.get("id").type());
    assertEquals(ColumnType.TEXT, named.get("name").type());
    assertEquals(ColumnType.TEXT, named.get("breed").type());
    assertEquals(ColumnType.BOOLEAN, named.get("goodBoy").type());
  }

  @Test
  void mergesRequiredAcrossAllOfBranches() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Dog",
              "allOf": [
                { "$ref": "#/$defs/Animal" },
                { "type": "object",
                  "properties": { "breed": { "type": "string" }, "goodBoy": { "type": "boolean" } },
                  "required": ["breed"] } ],
              "$defs": {
                "Animal": {
                  "properties": { "id": { "type": "string" }, "name": { "type": "string" } },
                  "required": ["id"] } } }
            """);

    Map<String, ColumnConfig> named =
        byName(DataStructureTableMapper.deriveColumns(schema, Set.of()));

    assertEquals(false, named.get("id").nullable());
    assertEquals(false, named.get("breed").nullable());
    assertTrue(named.get("name").isNullable());
    assertTrue(named.get("goodBoy").isNullable());
  }

  @Test
  void resolvesMultiLevelInheritance() {
    Map<String, Object> schema =
        json(
            """
            { "title": "C",
              "allOf": [ { "$ref": "#/$defs/B" }, { "properties": { "c": { "type": "string" } } } ],
              "$defs": {
                "A": { "properties": { "a": { "type": "string" } } },
                "B": { "allOf": [ { "$ref": "#/$defs/A" } ],
                       "properties": { "b": { "type": "string" } } } } }
            """);

    assertEquals(
        List.of("a", "b", "c"),
        DataStructureTableMapper.deriveColumns(schema, Set.of()).columns().stream()
            .map(ColumnConfig::name)
            .toList());
  }

  @Test
  void resolvesMultipleInheritanceFromSeveralRefs() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Leaf",
              "allOf": [
                { "$ref": "#/$defs/Animal" },
                { "$ref": "#/$defs/Trackable" },
                { "properties": { "breed": { "type": "string" } } } ],
              "$defs": {
                "Animal":    { "properties": { "id": { "type": "string" }, "name": { "type": "string" } } },
                "Trackable": { "properties": { "tag": { "type": "string" } } } } }
            """);

    assertEquals(
        List.of("id", "name", "tag", "breed"),
        DataStructureTableMapper.deriveColumns(schema, Set.of()).columns().stream()
            .map(ColumnConfig::name)
            .toList());
  }

  @Test
  void resolvesInheritedGeometryColumn() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Station",
              "allOf": [
                { "$ref": "#/$defs/Spatial" },
                { "properties": { "station_id": { "type": "string" } } } ],
              "$defs": {
                "Spatial": {
                  "properties": {
                    "location": { "$ref": "https://geojson.org/schema/Point.json", "crs": "EPSG:25832" } } } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(1, derived.columns().size());
    assertEquals("station_id", derived.columns().get(0).name());
    assertEquals(1, derived.geometryColumns().size());
    var geometry = derived.geometryColumns().get(0);
    assertEquals("location", geometry.name());
    assertEquals(GeometryType.POINT, geometry.geometryType());
    assertEquals(25832, geometry.srid());
  }

  @Test
  void subclassPropertyOverridesInheritedColumnType() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Sub",
              "allOf": [
                { "$ref": "#/$defs/Parent" },
                { "properties": { "value": { "type": "number" }, "extra": { "type": "string" } } } ],
              "$defs": {
                "Parent": { "properties": { "value": { "type": "string" } } } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(
        List.of("value", "extra"), derived.columns().stream().map(ColumnConfig::name).toList());
    assertEquals(ColumnType.DOUBLE_PRECISION, byName(derived).get("value").type());
  }

  @Test
  void usesDefinitionsForRefResolution() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Dog",
              "allOf": [
                { "$ref": "#/definitions/Animal" },
                { "properties": { "breed": { "type": "string" } } } ],
              "definitions": {
                "Animal": { "properties": { "id": { "type": "string" } } } } }
            """);

    assertEquals(
        List.of("id", "breed"),
        DataStructureTableMapper.deriveColumns(schema, Set.of()).columns().stream()
            .map(ColumnConfig::name)
            .toList());
  }

  @Test
  void breaksCyclicInheritanceWithoutInfiniteLoop() {
    Map<String, Object> schema =
        json(
            """
            { "title": "A",
              "allOf": [ { "$ref": "#/$defs/A" } ],
              "$defs": {
                "A": { "allOf": [ { "$ref": "#/$defs/B" } ], "properties": { "a": { "type": "string" } } },
                "B": { "allOf": [ { "$ref": "#/$defs/A" } ], "properties": { "b": { "type": "string" } } } } }
            """);

    assertEquals(
        List.of("b", "a"),
        DataStructureTableMapper.deriveColumns(schema, Set.of()).columns().stream()
            .map(ColumnConfig::name)
            .toList());
  }

  @Test
  void resolvesAllOfNestedInsideSelectedDefinition() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Sub",
              "$defs": {
                "Sub":  { "allOf": [ { "$ref": "#/$defs/Base" } ],
                          "properties": { "own": { "type": "string" } } },
                "Base": { "properties": { "inherited": { "type": "string" } } } } }
            """);

    assertEquals(
        List.of("inherited", "own"),
        DataStructureTableMapper.deriveColumns(schema, Set.of()).columns().stream()
            .map(ColumnConfig::name)
            .toList());
  }

  @Test
  void siblingParentCollisionLetsTheSecondRefWinTheType() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Leaf",
              "allOf": [ { "$ref": "#/$defs/First" }, { "$ref": "#/$defs/Second" } ],
              "$defs": {
                "First":  { "properties": { "id": { "type": "string" } } },
                "Second": { "properties": { "id": { "type": "integer" } } } } }
            """);

    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());

    assertEquals(List.of("id"), derived.columns().stream().map(ColumnConfig::name).toList());
    assertEquals(ColumnType.BIGINT, byName(derived).get("id").type());
  }

  @Test
  void unresolvableParentRefIsRejected() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Partial",
              "allOf": [
                { "$ref": "#/$defs/Missing" },
                { "properties": { "own": { "type": "string" } } } ],
              "$defs": { "Other": { "properties": { "x": { "type": "string" } } } } }
            """);

    IllegalArgumentException error =
        assertThrows(
            IllegalArgumentException.class,
            () -> DataStructureTableMapper.deriveColumns(schema, Set.of()));
    assertTrue(error.getMessage().contains("resolves to no definition"));
  }

  @Test
  void nonLocalParentRefIsRejected() {
    Map<String, Object> schema =
        json(
            """
            { "title": "Sub",
              "allOf": [
                { "$ref": "common.json#/$defs/Base" },
                { "properties": { "own": { "type": "string" } } } ] }
            """);

    IllegalArgumentException error =
        assertThrows(
            IllegalArgumentException.class,
            () -> DataStructureTableMapper.deriveColumns(schema, Set.of()));
    assertTrue(error.getMessage().contains("not a local definition reference"));
  }
}
