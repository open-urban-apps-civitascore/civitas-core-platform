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

import static de.civitascore.configadapter.nifi.mapping.GeometryEncoding.WKT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.schibsted.spt.data.jslt.JsltException;
import com.schibsted.spt.data.jslt.Parser;
import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConcatNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConstNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConvertNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.CopyNode;
import java.io.StringReader;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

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
   * Without this test a site that writes tenant text unquoted could add JSLT syntax, such as an
   * import or a function call, to the expression.
   */
  @Test
  void tenantTextStaysInsideItsStringLiteral() throws Exception {
    String hostile = "\") import \"lib\" as x (\"\n";
    String schema =
        MAPPER
            .createObjectNode()
            .set(
                "properties",
                MAPPER
                    .createObjectNode()
                    .<ObjectNode>set(hostile, MAPPER.createObjectNode().put("type", "number"))
                    .<ObjectNode>set("a", MAPPER.createObjectNode().put("type", "string"))
                    .<ObjectNode>set("b", MAPPER.createObjectNode().put("type", "string"))
                    .<ObjectNode>set("dated", MAPPER.createObjectNode().put("type", "string"))
                    .set("iso", MAPPER.createObjectNode().put("type", "string")))
            .toString();
    Map<String, ValueNode> fields = new LinkedHashMap<>();
    fields.put("$.label", new ConstNode(hostile, "String"));
    fields.put("$.untyped", new ConstNode(hostile, null));
    fields.put("$." + hostile, new CopyNode("$." + hostile));
    fields.put(
        "$.joined", new ConcatNode(hostile, List.of(new CopyNode("$.a"), new CopyNode("$.b"))));
    fields.put(
        "$.day",
        new ConvertNode(
            ConversionOp.TO_DATE, new CopyNode("$.dated"), "yyyy-MM-dd'" + hostile + "'"));
    fields.put(
        "$.dayText",
        new ConvertNode(ConversionOp.FORMAT, new CopyNode("$.iso"), "dd.MM.yyyy'" + hostile + "'"));
    JsltMapping mapping =
        new JsltMappingCompiler(schema(schema))
            .compile(new MappingConfig(null, null, fields), GeometryEncoding.WKT, false);
    String record =
        MAPPER
            .createObjectNode()
            .put(hostile, 1)
            .put("a", "x")
            .put("b", "y")
            .put("dated", "2026-11-16" + hostile)
            .put("iso", "2026-11-16")
            .toString();

    JsonNode row = apply(mapping, record).get(0);

    assertEquals(
        MAPPER
            .createObjectNode()
            .put("label", hostile)
            .put("untyped", hostile)
            .put(hostile, 1)
            .put("joined", "x" + hostile + "y")
            .put("day", "2026-11-16")
            .put("dayText", "16.11.2026" + hostile),
        row);
    assertTrue(mapping.expression().startsWith("def "), "NiFi reads a path-like value as a file");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "$.v[0] * 0 + 42",
        "$.v[0]) + (\"x\"",
        "$.v[*]",
        "$.v[-1]",
        "$.v[0][1]",
        "$.v[0]x",
        "$.v]",
        "$.[0]"
      })
  void rejectsAPathSegmentWithASelectorOtherThanAnIndexOrAllElements(String path) {
    assertMappingError(() -> compile(null, "{\"$.out\": \"" + escape(path) + "\"}", WKT));
    assertMappingError(() -> compile(null, "{\"" + escape(path) + "\": \"$.v\"}", WKT));
  }

  @Test
  void readsAFixedArrayIndex() throws Exception {
    assertEquals(
        "city",
        run(READINGS_SCHEMA, "{\"$.tag\": \"$.tags[1]\"}", "{\"tags\": [\"air\", \"city\"]}")
            .get(0)
            .get("tag")
            .asText());
  }

  @Test
  void rejectsATargetThatSelectsAFixedArrayElement() {
    FatalAdapterException rejected =
        assertMappingError(() -> compile(null, "{\"$.items[0].x\": \"$.v\"}", WKT));

    assertTrue(rejected.getMessage().contains("fixed array element"), rejected.getMessage());
  }

  @Test
  void rejectsATargetFieldThatIsWrittenAsAnArrayAndAsAValue() {
    FatalAdapterException rejected =
        assertMappingError(
            () -> compile(null, "{\"$.items\": \"$.v\", \"$.items[].x\": \"$.w\"}", WKT));

    assertTrue(
        rejected.getMessage().contains("both as an array and as a value"), rejected.getMessage());
  }

  @Test
  void failsTheRecordWhenAnInnerFanOutArrayIsEmptyOrMissing() throws Exception {
    JsltMapping mapping =
        compile(
            null,
            """
            {"$.station": "$.stations[].id", "$.value": "$.stations[].readings[].value"}
            """,
            WKT);

    assertRecordFails(
        mapping,
        """
        {"stations": [{"id": "A", "readings": []}, {"id": "B", "readings": [{"value": 3}]}]}
        """,
        "the fan-out source array is empty or missing");
    assertRecordFails(
        mapping,
        "{\"stations\": [{\"id\": \"A\"}]}",
        "the fan-out source array is empty or missing");
  }

  /** Without this test JSLT could read the table-row loop as an index on the fan-out rows. */
  @Test
  void fansOutIntoTableRows() throws Exception {
    JsltMapping mapping =
        new JsltMappingCompiler(schema(READINGS_SCHEMA))
            .compile(parse("{\"$.value\": \"$.readings[].value\"}"), WKT, true);

    assertEquals(
        "[{\"value\":1.5},{\"value\":2.5}]",
        apply(mapping, "{\"readings\": [{\"value\": 1.5}, {\"value\": 2.5}]}").toString());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "toDate     | dd.MM.yyyy                   | 32.13.2026",
        "toDate     | dd.MM.yyyy                   | 16.11.2026xyz",
        "toDate     | dd.MM.yyyy                   | 16.11.26",
        "toDate     | dd.MM.yyyy                   | Max Mustermann",
        "toDateTime | dd.MM.yyyy HH:mm             | 16.11.2026 25:30",
        "toDateTime | yyyy-MM-dd'T'HH:mm:ssXXX     | 2026-11-16T10:30:00",
        "toDateTime | yyyy-MM-dd'T'HH:mm:ssXXX     | 2026-11-16T10:30:00+01:00x",
        "toDateTime | yyyy-MM-dd'T'HH:mm:ssXXX     | 2026-11-16T10:30:00+01:30:00",
        "toDateTime | yyyy-MM-dd'T'HH:mm:ss.SSS    | 2026-11-16T10:30:00.5",
        "format     | dd.MM.yyyy HH:mm             | 2026-11-16 10:30:00",
        "format     | dd.MM.yyyy                   | 2026-02-30",
        "format     | HH:mm                        | 2026-11-16T25:30:00Z"
      })
  void failsTheRecordOnADateTextThatThePatternDoesNotReadExactly(
      String op, String pattern, String value) throws Exception {
    JsltMapping mapping = compile(null, dateRule(op, pattern), WKT);

    assertThrows(
        JsltException.class,
        () -> apply(mapping, MAPPER.createObjectNode().put("v", value).toString()));
  }

  @Test
  void readsADateTimeTextWithItsOffset() throws Exception {
    JsonNode row =
        run(
            null,
            dateRule("toDateTime", "yyyy-MM-dd'T'HH:mm:ssXXX"),
            "{\"v\": \"2026-11-16T10:30:00+01:00\"}");

    assertEquals("2026-11-16T09:30:00.000Z", row.get(0).get("out").asText());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "toDate     | uuuu-MM-dd",
        "toDate     | dd.MM.yy",
        "toDate     | yyyy-MM-dd[ HH:mm]",
        "toDate     | yyyy-MM-dd'T",
        "toDateTime | yyyy-MM-dd'T'HH:mm:ss.SSSSSS",
        "toDateTime | yyyy-MM-dd'T'HH:mm:ss.S",
        "toDateTime | yyyy-MM-dd'T'HH:mm:ssXXX'Z'",
        "toDateTime | yyyy-MM-dd'T'HH:mm:ssZ",
        "format     | dd.MM.uuuu"
      })
  void rejectsADatePatternThatJsltWouldReadDifferently(String op, String pattern) {
    FatalAdapterException rejected =
        assertMappingError(() -> compile(null, dateRule(op, pattern), WKT));

    assertTrue(rejected.getMessage().contains(pattern), rejected.getMessage());
  }

  @ParameterizedTest
  @ValueSource(strings = {"9007199254740993", "\"1234567890123456789\"", "-9007199254740993"})
  void toIntKeepsAWholeNumberBeyondDoublePrecision(String value) throws Exception {
    JsonNode row =
        run(null, "{\"$.out\": {\"op\": \"toInt\", \"input\": \"$.v\"}}", "{\"v\": " + value + "}");

    assertEquals(value.replace("\"", ""), row.get(0).get("out").toString());
  }

  @ParameterizedTest
  @ValueSource(strings = {"1", "yes", "t", "true ", ""})
  void rejectsABooleanLiteralThatIsNeitherTrueNorFalse(String text) {
    assertMappingError(() -> compile(null, constRule(text, "Boolean"), WKT));
  }

  @Test
  void writesABooleanLiteralInAnyCase() throws Exception {
    assertTrue(run(null, constRule("True", "Boolean"), "{}").get(0).get("out").booleanValue());
  }

  /** Without this test a short Literal would expand to gigabytes of digits in the adapter. */
  @ParameterizedTest
  @ValueSource(strings = {"1e999999999", "1e-999999999", "99999999999999999999", "1e19"})
  void rejectsANumericLiteralBeyondItsBounds(String text) {
    assertTimeoutPreemptively(
        Duration.ofSeconds(5),
        () -> assertMappingError(() -> compile(null, constRule(text, "Number"), WKT)));
  }

  @Test
  void writesANumericLiteralInPlainNotation() throws Exception {
    JsonNode row =
        run(
            null,
            """
            {"$.a": {"op": "const", "value": "0042", "valueType": "Integer"},
             "$.b": {"op": "const", "value": "1.5e2", "valueType": "Number"}}
            """,
            "{}");

    assertEquals("{\"a\":42,\"b\":150}", row.get(0).toString());
  }

  private static String dateRule(String op, String pattern) {
    return MAPPER
        .createObjectNode()
        .set(
            "$.out",
            MAPPER.createObjectNode().put("op", op).put("input", "$.v").put("pattern", pattern))
        .toString();
  }

  private static String constRule(String value, String valueType) {
    return MAPPER
        .createObjectNode()
        .set(
            "$.out",
            MAPPER
                .createObjectNode()
                .put("op", "const")
                .put("value", value)
                .put("valueType", valueType))
        .toString();
  }

  private static String escape(String text) {
    return text.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static FatalAdapterException assertMappingError(Executable compilation) {
    FatalAdapterException rejected = assertThrows(FatalAdapterException.class, compilation);
    assertEquals(AdapterErrorCode.NIFI_MAPPING_ERROR, rejected.getErrorCode());
    return rejected;
  }

  private static void assertRecordFails(JsltMapping mapping, String record, String message) {
    JsltException failure = assertThrows(JsltException.class, () -> apply(mapping, record));
    assertTrue(failure.getMessage().contains(message), failure.getMessage());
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
