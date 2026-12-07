/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.postgis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.civitascore.configadapter.model.postgis.TableConfig;
import de.civitascore.configadapter.postgis.ddl.DataStructureTableMapper;
import de.civitascore.configadapter.postgis.ddl.DataStructureTableMapper.TableColumns;
import de.civitascore.configadapter.postgis.dialect.PostgisDialect;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The generated typed columns of an attribute with more than one type against a real PostGIS:
 * PostgreSQL accepts their expressions as immutable, fills the column of the type of each value,
 * and gives NULL instead of rejecting the row for a text that is no value of that type.
 */
class TypedColumnsIT extends AbstractPostgisIT {

  private static final String TABLE = "typed_columns_it";

  private static final String SCHEMA =
      """
      { "properties": {
          "id":    { "type": "integer" },
          "value": { "anyOf": [
              { "type": "string" }, { "type": "integer" }, { "type": "number" },
              { "type": "boolean" }, { "type": "string", "format": "date" },
              { "type": "string", "format": "date-time" }, { "type": "string", "format": "uuid" },
              { "$ref": "https://geojson.org/schema/Point.json", "crs": "EPSG:25832" },
              { "$ref": "https://geojson.org/schema/Polygon.json" } ] } } }
      """;

  private static final String COLUMNS =
      "value_integer::text, value_number::text, value_boolean::text, value_date::text,"
          + " to_char(value_datetime AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.MS'),"
          + " value_uuid::text, ST_AsText(value_point) || ';' || ST_SRID(value_point),"
          + " ST_AsText(value_polygon) || ';' || ST_SRID(value_polygon)";

  private static final String COLLECTION_TABLE = "typed_collection_it";

  private static final String COLLECTION_SCHEMA =
      """
      { "properties": {
          "id":    { "type": "integer" },
          "value": { "anyOf": [
              { "type": "string" },
              { "$ref": "https://geojson.org/schema/GeometryCollection.json" } ] } } }
      """;

  @BeforeAll
  static void createTables() throws Exception {
    createTable(TABLE, SCHEMA);
    createTable(COLLECTION_TABLE, COLLECTION_SCHEMA);
  }

  private static void createTable(String name, String json) throws Exception {
    Map<String, Object> schema =
        new ObjectMapper().readValue(json, new TypeReference<Map<String, Object>>() {});
    TableColumns derived = DataStructureTableMapper.deriveColumns(schema, Set.of());
    TableConfig table = new TableConfig();
    table.setName(name);
    table.setColumns(derived.columns());
    table.setGeometryColumns(derived.geometryColumns());
    for (String statement : new PostgisDialect().createTable(table)) {
      executeSql(statement);
    }
  }

  @Test
  void aGeometryCollectionFillsItsColumnWithTheMembersItLists() throws SQLException {
    assertEquals(
        "GEOMETRYCOLLECTION(POINT(7 51))", collectionValue("GEOMETRYCOLLECTION(POINT(7 51))"));
    assertEquals(
        "GEOMETRYCOLLECTION(POINT(7 51),LINESTRING(7 51,8 52))",
        collectionValue("geometrycollection (POINT(7 51), LINESTRING(7 51, 8 52))"));
    assertEquals(
        "GEOMETRYCOLLECTION(GEOMETRYCOLLECTION(POINT(1 2)))",
        collectionValue("GEOMETRYCOLLECTION(GEOMETRYCOLLECTION(POINT(1 2)))"));
    assertEquals("GEOMETRYCOLLECTION EMPTY", collectionValue("GEOMETRYCOLLECTION EMPTY"));
    assertEquals(
        "GEOMETRYCOLLECTION(POINT EMPTY)", collectionValue("GEOMETRYCOLLECTION(POINT EMPTY)"));
    // Only 2D, as for the other geometry types; a curve is no GeoJSON geometry.
    assertNull(collectionValue("GEOMETRYCOLLECTION(POINT Z (7 51 3))"));
    assertNull(collectionValue("GEOMETRYCOLLECTION(CIRCULARSTRING(0 0,1 1,2 0))"));
    assertNull(collectionValue("POINT(7 51)"));
    // A member with a height but without the Z keyword fits the 2D column without its height.
    assertEquals(
        "GEOMETRYCOLLECTION(POINT(7 51))", collectionValue("GEOMETRYCOLLECTION(POINT(7 51 3))"));
  }

