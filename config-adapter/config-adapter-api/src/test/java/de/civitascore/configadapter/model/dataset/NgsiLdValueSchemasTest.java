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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NgsiLdValueSchemasTest {

  private static Map<String, Object> ordered(Object... keyValues) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < keyValues.length; i += 2) {
      map.put((String) keyValues[i], keyValues[i + 1]);
    }
    return map;
  }

  private static Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
    return ordered("type", "object", "properties", properties, "required", required);
  }

  @Test
  void buildsValueSchemaPerAttributeType() {
    Map<String, Object> schema =
        schema(
            ordered(
                "id", Map.of("type", "string"),
                "temperature",
                    ordered("type", "number", "minimum", -50, "description", "t", "x-unit", "C"),
                "refDevice", Map.of("type", "string", "format", "uri"),
                "location", Map.of("$ref", "https://geojson.org/schema/Point.json"),
                "name", Map.of("type", "object", NgsiLdSchema.NGSI_TYPE_MARKER, "LanguageProperty"),
                "status", ordered("type", "string", "enum", List.of("ok", "fail"))),
            List.of("id", "temperature", "location"));

    NgsiLdValueSchemas.EntityTypeSchemas result = NgsiLdValueSchemas.of(schema);

    assertEquals(
        List.of("temperature", "refDevice", "location", "name", "status"),
        List.copyOf(result.attributes().keySet()));
    assertEquals(
        Map.of("type", "number", "minimum", -50), result.valueSchemas().get("temperature"));
    assertEquals(Map.of("type", "string"), result.valueSchemas().get("refDevice"));
    assertEquals(
        Map.of("type", "object", "required", List.of("type")),
        result.valueSchemas().get("location"));
    assertEquals(Map.of("type", "object"), result.valueSchemas().get("name"));
    assertEquals(
        Map.of("type", "string", "enum", List.of("ok", "fail")),
        result.valueSchemas().get("status"));
    assertEquals(List.of("temperature", "location"), result.required());
  }

  @Test
  void dropsKeywordsOutsideTheDraft07Subset() {
    Map<String, Object> schema =
        schema(
            ordered(
                "level",
                ordered(
                    "type",
                    "integer",
                    "maximum",
                    10,
                    "const",
                    3,
                    "exclusiveMinimum",
                    0,
                    "anyOf",
                    List.of(Map.of("type", "integer")),
                    "$comment",
                    "x"),
                "free",
                ordered("description", "anything")),
            List.of());

    NgsiLdValueSchemas.EntityTypeSchemas result = NgsiLdValueSchemas.of(schema);

    assertEquals(Map.of("type", "integer", "maximum", 10), result.valueSchemas().get("level"));
    assertFalse(result.valueSchemas().containsKey("free"));
    assertEquals(List.of(), result.required());
  }

  @Test
  void reducesNestedObjectsAndArraysAndResolvesLocalRefs() {
    Map<String, Object> address =
        ordered(
            "type",
            "object",
            "properties",
            ordered(
                "street", ordered("type", "string", "maxLength", 80, "title", "S"),
                "zip", ordered("type", "string", "pattern", "^[0-9]{5}$")),
            "required",
            List.of("street"),
            "additionalProperties",
            false);
    Map<String, Object> schema =
        ordered(
            "type", "object",
            "properties",
                ordered(
                    "address", Map.of("$ref", "#/$defs/Address"),
                    "tags",
                        ordered(
                            "type",
                            "array",
                            "items",
                            ordered("type", "string", "minLength", 1, "examples", List.of("a"))),
                    "extra",
                        ordered("type", "object", "additionalProperties", Map.of("type", "number")),
                    "foreign", Map.of("$ref", "https://example.org/x.json")),
            "$defs", Map.of("Address", address));

    NgsiLdValueSchemas.EntityTypeSchemas result = NgsiLdValueSchemas.of(schema);

    assertEquals(
        ordered(
            "type",
            "object",
            "properties",
            ordered(
                "street", ordered("type", "string", "maxLength", 80),
                "zip", ordered("type", "string", "pattern", "^[0-9]{5}$")),
            "required",
            List.of("street"),
            "additionalProperties",
            false),
        result.valueSchemas().get("address"));
    assertEquals(
        ordered("type", "array", "items", ordered("type", "string", "minLength", 1)),
        result.valueSchemas().get("tags"));
    assertEquals(
        ordered("type", "object", "additionalProperties", Map.of("type", "number")),
        result.valueSchemas().get("extra"));
    assertFalse(result.valueSchemas().containsKey("foreign"));
    assertEquals("Property", result.attributes().get("foreign"));
  }

  @Test
  void stopsAtCyclicRefs() {
    Map<String, Object> node =
        ordered("type", "object", "properties", Map.of("next", Map.of("$ref", "#/$defs/Node")));
    Map<String, Object> schema =
        ordered(
            "type", "object",
            "properties",
                ordered("head", Map.of("$ref", "#/$defs/Node"), "size", Map.of("type", "integer")),
            "$defs", Map.of("Node", node));

    NgsiLdValueSchemas.EntityTypeSchemas result = NgsiLdValueSchemas.of(schema);

    assertEquals("object", result.valueSchemas().get("head").get("type"));
  }

  @Test
  void rejectsSchemaWithoutDefinition() {
    assertThrows(IllegalArgumentException.class, () -> NgsiLdValueSchemas.of(null));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdValueSchemas.of(Map.of()));
  }
}
