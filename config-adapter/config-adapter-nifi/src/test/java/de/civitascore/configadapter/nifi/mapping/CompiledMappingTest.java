/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.mapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.civitascore.configadapter.nifi.mapping.RecordPathCompiler.ReplacementStrategy;
import de.civitascore.configadapter.nifi.mapping.RecordPathCompiler.UpdateRecordProperty;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.nifi.record.path.FieldValue;
import org.apache.nifi.record.path.RecordPath;
import org.apache.nifi.serialization.SimpleRecordSchema;
import org.apache.nifi.serialization.record.MapRecord;
import org.apache.nifi.serialization.record.Record;
import org.apache.nifi.serialization.record.RecordField;
import org.apache.nifi.serialization.record.RecordFieldType;
import org.junit.jupiter.api.Test;

/**
 * The projection that ends a mapping node (H-12): the output of a Mapping holds the fields of the
 * target and nothing of the source. The records are evaluated with NiFi's own RecordPath, the way
 * {@code UpdateRecord} applies the properties and replaces the root.
 */
class CompiledMappingTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private final MappingConfigParser parser = new MappingConfigParser();
  private final RecordPathCompiler compiler = new RecordPathCompiler();

  private CompiledMapping compile(String fieldsJson) throws Exception {
    MappingConfig config = parser.parse(mapper.readTree("{ \"fields\": " + fieldsJson + " }"));
    return compiler.compile(config, GeometryEncoding.GEOJSON);
  }

  /** A source record as the JSON reader gives it, with a null field and a case variant of id. */
  private static Record sourceRecord() {
    List<RecordField> fields =
        List.of(
            new RecordField("device_ext_id", RecordFieldType.STRING.getDataType()),
            new RecordField("ID", RecordFieldType.STRING.getDataType()),
            new RecordField("temp", RecordFieldType.DOUBLE.getDataType()),
            new RecordField("humidity", RecordFieldType.INT.getDataType()),
            new RecordField("note", RecordFieldType.STRING.getDataType()));
    Map<String, Object> values = new HashMap<>();
    values.put("device_ext_id", "sensor-7");
    values.put("ID", "other");
    values.put("temp", 21.5);
    values.put("humidity", 40);
    values.put("note", null);
    return new MapRecord(new SimpleRecordSchema(fields), values);
  }

  /**
   * Applies the properties like {@code UpdateRecord}, then the projection that replaces the root.
   */
  private static Record run(CompiledMapping compiled, Record record) {
    for (UpdateRecordProperty property : compiled.properties()) {
      List<FieldValue> destinations =
          RecordPath.compile(property.recordPath()).evaluate(record).getSelectedFields().toList();
      if (property.strategy() == ReplacementStrategy.LITERAL_VALUE) {
        destinations.forEach(destination -> destination.updateValue(property.value()));
        continue;
      }
      FieldValue source =
          RecordPath.compile(property.value())
              .evaluate(record)
              .getSelectedFields()
              .findFirst()
              .orElse(null);
      for (FieldValue destination : destinations) {
        if (source == null) {
          destination.updateValue(null);
        } else {
          destination.updateValue(source.getValue(), source.getField().getDataType());
        }
      }
    }
    record.incorporateInactiveFields();
    UpdateRecordProperty projection = compiled.projection().orElseThrow();
    assertEquals("/", projection.recordPath());
    assertEquals(ReplacementStrategy.RECORD_PATH_VALUE, projection.strategy());
    Object root =
        RecordPath.compile(projection.value())
            .evaluate(record)
            .getSelectedFields()
            .findFirst()
            .orElseThrow()
            .getValue();
    return (Record) root;
  }

  @Test
  void theOutputHasTheTargetFieldsOnly() throws Exception {
    CompiledMapping compiled =
        compile(
            "{ \"$.id\": \"$.device_ext_id\", \"$.temperature\": \"$.temp\","
                + " \"$.status\": { \"op\": \"const\", \"value\": \"ok\" } }");

    Record out = run(compiled, sourceRecord());

    assertEquals(List.of("id", "temperature", "status"), out.getSchema().getFieldNames());
    // The renamed primary key carries the source value; the source field and its case variant
    // "ID" are gone.
    assertEquals("sensor-7", out.getValue("id"));
    assertEquals(21.5, out.getValue("temperature"));
    assertEquals(
        RecordFieldType.DOUBLE, out.getSchema().getDataType("temperature").get().getFieldType());
    assertEquals("ok", out.getValue("status"));
  }

  @Test
  void unmappedSourceFieldsAreGoneAlsoWhenTheyAreNull() throws Exception {
    // The null field "note" is the case a wildcard removal would miss: RecordPath skips nulls.
    CompiledMapping compiled = compile("{ \"$.temperature\": \"$.temp\" }");

    Record out = run(compiled, sourceRecord());

    assertEquals(List.of("temperature"), out.getSchema().getFieldNames());
    assertEquals(21.5, out.getValue("temperature"));
  }

  @Test
  void aTargetFieldWithoutASourceValueStaysAsNull() throws Exception {
    // UpdateRecord writes null for a source path that resolves to nothing; the sink sees the
    // field, as before the projection.
    CompiledMapping compiled =
        compile("{ \"$.id\": \"$.device_ext_id\", \"$.pressure\": \"$.missing\" }");

    Record out = run(compiled, sourceRecord());

    assertEquals(List.of("id", "pressure"), out.getSchema().getFieldNames());
    assertNull(out.getValue("pressure"));
  }

  @Test
  void nestedAndArrayTargetsKeepTheirTopLevelField() throws Exception {
    CompiledMapping compiled =
        compile(
            "{ \"$.position.lat\": \"$.lat\", \"$.items[].name\": \"$.items[].label\","
                + " \"$.position.lon\": \"$.lon\", \"$.name\": \"$.label\" }");

    assertEquals(
        "recordOf('position', /'position', 'items', /'items', 'name', /'name')",
        compiled.projection().orElseThrow().value());
  }

  @Test
  void aFieldNameWithAQuoteIsEscaped() throws Exception {
    CompiledMapping compiled = compile("{ \"$.it's\": \"$.temp\" }");

    String value = compiled.projection().orElseThrow().value();
    assertEquals("recordOf('it\\'s', /'it\\'s')", value);
    RecordPath.compile(value);
  }

  @Test
  void flatFrostFieldsAreProjectedByTheirFlatNames() {
    CompiledMapping compiled =
        new CompiledMapping(
            List.of(
                new UpdateRecordProperty(
                    "/sta_0_name", "/station", ReplacementStrategy.RECORD_PATH_VALUE),
                new UpdateRecordProperty(
                    "/sta_1_description", "imported", ReplacementStrategy.LITERAL_VALUE)),
            ForkPlan.NONE);

    assertEquals(
        "recordOf('sta_0_name', /'sta_0_name', 'sta_1_description', /'sta_1_description')",
        compiled.projection().orElseThrow().value());
  }

  @Test
  void noProjectionWithoutFieldsOrWhenTheMappingReplacesTheRoot() throws Exception {
    assertTrue(compile("{}").projection().isEmpty());
    assertTrue(compile("{ \"$\": \"$.payload\", \"$.a\": \"$.b\" }").projection().isEmpty());
  }
}
