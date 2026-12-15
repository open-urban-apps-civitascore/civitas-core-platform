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
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Runs the generated expressions through the JSLT version that NiFi 2.13 bundles, parsed the way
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

  private static final String TO_INT_RULE = "{\"$.out\": {\"op\": \"toInt\", \"input\": \"$.v\"}}";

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
  void fansOutOverAnArrayOfScalars() throws Exception {
    JsonNode rows =
        run(
            null,
            """
            {"$.stationId": "$.stationId", "$.tag": "$.tags[]"}
            """,
            """
            {"stationId": "A", "tags": ["air", "city"]}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"stationId": "A", "tag": "air"}, {"stationId": "A", "tag": "city"}]
            """),
        rows);
  }

  @Test
  void fansOutOnlyBelowAFixedIndexOfAnOuterArray() throws Exception {
    JsonNode rows =
        run(
            null,
            """
            {"$.id": "$.stations[0].readingIds[]", "$.station": "$.stations[0].name"}
            """,
            """
            {"stations": [{"name": "A", "readingIds": [1, 2]},
                          {"name": "B", "readingIds": [1, 3]}]}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"id": 1, "station": "A"}, {"id": 2, "station": "A"}]
            """),
        rows);
  }

  @Test
  void readsAFixedElementOfTheForkedArrayOnEveryRow() throws Exception {
    JsonNode rows =
        run(
            null,
            """
            {"$.value": "$.readings[].value", "$.latest": "$.readings[0].value"}
            """,
            """
            {"readings": [{"value": 1}, {"value": 2}]}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"value": 1, "latest": 1}, {"value": 2, "latest": 1}]
            """),
        rows);
  }

  @Test
  void buildsATargetArrayInsideAFanOutFromTheCurrentElement() throws Exception {
    JsonNode rows =
        run(
            null,
            """
            {"$.station": "$.stations[].id", "$.vals[].v": "$.stations[].readings[].value"}
            """,
            """
            {"stations": [{"id": "A", "readings": [{"value": 1}, {"value": 2}]},
                          {"id": "B", "readings": [{"value": 3}]}]}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"station": "A", "vals": [{"v": 1}, {"v": 2}]},
             {"station": "B", "vals": [{"v": 3}]}]
            """),
        rows);
  }

  @Test
  void failsTheRecordWhenTheFanOutArrayIsEmptyOrMissing() throws Exception {
    JsltMapping mapping =
        compile(READINGS_SCHEMA, "{\"$.value\": \"$.readings[].value\"}", GeometryEncoding.WKT);

    assertRecordFails(mapping, "{\"readings\": []}", "no array on the path has an element");
    assertRecordFails(mapping, "{}", "no array on the path has an element");
  }

  @Test
  void rejectsAMappingWithoutRules() {
    FatalAdapterException rejected = assertMappingError(() -> compile(null, "{}", WKT));

    assertTrue(rejected.getMessage().contains("no rules"), rejected.getMessage());
  }

  /** Without this test a rule on a parent field is copied into the rule of each child again. */
  @Test
  void theExpressionGrowsLinearlyWithTheRulesBelowAParentRule() throws Exception {
    assertTrue(parentWithChildRules(200) < 3 * parentWithChildRules(100));
  }

  private static int parentWithChildRules(int count) throws Exception {
    var fields = MAPPER.createObjectNode();
    var parent = fields.putObject("$.a").put("op", "concat");
    for (int i = 0; i < count; i++) {
      parent.withArray("inputs").add("$.f" + i);
      fields.put("$.a.c" + i + ".g", "$.x");
    }
    return compile(null, fields.toString(), WKT).expression().length();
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
            [{"count": 42, "at": "2026-11-16T10:30:00.000Z", "hour": "09:30",
              "epoch": "2026-11-16T12:00:00.000Z", "label": "x y"}]
            """);

    assertEquals(expected.toString(), apply(mapping, record).toString());
    assertRecordFails(
        mapping,
        "{\"count\": \"42.7\"}",
        "toInt failed for target '$.count': the value is not a whole number");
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

  @ParameterizedTest
  @EnumSource(GeometryEncoding.class)
  void writesNoGeoPointWithoutCoordinatesAndFailsTheRecordWithOnlyOne(GeometryEncoding encoding)
      throws Exception {
    JsltMapping mapping =
        compile(
            null,
            "{\"$.geo\": {\"op\": \"geoPoint\", \"lon\": \"$.lon\", \"lat\": \"$.lat\"}}",
            encoding);

    JsonNode rows = apply(mapping, "{\"lon\": null}");

    assertTrue(rows.get(0).get("geo").isNull(), rows.toString());
    assertRecordFails(
        mapping, "{\"lon\": 7.62}", "geoPoint failed for target '$.geo': a coordinate is missing");
  }

  @Test
  void mapsEachRecordOfABatchAndMarksOnlyTheRecordsThatFail() throws Exception {
    JsltMapping mapping = compile(null, TO_INT_RULE, WKT);

    JsonNode rows =
        apply(
            mapping,
            """
            [{"v": "1"}, {"v": "abc"}, {"v": 3}]
            """);

    assertEquals(3, rows.size(), rows.toString());
    assertEquals(1, rows.get(0).get("out").asInt());
    assertEquals(
        "toInt failed for target '$.out': the value is not a number",
        rows.get(1).get(JsltMappingCompiler.ERROR_FIELD).asText());
    assertEquals(3, rows.get(2).get("out").asInt());
  }

  /** Without this test a failure inside concat could turn into text and write a wrong row. */
  @Test
  void aFailureInsideAnExpressionFailsTheRecord() throws Exception {
    JsltMapping mapping =
        compile(
            null,
            """
            {"$.label": {"op": "concat", "separator": "-", "inputs": [
              "$.a", {"op": "toDate", "input": "$.day", "pattern": "dd.MM.yyyy"}]},
             "$.geo": {"op": "geoPoint", "lon": {"op": "toFloat", "input": "$.lon"},
                        "lat": "$.lat"}}
            """,
            WKT);

    assertRecordFails(
        mapping,
        """
        {"a": "x", "day": "31.02.2026", "lon": 7, "lat": 51}
        """,
        "toDate failed for target '$.label'");
    assertRecordFails(
        mapping,
        """
        {"a": "x", "day": "01.02.2026", "lon": "east", "lat": 51}
        """,
        "toFloat failed for target '$.geo'");
  }

  /** The reason reaches the NiFi log, and the value can be personal data. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"op\": \"toInt\", \"input\": \"$.v\"}",
        "{\"op\": \"toFloat\", \"input\": \"$.v\"}",
        "{\"op\": \"toUuid\", \"input\": \"$.v\"}",
        "{\"op\": \"toDate\", \"input\": \"$.v\", \"pattern\": \"dd.MM.yyyy\"}",
        "{\"op\": \"toDateTime\", \"input\": \"$.v\", \"pattern\": \"dd.MM.yyyy HH:mm\"}",
        "{\"op\": \"toDateTime\", \"input\": \"$.v\", \"inputType\": \"epoch\", \"unit\": \"seconds\"}",
        "{\"op\": \"format\", \"input\": \"$.v\", \"pattern\": \"HH:mm\"}",
        "\"$.v[].x\""
      })
  void theFailureReasonDoesNotContainTheValue(String rule) throws Exception {
    JsonNode rows =
        apply(compile(null, "{\"$.out\": " + rule + "}", WKT), "{\"v\": \"Max Mustermann\"}");

    String reason = rows.get(0).get(JsltMappingCompiler.ERROR_FIELD).asText();
    assertTrue(!reason.contains("Mustermann"), reason);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "2024-03-01T10:00:00.123Z      | HH:mm:ss.SSS             | 10:00:00.123",
        "2024-03-01T10:00:00.1+02:00   | HH:mm:ss.SSSXXX          | 08:00:00.100Z",
        "2024-03-01T10:00:00.123456Z   | HH:mm:ss.SSS             | 10:00:00.123",
        "2024-03-01T10:00:00+02:00     | yyyy-MM-dd'T'HH:mm:ssXXX | 2024-03-01T08:00:00Z",
        "2024-03-01T10:00:00           | HH:mm                    | 10:00"
      })
  void formatsTheInstantOfADateTimeText(String value, String pattern, String expected)
      throws Exception {
    JsonNode row =
        run(
            null,
            dateRule("format", pattern),
            MAPPER.createObjectNode().put("v", value).toString());

    assertEquals(expected, row.get(0).get("out").asText());
  }

  @ParameterizedTest
  @ValueSource(strings = {"2024-03-01T10:00:00.123+23:59", "2024-03-01T10:00:00+19:00"})
  void formatFailsTheRecordOnAnOffsetBeyondEighteenHours(String value) throws Exception {
    assertRecordFails(
        compile(null, dateRule("format", "HH:mm"), WKT),
        MAPPER.createObjectNode().put("v", value).toString(),
        "format failed for target '$.out': the value does not match the date pattern");
  }

  @Test
  void anEpochToDateTimeKeepsTheFractionOfADateText() throws Exception {
    String fields =
        """
        {"$.out": {"op": "toDateTime", "input": "$.v", "inputType": "epoch", "unit": "milliseconds"}}
        """;

    assertEquals(
        "2024-03-01T04:30:00.123Z",
        run(null, fields, "{\"v\": \"2024-03-01T10:00:00.123+05:30\"}").get(0).get("out").asText());
  }

  @Test
  void formatKeepsTheMillisecondsOfAConvertedEpoch() throws Exception {
    String fields =
        """
        {"$.out": {"op": "format", "pattern": "dd.MM.yyyy HH:mm:ss.SSS",
                   "input": {"op": "toDateTime", "input": "$.v", "inputType": "epoch",
                             "unit": "milliseconds"}}}
        """;

    assertEquals(
        "01.03.2024 10:00:00.123",
        run(null, fields, "{\"v\": 1709287200123}").get(0).get("out").asText());
  }

  /** Source data must not be able to fail a record or choose the text of the logged reason. */
  @Test
  void aSourceFieldNamedLikeTheMarkerIsCopiedAsData() throws Exception {
    JsonNode rows =
        run(
            null,
            "{\"$.out\": \"$.payload\"}",
            "{\"payload\": {\"core_mapping_error\": \"Max Mustermann\"}}");

    assertEquals("{\"out\":{\"core_mapping_error\":\"Max Mustermann\"}}", rows.get(0).toString());
  }

  /** A JSLT exception fails the whole batch and NiFi logs its message, which holds the value. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"$.out\": \"$.x.y\"}                | {\"x\": \"Max Mustermann\"}",
        "{\"$.out\": \"$.x[0]\"}               | {\"x\": {\"a\": \"Max Mustermann\"}}",
        "{\"$.list[].v\": \"$.items[].v\"}     | {\"items\": \"Max Mustermann\"}",
        "{\"$.out\": \"$.x\", \"$.out.k\": \"$.k\"} | {\"x\": \"Max Mustermann\", \"k\": 1}"
      })
  void aValueOfTheWrongTypeOnTheReadPathFailsTheRecord(String fields, String record)
      throws Exception {
    JsonNode rows = apply(compile(null, fields, WKT), record);

    assertEquals(1, rows.size(), rows.toString());
    String reason = rows.get(0).get(JsltMappingCompiler.ERROR_FIELD).asText();
    assertTrue(reason.contains(" failed for "), reason);
    assertTrue(!reason.contains("Mustermann"), reason);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"op\": \"toInt\", \"input\": \"$.v\"}   | 9223372036854775808.0 | toInt",
        "{\"op\": \"toInt\", \"input\": \"$.v\"}   | \"99999999999999999999\" | toInt",
        "{\"op\": \"toFloat\", \"input\": \"$.v\"} | \"1e309\"              | toFloat",
        "{\"op\": \"toDateTime\", \"input\": \"$.v\", \"inputType\": \"epoch\", \"unit\": \"seconds\"}"
            + " | 1e15 | toDateTime",
        "{\"op\": \"toDateTime\", \"input\": \"$.v\", \"inputType\": \"epoch\", \"unit\": \"milliseconds\"}"
            + " | -62135596800000 | toDateTime"
      })
  void failsTheRecordOnANumberOutsideTheTargetRange(String rule, String value, String op)
      throws Exception {
    assertRecordFails(
        compile(null, "{\"$.out\": " + rule + "}", WKT),
        "{\"v\": " + value + "}",
        op + " failed for target '$.out'");
  }

  @Test
  void rejectsATargetThatWritesTheMarkerField() {
    assertMappingError(() -> compile(null, "{\"$.core_mapping_error\": \"$.v\"}", WKT));
  }

  /** A row carrying the marker field would be routed to the error sink and its value logged. */
  @Test
  void dropsTheMarkerFieldFromACopiedRow() throws Exception {
    JsonNode rows =
        run(
            null,
            "{\"$\": \"$.v\"}",
            "{\"v\": {\"core_mapping_error\": \"Max Mustermann\", \"a\": 1}}");

    assertEquals("[{\"a\":1}]", rows.toString());
  }

  /** A row that is no object stops the whole batch in the table-row conversion. */
  @Test
  void failsTheRecordWhenARowIsNoObject() throws Exception {
    JsltMapping mapping =
        new JsltMappingCompiler(null).compile(parse("{\"$\": \"$.v\"}"), WKT, true);

    JsonNode rows = apply(mapping, "[{\"v\": 12}, {\"v\": {\"id\": 2}}]");

    assertEquals(
        "map failed for target '$': the value is not an object",
        rows.get(0).get(JsltMappingCompiler.ERROR_FIELD).asText());
    assertEquals("{\"id\":2}", rows.get(1).toString());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"address\": [\"Max Mustermann\"]}   | the source value at '$.address' is not an object",
        "{\"readings\": {\"ts\": \"Max\"}}     | the source value at '$.readings' is not an array",
        "{\"readings\": [[\"Max Mustermann\"]]} | the source value at '$.readings[]' is not an object"
      })
  void namesTheSourceFieldWhoseShapeDiffersFromTheDataStructure(String record, String reason)
      throws Exception {
    JsltMapping mapping =
        compile(
            READINGS_SCHEMA,
            "{\"$.city\": \"$.address.city\", \"$.ts\": \"$.readings[].ts\"}",
            WKT);

    JsonNode rows = apply(mapping, record);

    assertEquals(reason, rows.get(0).get(JsltMappingCompiler.ERROR_FIELD).asText());
  }

  @Test
  void aRuleThatALaterSpellingOfItsTargetReplacesReadsNothing() throws Exception {
    assertEquals(
        "[{\"out\":\"A\"}]",
        run(
                READINGS_SCHEMA,
                "{\"$.out\": \"$.missing\", \"out\": \"$.stationId\"}",
                "{\"stationId\": \"A\"}")
            .toString());
  }

  @Test
  void aFieldThatNoRuleReadsIsDroppedWhateverItsShape() throws Exception {
    JsonNode rows =
        run(
            READINGS_SCHEMA,
            "{\"$.station\": \"$.stationId\", \"$.all\": \"$.address\"}",
            """
            {"stationId": "A", "address": {"city": "Münster", "street": "x"},
             "readings": {"ts": "Max Mustermann"}, "tags": "air", "pm2.5": []}
            """);

    assertEquals("[{\"station\":\"A\",\"all\":{\"city\":\"Münster\"}}]", rows.toString());
  }

  @Test
  void readsAZeroPaddedArrayIndex() throws Exception {
    assertEquals(
        "[{\"out\":5}]", run(null, "{\"$.out\": \"$.v[001]\"}", "{\"v\": [4, 5]}").toString());
  }

  @Test
  void copiesAScalarThatADeclaredObjectFieldAlsoAllows() throws Exception {
    String schema =
        """
        {"type": "object", "properties": {"v": {"type": ["object", "string"],
          "properties": {"a": {"type": "string"}}}}}
        """;

    assertEquals(
        "[{\"out\":\"text\"}]",
        run(schema, "{\"$.out\": \"$.v\"}", "{\"v\": \"text\"}").toString());
  }

  /**
   * Without this test, resolving {@code $ref} in the adapter could recurse without end on a Data
   * structure that references itself.
   */
  @Test
  void copiesAFieldThatReferencesItsOwnDataStructureWhole() throws Exception {
    String schema =
        """
        {"type": "object", "properties": {
          "stationId": {"type": "string"},
          "parent": {"$ref": "urn:core:platform:civitas:element:common:station:1.0.0"}},
         "$defs": {"Station": {
           "$id": "urn:core:platform:civitas:element:common:station",
           "type": "object", "properties": {
             "stationId": {"type": "string"},
             "parent": {"$ref": "urn:core:platform:civitas:element:common:station:1.0.0"}}}}}
        """;
    String record =
        """
        {"stationId": "A", "parent": {"stationId": "B", "parent": {"stationId": "C"}}}
        """;

    assertEquals(
        MAPPER.readTree("[" + record + "]"),
        run(schema, "{\"$.stationId\": \"$.stationId\", \"$.parent\": \"$.parent\"}", record));
  }

  @Test
  void copiesAFieldWhoseNameHoldsASpaceBracketsAndAUnit() throws Exception {
    assertEquals(
        "[{\"temperature\":21.5}]",
        run(null, "{\"$.temperature\": \"$.Messwert (°C)\"}", "{\"Messwert (°C)\": 21.5}")
            .toString());
  }

  @Test
  void anElementWithoutTheFieldGetsNoValueFromTheParentField() throws Exception {
    JsonNode rows =
        run(
            null,
            """
            {"$.status": "$.readings[].status", "$.value": "$.readings[].value"}
            """,
            """
            {"status": "maintenance", "readings": [{"value": 1, "status": "ok"}, {"value": 2}]}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"status": "ok", "value": 1}, {"status": null, "value": 2}]
            """),
        rows);
  }

  @Test
  void aRuleOnOneChildOfACopiedObjectReplacesOnlyThatChild() throws Exception {
    JsonNode rows =
        run(
            null,
            """
            {"$.address": "$.address",
             "$.address.street": {"op": "concat", "separator": " ",
                                  "inputs": ["$.address.street", "$.address.houseNumber"]}}
            """,
            """
            {"address": {"city": "Münster", "street": "Domplatz", "houseNumber": "1"}}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"address": {"city": "Münster", "street": "Domplatz 1", "houseNumber": "1"}}]
            """),
        rows);
  }

  @Test
  void buildsNestedTargetArraysFromTheElementsOfTheirOwnParent() throws Exception {
    JsonNode rows =
        run(
            null,
            """
            {"$.stations[].id": "$.stations[].stationId",
             "$.stations[].measurements[].val": "$.stations[].readings[].value",
             "$.stations[].measurements[].time": {"op": "concat", "separator": "", "inputs": [
               {"op": "const", "value": "at:", "valueType": "String"},
               "$.stations[].readings[].ts"]}}
            """,
            """
            {"stations": [
              {"stationId": "A", "readings": [{"ts": "10:00", "value": 1}, {"ts": "10:05", "value": 2}]},
              {"stationId": "B", "readings": [{"ts": "11:00", "value": 3}]}]}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"stations": [
              {"id": "A", "measurements": [{"val": 1, "time": "at:10:00"}, {"val": 2, "time": "at:10:05"}]},
              {"id": "B", "measurements": [{"val": 3, "time": "at:11:00"}]}]}]
            """),
        rows);
  }

  @Test
  void copiesTheWholeRecordWithoutTheFieldsTheDataStructureOmits() throws Exception {
    JsonNode rows =
        run(
            READINGS_SCHEMA,
            "{\"$\": \"$\"}",
            """
            {"stationId": "A", "owner": "Max Mustermann", "address": {"city": "Münster", "secret": "x"}}
            """);

    assertEquals(
        MAPPER.readTree(
            """
            [{"stationId": "A", "address": {"city": "Münster"},
              "readings": null, "pm2.5": null, "tags": null}]
            """),
        rows);
  }

  @Test
  void readsADateTimeTextInEpochMode() throws Exception {
    JsonNode rows =
        run(
            null,
            """
            {"$.at": {"op": "toDateTime", "inputType": "epoch", "unit": "milliseconds",
                      "input": "$.v"}}
            """,
            "{\"v\": \"2026-11-16T10:30:00+01:00\"}");

    assertEquals("2026-11-16T09:30:00.000Z", rows.get(0).get("at").asText());
  }

  @Test
  void failsTheRecordOnATextWithATrailingLineBreak() throws Exception {
    assertRecordFails(
        compile(null, dateRule("toDate", "yyyy-MM-dd"), WKT),
        "{\"v\": \"2026-12-11\\n\"}",
        "toDate failed for target '$.out'");
    assertRecordFails(
        compile(null, "{\"$.out\": {\"op\": \"toUuid\", \"input\": \"$.v\"}}", WKT),
        "{\"v\": \"123e4567-e89b-12d3-a456-426614174000\\n\"}",
        "toUuid failed for target '$.out'");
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
  void anEmptyOrMissingInnerArrayYieldsNoRowForItsElementOnly() throws Exception {
    JsltMapping mapping =
        compile(
            null,
            """
            {"$.station": "$.stations[].id", "$.value": "$.stations[].readings[].value"}
            """,
            WKT);

    assertEquals(
        "[{\"station\":\"C\",\"value\":3}]",
        apply(
                mapping,
                """
                {"stations": [{"id": "A", "readings": []}, {"id": "B"},
                              {"id": "C", "readings": [{"value": 3}]}]}
                """)
            .toString());
    assertRecordFails(
        mapping,
        "{\"stations\": [{\"id\": \"A\", \"readings\": []}, {\"id\": \"B\"}]}",
        "fan-out failed over source '$.stations[].readings[]': no array on the path has an element");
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

    assertRecordFails(
        mapping,
        MAPPER.createObjectNode().put("v", value).toString(),
        "failed for target '$.out': the value does not match the date pattern");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "yyyy-MM-dd'T'HH:mm:ssXXX | 2026-11-16T10:30:00+01:00 | 2026-11-16T09:30:00.000Z",
        "yyyy-MM-dd'T'HH:mm:ssXXX | 2026-11-16T10:30:00Z      | 2026-11-16T10:30:00.000Z",
        "yyyy-MM-dd'T'HH:mm:ssXX  | 2026-11-16T10:30:00+0100  | 2026-11-16T09:30:00.000Z",
        "yyyy-MM-dd'T'HH:mm:ssXX  | 2026-11-16T10:30:00Z      | 2026-11-16T10:30:00.000Z",
        "yyyy-MM-dd'T'HH:mm:ssX   | 2026-11-16T10:30:00+01    | 2026-11-16T09:30:00.000Z",
        "yyyy-MM-dd'T'HH:mm:ssX   | 2026-11-16T10:30:00Z      | 2026-11-16T10:30:00.000Z"
      })
  void readsADateTimeTextWithItsOffset(String pattern, String value, String expected)
      throws Exception {
    JsonNode row =
        run(
            null,
            dateRule("toDateTime", pattern),
            MAPPER.createObjectNode().put("v", value).toString());

    assertEquals(expected, row.get(0).get("out").asText());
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
        "format     | dd.MM.uuuu",
        "format     | dd MMMMM yyyy",
        "format     | EEEEE",
        "format     | GGGG"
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

  private static void assertRecordFails(JsltMapping mapping, String record, String message)
      throws Exception {
    JsonNode rows = apply(mapping, record);
    assertEquals(1, rows.size(), rows.toString());
    assertEquals(1, rows.get(0).size(), rows.toString());
    String reason = rows.get(0).get(JsltMappingCompiler.ERROR_FIELD).asText();
    assertTrue(reason.contains(message), reason);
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
