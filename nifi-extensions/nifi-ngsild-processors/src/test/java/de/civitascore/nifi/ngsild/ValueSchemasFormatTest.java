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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks the formats date-time, date and time against the shared vectors of the NGSI-LD guard
 * plugin (H-5). The plugin is the reference; both tests read the same file.
 */
class ValueSchemasFormatTest {

  /** Relative to the module directory, which is the working directory of the tests. */
  private static final Path FORMAT_CASES =
      Path.of("..", "..", "apisix-plugins", "ngsi-ld-guard", "t", "format-cases.json");

  static List<Arguments> formatCases() throws IOException {
    JsonNode cases = new ObjectMapper().readTree(FORMAT_CASES.toFile()).get("cases");
    List<Arguments> arguments = new ArrayList<>();
    for (JsonNode one : cases) {
      arguments.add(
          Arguments.of(
              one.get("format").asText(), one.get("value").asText(), one.get("valid").asBoolean()));
    }
    assertFalse(arguments.isEmpty(), "the shared format vectors hold no case");
    return arguments;
  }

  @ParameterizedTest(name = "{0} \"{1}\" valid={2}")
  @MethodSource("formatCases")
  void hasFormat_givesTheResultOfThePlugin(String format, String value, boolean valid) {
    assertEquals(valid, ValueSchemas.hasFormat(value, format));
  }
}