  /** Writes {@code text} into the collection table and reads its geometry column back as WKT. */
  private static String collectionValue(String text) throws SQLException {
    try (Connection connection = DriverManager.getConnection(jdbcUrl(), username(), password());
        PreparedStatement insert =
            connection.prepareStatement(
                "INSERT INTO "
                    + COLLECTION_TABLE
                    + " (id, value) VALUES (nextval('typed_columns_it_id'), ?)"
                    + " RETURNING ST_AsText(value_geometrycollection)")) {
      insert.setString(1, text);
      try (ResultSet row = insert.executeQuery()) {
        row.next();
        return row.getString(1);
      }
    }
  }

  @Test
  void eachValueFillsTheColumnOfItsType() throws SQLException {
    assertEquals(Arrays.asList("42", "42", null, null, null, null, null, null), typedValues("42"));
    assertEquals(
        Arrays.asList(null, "21.5", null, null, null, null, null, null), typedValues("21.5"));
    // Too many digits for a bigint, but still a number.
    assertEquals(
        Arrays.asList(null, "1e+20", null, null, null, null, null, null),
        typedValues("99999999999999999999"));
    assertEquals(
        Arrays.asList(null, null, "true", null, null, null, null, null), typedValues("true"));
    assertEquals(
        Arrays.asList(null, null, null, "2024-02-29", null, null, null, null),
        typedValues("2024-02-29"));
    assertEquals(
        Arrays.asList(null, null, null, null, "2026-11-26T08:00:00.250", null, null, null),
        typedValues("2026-11-26T10:00:00.25+02:00"));
    assertEquals(
        Arrays.asList(null, null, null, null, "2026-11-26T10:00:00.000", null, null, null),
        typedValues("2026-11-26T10:00:00Z"));
    // Java writes up to 9 fraction digits; PostgreSQL keeps microseconds.
    assertEquals(
        Arrays.asList(null, null, null, null, "2026-11-26T10:00:00.123", null, null, null),
        typedValues("2026-11-26T10:00:00.123456789Z"));
    assertEquals(
        Arrays.asList(
            null, null, null, null, null, "3f2b8c1e-7d4a-4c2b-9e1f-0a1b2c3d4e5f", null, null),
        typedValues("3f2b8c1e-7d4a-4c2b-9e1f-0a1b2c3d4e5f"));
    assertEquals(
        Arrays.asList(null, null, null, null, null, null, "POINT(7 51);25832", null),
        typedValues("POINT(7 51)"));
    // A height without the Z keyword is valid WKT of a 3D point; the 2D column drops the height.
    assertEquals(
        Arrays.asList(null, null, null, null, null, null, "POINT(7 51);25832", null),
        typedValues("POINT(7 51 3)"));
    assertEquals(
        Arrays.asList(null, null, null, null, null, null, null, "POLYGON((0 0,1 0,1 1,0 0));4326"),
        typedValues("POLYGON((0 0, 1 0, 1 1, 0 0))"));
  }

  @Test
  void aTextThatIsNoValueOfATypeGivesNullAndKeepsTheRow() throws SQLException {
    List<String> none = Arrays.asList(null, null, null, null, null, null, null, null);
    for (String text :
        List.of(
            "open",
            "2026-02-30",
            "0000-01-01",
            "2026-11-26T10:00:00",
            "2026-13-01T10:00:00Z",
            "2026-11-26T10:00:00.1234567890Z",
            "1e999",
            "3f2b8c1e-7d4a-4c2b-9e1f",
            "POINT Z (7 51 3)",
            "MULTIPOINT((7 51))")) {
      assertEquals(none, typedValues(text), text);
    }
  }

  /** Writes {@code text} as the value and reads the typed columns back, in a non-UTC session. */
  private static List<String> typedValues(String text) throws SQLException {
    try (Connection connection = DriverManager.getConnection(jdbcUrl(), username(), password())) {
      try (Statement session = connection.createStatement()) {
        session.execute("SET TimeZone = 'America/New_York'");
        session.execute("SET DateStyle = 'ISO, DMY'");
      }
      try (PreparedStatement insert =
          connection.prepareStatement(
              "INSERT INTO "
                  + TABLE
                  + " (id, value) VALUES (nextval('typed_columns_it_id'), ?)"
                  + " RETURNING "
                  + COLUMNS)) {
        insert.setString(1, text);
        try (ResultSet row = insert.executeQuery()) {
          row.next();
          List<String> values = new ArrayList<>();
          for (int column = 1; column <= 8; column++) {
            values.add(row.getString(column));
          }
          return values;
        }
      }
    }
  }

  @BeforeAll
  static void createSequence() throws SQLException {
    executeSql("CREATE SEQUENCE IF NOT EXISTS typed_columns_it_id");
  }
}
