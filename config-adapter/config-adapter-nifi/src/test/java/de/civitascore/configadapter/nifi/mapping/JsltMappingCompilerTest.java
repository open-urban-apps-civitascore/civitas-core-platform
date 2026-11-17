/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.mapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.schibsted.spt.data.jslt.JsltException;
import com.schibsted.spt.data.jslt.Parser;
import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import java.io.StringReader;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Runs the generated expressions through the JSLT version that NiFi 2.12 bundles, parsed the way
 * {@code JSLTTransformJSON} parses them with the fragment's result filter.
 */
class JsltMappingCompilerTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static final String READINGS_SCHEMA =
      """
      {"properties": {
        "stationId": {"type": "string"},
        "readings": {"type": "array", "items": {"properties": {
          "ts": {"type": "string"}, "value": {"type": "number"}}}},
        "address": {"properties": {"city": {"type": "string"}}},
        "pm2.5": {"type": "number"},
        "tags": {"type": "array", "items": {"type": "string"}}}}
      """;

  @Test
  void writesNestedTargetsAndDropsUndeclaredSourceFields() throws Exception {
    JsonNode rows =
        run(
            READINGS_SCHEMA,
            """
            {"$.place.city": "$.address.city", "$.address": "$.address", "$.pm25": "$.pm2.5"}
            """,
            """
            {"address": {"city": "Münster", "secret": "x"}, "pm2.5": 12.3, "owner": "y"}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"place": {"city": "Münster"}, "address": {"city": "Münster"}, "pm25": 12.3}]
            """),
        rows);
  }

  @Test
  void fansOutOneRecordPerElementWithTheParentFields() throws Exception {
    JsonNode rows =
        run(
            READINGS_SCHEMA,
            """
            {"$.stationId": "$.stationId", "$.value": "$.readings[].value"}
            """,
            """
            {"stationId": "ST-1", "readings": [{"value": 1.5}, {"value": 2.5}]}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"stationId": "ST-1", "value": 1.5}, {"stationId": "ST-1", "value": 2.5}]
            """),
        rows);
  }

  @Test
  void fansOutOverANestedArrayWithTheValuesOfEachLevel() throws Exception {
    JsonNode rows =
        run(
            null,
            """
            {"$.station": "$.stations[].id", "$.value": "$.stations[].readings[].value"}
            """,
            """
            {"stations": [{"id": "A", "readings": [{"value": 1}, {"value": 2}]},
                          {"id": "B", "readings": [{"value": 3}]}]}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"station": "A", "value": 1}, {"station": "A", "value": 2},
             {"station": "B", "value": 3}]
            """),
        rows);
  }

  @Test
  void failsTheRecordWhenTheFanOutArrayIsEmptyOrMissing() throws Exception {
    JsltMapping mapping =
        compile(READINGS_SCHEMA, "{\"$.value\": \"$.readings[].value\"}", GeometryEncoding.WKT);

    assertThrows(JsltException.class, () -> apply(mapping, "{\"readings\": []}"));
    assertThrows(JsltException.class, () -> apply(mapping, "{}"));
  }

  @Test
  void buildsATargetArrayPerSourceElementOrAsASingleElement() throws Exception {
    JsonNode rows =
        run(
            READINGS_SCHEMA,
            """
            {"$.measurements[].val": "$.readings[].value",
             "$.labels[].station": "$.stationId"}
            """,
            """
            {"stationId": "ST-1", "readings": [{"value": 1.5}, {"value": 2.5}]}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"measurements": [{"val": 1.5}, {"val": 2.5}], "labels": [{"station": "ST-1"}]}]
            """),
        rows);
  }

  @Test
  void convertsValuesAndFailsTheRecordOnAValueThatDoesNotConvert() throws Exception {
    String fields =
        """
        {"$.count": {"op": "toInt", "input": "$.count"},
         "$.at": {"op": "toDateTime", "input": "$.local", "pattern": "dd.MM.yyyy HH:mm"},
         "$.hour": {"op": "format", "input": "$.iso", "pattern": "HH:mm"},
         "$.epoch": {"op": "toDateTime", "input": "$.millis", "inputType": "epoch",
                      "unit": "milliseconds"},
         "$.label": {"op": "concat", "inputs": ["$.a", "$.missing", "$.b"], "separator": " "}}
        """;
    JsltMapping mapping = compile(null, fields, GeometryEncoding.WKT);
    String record =
        """
        {"count": "42", "local": "16.11.2026 10:30", "iso": "2026-11-16T10:30:00+01:00",
         "millis": 1794830400000, "a": "x", "b": "y"}
        """;
    JsonNode expected =
        MAPPER.readTree(
            """
            [{"count": 42, "at": "2026-11-16T10:30:00.000Z", "hour": "10:30",
              "epoch": "2026-11-16T12:00:00.000Z", "label": "x y"}]
            """);

    assertEquals(expected.toString(), apply(mapping, record).toString());
    assertThrows(JsltException.class, () -> apply(mapping, "{\"count\": \"42.7\"}"));
  }

  @Test
  void writesAGeoPointAsWktOrAsGeoJsonText() throws Exception {
    String fields = "{\"$.geo\": {\"op\": \"geoPoint\", \"lon\": \"$.lon\", \"lat\": \"$.lat\"}}";
    String record = "{\"lon\": 7.62, \"lat\": 51.96}";

    assertEquals(
        "POINT(7.62 51.96)",
        apply(compile(null, fields, GeometryEncoding.WKT), record).get(0).get("geo").asText());
    assertEquals(
        MAPPER.readTree("{\"type\": \"Point\", \"coordinates\": [7.62, 51.96]}"),
        MAPPER.readTree(
            apply(compile(null, fields, GeometryEncoding.GEOJSON), record)
                .get(0)
                .get("geo")
                .asText()));
  }

  @Test
  void tableRowsCarryATopLevelArrayAsJsonText() throws Exception {
    JsltMapping mapping =
        new JsltMappingCompiler(schema(READINGS_SCHEMA))
            .compile(parse("{\"$.tags\": \"$.tags\"}"), GeometryEncoding.WKT, true);

    assertEquals(
        "[\"air\",\"city\"]",
        apply(mapping, "{\"tags\": [\"air\", \"city\"]}").get(0).get("tags").asText());
  }

  @Test
  void rejectsASourcePathThatTheDataStructureOmits() {
    FatalAdapterException rejected =
        assertThrows(
            FatalAdapterException.class,
            () ->
                compile(
                    READINGS_SCHEMA, "{\"$.vendor\": \"$.meta.vendor\"}", GeometryEncoding.WKT));

    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, rejected.getErrorCode());
  }

  /**
   * Without this test a Literal or field name that closes its string literal could add JSLT syntax,
   * such as an import, to the expression.
   */
  @Test
  void tenantTextStaysInsideItsStringLiteral() throws Exception {
    String hostile = "\") import \"lib\" as x (\"\n";
    Map<String, ValueNode> fields = new LinkedHashMap<>();
    fields.put("$.label", new ValueNode.ConstNode(hostile, "String"));
    fields.put("$.copy", new ValueNode.CopyNode("$." + hostile));
    JsltMapping mapping =
        new JsltMappingCompiler(null)
            .compile(new MappingConfig(null, null, fields), GeometryEncoding.WKT, false);

    JsonNode row = apply(mapping, MAPPER.createObjectNode().put(hostile, 1).toString()).get(0);

    assertEquals(hostile, row.get("label").asText());
    assertEquals(1, row.get("copy").asInt());
    assertTrue(mapping.expression().startsWith("def "), "NiFi reads a path-like value as a file");
  }

  private static JsonNode run(String schema, String fields, String record) throws Exception {
    return apply(compile(schema, fields, GeometryEncoding.WKT), record);
  }

  private static JsltMapping compile(String schema, String fields, GeometryEncoding geometry)
      throws Exception {
    return new JsltMappingCompiler(schema(schema)).compile(parse(fields), geometry, false);
  }

  private static MappingConfig parse(String fields) throws Exception {
    return new MappingConfigParser().parse(MAPPER.readTree("{\"fields\": " + fields + "}"));
  }

  private static Map<String, Object> schema(String schema) throws Exception {
    return schema == null ? null : MAPPER.readValue(schema, new TypeReference<>() {});
  }

  private static JsonNode apply(JsltMapping mapping, String record) throws Exception {
    return new Parser(new StringReader(mapping.expression()))
        .withSource("<inline>")
        .withObjectFilter("true")
        .compile()
        .apply(MAPPER.readTree(record));
  }
}
