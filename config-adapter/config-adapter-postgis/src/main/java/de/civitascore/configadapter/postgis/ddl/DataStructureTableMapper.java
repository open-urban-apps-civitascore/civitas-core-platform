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

import de.civitascore.configadapter.model.dataset.DataStructureSchema;
import de.civitascore.configadapter.model.postgis.ColumnConfig;
import de.civitascore.configadapter.model.postgis.ColumnType;
import de.civitascore.configadapter.model.postgis.GeometryColumnConfig;
import de.civitascore.configadapter.model.postgis.GeometryType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Derives the table columns for a PostGIS sink from the JSON Schema the portal-backend stores on
 * the data-structure version and ships at {@code datasinks[].dataStructure}.
 *
 * <p>Properties come from the root {@code properties} or the schema's {@code $defs}/{@code
 * definitions}; {@code required} properties become {@code NOT NULL}. A property whose {@code $ref}
 * points at a GeoJSON geometry schema ({@code https://geojson.org/schema/<Type>.json}) becomes a
 * geometry column; its SRID is read from an optional {@code crs} on the property (e.g. {@code
 * EPSG:25832}), defaulting to 4326 (the GeoServer handler's CRS default). Any other {@code $ref} is
 * a nested object and maps to {@code JSONB}.
 *
 * <p>A property with an {@code anyOf} holds one value of one of the branch types. Its column has
 * the type of the branches when they all map to the same column type, and {@code TEXT} otherwise.
 * NiFi writes a scalar into a {@code JSONB} column as plain text, so a text value would not be
 * valid JSON there. A {@code TEXT} column of an {@code anyOf} gets one typed column for each branch
 * type that is not plain text ({@link DataStructureSchema#typedColumns}), with the column type of
 * that branch as a property of that type alone would have: for example {@code <name>_integer
 * BIGINT}, {@code <name>_date DATE} or {@code <name>_point geometry(Point, srid)}. PostgreSQL
 * generates the typed columns from the text. A typed column name that another property already uses
 * is rejected.
 *
 * <p>A non-excluded property carrying {@code x-core-primaryKey: true} contributes its name to the
 * table's primary key, in schema property order. A non-scalar column (geometry, {@code JSONB}
 * object/array) cannot back a B-tree primary key, so such a marker is skipped.
 *
 * <p>Names in {@code excludedNames} (explicitly configured geometry columns) are skipped so they
 * are not duplicated as derived columns.
 *
 * <p>A subclass's own properties live outside the root (under {@code allOf}), so columns are
 * gathered by resolving {@code allOf} branches and their local {@code $ref} parents, not just the
 * root {@code properties}. Inherited columns come first, and on a name collision the subclass wins
 * the column type while the column keeps its first-seen position. A property-level {@code $ref}
 * stays {@code JSONB}; only node-level parents are followed.
 */
public final class DataStructureTableMapper {

  private static final Logger logger = LoggerFactory.getLogger(DataStructureTableMapper.class);

  private static final int DEFAULT_SRID = 4326;

  /** The longest identifier PostgreSQL keeps unchanged, in bytes (NAMEDATALEN - 1). */
  private static final int MAX_IDENTIFIER_BYTES = 63;

  /** Geometry properties reference a GeoJSON schema under this host; the type is the file name. */
  private static final String GEOJSON_SCHEMA_MARKER = "geojson.org/schema/";

  /** Extracts the numeric SRID from a CRS identifier such as {@code EPSG:25832}. */
  private static final Pattern EPSG_CODE = Pattern.compile("(?i)EPSG:+\\s*(\\d+)");

  private DataStructureTableMapper() {}

  public record TableColumns(
      List<ColumnConfig> columns,
      List<GeometryColumnConfig> geometryColumns,
      List<String> primaryKey) {}

  /**
   * @throws IllegalArgumentException if the schema contains no usable definition with properties
   */
  public static TableColumns deriveColumns(Map<String, Object> schema, Set<String> excludedNames) {
    // Resolve the table definition through the shared DataStructureSchema (allOf-aware) so the
    // columns and the primary key are derived from the SAME merged definition — no divergence.
    DataStructureSchema.ResolvedDefinition resolved = DataStructureSchema.resolveDefinition(schema);
    Map<String, Object> properties = resolved.properties();
    if (properties.isEmpty()) {
      throw new IllegalArgumentException(
          "dataStructure JSON Schema has no usable definition with properties; cannot derive sink"
              + " table columns");
    }
    List<String> required = List.copyOf(resolved.required());
    // The primary-key LIST is derived centrally by DataStructureSchema (shared by the PostGIS and
    // NiFi adapters, non-scalar markers already dropped) so the table PRIMARY KEY and the NiFi
    // UPSERT keys cannot diverge. An excluded name (an explicitly configured geometry column, not a
    // derived scalar column here) is dropped from the key too.
    List<String> primaryKey =
        DataStructureSchema.primaryKeyColumns(schema).stream()
            .filter(name -> !excludedNames.contains(name))
            .toList();
    Set<String> primaryKeyNames = Set.copyOf(primaryKey);

    List<ColumnConfig> columns = new ArrayList<>();
    List<GeometryColumnConfig> geometryColumns = new ArrayList<>();
    // Generated columns follow the stored columns, so the declared columns keep their positions.
    List<ColumnConfig> typedColumns = new ArrayList<>();
    List<GeometryColumnConfig> typedGeometryColumns = new ArrayList<>();
    for (Map.Entry<String, Object> property : properties.entrySet()) {
      String name = property.getKey();
      if (excludedNames.contains(name)) {
        continue;
      }
      Map<String, Object> spec = mapValue(property.getValue());
      // A primary-key column must be NOT NULL even if the schema's `required` list omits it.
      Boolean nullable = (required.contains(name) || primaryKeyNames.contains(name)) ? false : null;

      GeometryType geometryType = geometryType(stringValue(spec.get("$ref")));
      if (geometryType != null) {
        Integer srid = sridFromCrs(spec.get("crs"));
        geometryColumns.add(
            new GeometryColumnConfig(
                name, geometryType, srid != null ? srid : DEFAULT_SRID, null, nullable));
        continue;
      }
      ColumnType columnType = columnType(spec);
      columns.add(new ColumnConfig(name, columnType, null, null, null, nullable));
      if (columnType == ColumnType.TEXT) {
        addTypedColumns(
            name, spec, properties.keySet(), excludedNames, typedColumns, typedGeometryColumns);
      }
    }
    columns.addAll(typedColumns);
    geometryColumns.addAll(typedGeometryColumns);
    return new TableColumns(columns, geometryColumns, primaryKey);
  }

  /**
   * Adds the generated typed columns of the text column of an {@code anyOf}: a geometry branch to
   * {@code geometries}, every other branch to {@code columns}. A typed column must not have the
   * name of a property or of an explicitly configured geometry column ({@code excludedNames}).
   */
  private static void addTypedColumns(
      String name,
      Map<String, Object> spec,
      Set<String> propertyNames,
      Set<String> excludedNames,
      List<ColumnConfig> columns,
      List<GeometryColumnConfig> geometries) {
    for (Map.Entry<String, Map<String, Object>> column :
        DataStructureSchema.typedColumns(name, spec).entrySet()) {
      String typedName = column.getKey();
      if (propertyNames.contains(typedName)) {
        throw new IllegalArgumentException(
            "dataStructure property '"
                + typedName
                + "' has the name of the typed column of '"
                + name
                + "'; rename the property");
      }
      if (excludedNames.contains(typedName)) {
        throw new IllegalArgumentException(
            "geometry column '"
                + typedName
                + "' of the sink configuration has the name of the typed column of"
                + " dataStructure property '"
                + name
                + "'; rename the geometry column or the property");
      }
      // PostgreSQL cuts a longer name to this length, which can make the typed column name equal
      // to its source column and the CREATE TABLE fail.
      if (typedName.getBytes(StandardCharsets.UTF_8).length > MAX_IDENTIFIER_BYTES) {
        throw new IllegalArgumentException(
            "dataStructure property '"
                + name
                + "' is too long for its typed column '"
                + typedName
                + "' (at most "
                + MAX_IDENTIFIER_BYTES
                + " bytes); shorten the property name");
      }
      Map<String, Object> branch = column.getValue();
      GeometryType geometryType = geometryType(stringValue(branch.get("$ref")));
      if (geometryType != null) {
        Integer srid = sridFromCrs(branch.get("crs"));
        geometries.add(
            GeometryColumnConfig.generated(
                typedName, geometryType, srid != null ? srid : DEFAULT_SRID, name));
      } else {
        columns.add(ColumnConfig.generated(typedName, columnType(branch), name));
      }
    }
  }

  /**
   * Geometry type when the ref points at a GeoJSON geometry schema ({@code
   * https://geojson.org/schema/<Type>.json}), else null. Only GeoJSON refs are geometry; a local
   * {@code $ref} to a named type (e.g. {@code #/$defs/Point}) stays a nested object so a class
   * merely named "Point" is not misread as a geometry column.
   */
  private static GeometryType geometryType(String ref) {
    if (ref == null) {
      return null;
    }
    int marker = ref.indexOf(GEOJSON_SCHEMA_MARKER);
    if (marker < 0) {
      return null;
    }
    String name = ref.substring(marker + GEOJSON_SCHEMA_MARKER.length());
    if (name.endsWith(".json")) {
      name = name.substring(0, name.length() - ".json".length());
    }
    for (GeometryType type : GeometryType.values()) {
      if (type.name().equals(name.toUpperCase(Locale.ROOT))) {
        return type;
      }
    }
    return null;
  }

  private static ColumnType columnType(Map<String, Object> spec) {
    if (spec.get("anyOf") instanceof List<?> anyOf && !anyOf.isEmpty()) {
      return anyOfColumnType(anyOf);
    }
    if (spec.containsKey("$ref")) {
      return ColumnType.JSONB; // nested object reference
    }
    String type = stringValue(spec.get("type"));
    String format = stringValue(spec.get("format"));
    if ("string".equals(type) && format != null) {
      switch (format) {
        case "date-time":
          return ColumnType.TIMESTAMPTZ;
        case "date":
          return ColumnType.DATE;
        case "time":
          return ColumnType.TIME;
        case "uuid":
          return ColumnType.UUID;
        default:
          // fall through to the base type mapping
      }
    }
    return switch (type == null ? "" : type) {
      case "integer" -> ColumnType.BIGINT;
      case "number" -> ColumnType.DOUBLE_PRECISION;
      case "boolean" -> ColumnType.BOOLEAN;
      case "object", "array" -> ColumnType.JSONB;
      default -> ColumnType.TEXT;
    };
  }

  /**
   * The column type of an {@code anyOf}: the type of its branches when they all map to the same
   * column type, else {@code TEXT}.
   */
  private static ColumnType anyOfColumnType(List<?> anyOf) {
    Set<ColumnType> branchTypes = EnumSet.noneOf(ColumnType.class);
    for (Object branch : anyOf) {
      Map<String, Object> spec = mapValue(branch);
      // A geometry branch has no ColumnType; TEXT keeps it apart from every scalar branch.
      branchTypes.add(
          geometryType(stringValue(spec.get("$ref"))) != null ? ColumnType.TEXT : columnType(spec));
    }
    return branchTypes.size() == 1 ? branchTypes.iterator().next() : ColumnType.TEXT;
  }

  private static Map<String, Object> mapValue(Object value) {
    if (value instanceof Map<?, ?> map) {
      @SuppressWarnings("unchecked")
      Map<String, Object> cast = (Map<String, Object>) map;
      return cast;
    }
    return new LinkedHashMap<>();
  }

  private static String stringValue(Object value) {
    return value instanceof String s ? s : null;
  }

  /**
   * SRID from a CRS identifier like {@code EPSG:25832} (or a {@code urn:…:EPSG::25832} form), else
   * null.
   */
  private static Integer sridFromCrs(Object crs) {
    if (!(crs instanceof String s)) {
      return null;
    }
    Matcher matcher = EPSG_CODE.matcher(s);
    return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
  }
}
