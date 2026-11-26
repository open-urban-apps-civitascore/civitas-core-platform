/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.nifi.ngsild;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** The NGSI-LD attribute types a flat record field can become. */
enum AttributeType {
  PROPERTY("Property", "value"),
  RELATIONSHIP("Relationship", "object"),
  GEO_PROPERTY("GeoProperty", "value"),
  LANGUAGE_PROPERTY("LanguageProperty", "languageMap");

  private final String label;
  private final String valueKey;

  AttributeType(String label, String valueKey) {
    this.label = label;
    this.valueKey = valueKey;
  }

  String label() {
    return label;
  }

  /** The member of the attribute that holds the value: value, object or languageMap. */
  String valueKey() {
    return valueKey;
  }

  static AttributeType of(String label) {
    for (AttributeType type : values()) {
      if (type.label.equals(label)) {
        return type;
      }
    }
    throw new IllegalArgumentException(
        "unknown attribute type '"
            + label
            + "'; allowed are Property, Relationship, GeoProperty, LanguageProperty");
  }

  /**
   * Parses the Attribute Types property: a JSON object from attribute name to type label.
   *
   * @throws IllegalArgumentException when the text is not such an object
   */
  static Map<String, AttributeType> parse(ObjectMapper mapper, String json) {
    JsonNode parsed;
    try {
      parsed = mapper.readTree(json);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("not valid JSON: " + e.getOriginalMessage(), e);
    }
    if (parsed == null || !parsed.isObject()) {
      throw new IllegalArgumentException("not a JSON object");
    }
    Map<String, AttributeType> types = new LinkedHashMap<>();
    for (Map.Entry<String, JsonNode> entry : parsed.properties()) {
      if (!entry.getValue().isTextual()) {
        throw new IllegalArgumentException("the type of '" + entry.getKey() + "' is not a string");
      }
      types.put(entry.getKey(), of(entry.getValue().asText()));
    }
    return Collections.unmodifiableMap(types);
  }
}
