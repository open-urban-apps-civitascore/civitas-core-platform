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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.schibsted.spt.data.jslt.Parser;
import java.io.StringReader;
import org.junit.jupiter.api.Test;

/**
 * End-to-end check against the real {@code mappingConfig} JSON produced by the frontend mapping
 * editor: it must parse, compile to JSLT, and map a record.
 */
class FrontendMappingFixtureTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void realFrontendMappingCompilesAndMapsARecord() throws Exception {
    MappingConfig mapping = parse("fixtures/frontend-mapping.json");
    assertEquals(
        "urn:core:platform:civitas:datastructure:common:a49449e3-cf33-8f4a-bd69-1f751e62344a:1.0.0",
        mapping.source());

    JsonNode row =
        map(
            mapping,
            """
            {"name": "A", "adresse": "Weg 1", "klasse": {"offen": true, "Stufe": "2026-11-16",
              "Bezeichnung": "5b"}}
            """);

    // layout-only "positions" is ignored
    assertEquals(
        mapper.readTree(
            """
            {"titel": "A", "groups": {"boolean": "true", "datum": "2026-11-16"},
             "adresse": "Weg 15b"}
            """),
        row);
  }

  @Test
  void geoPointWithSwappedLonLatSourcesIsPreservedVerbatim() throws Exception {
    // The op renders lon first, then lat, into POINT(lon lat). This fixture deliberately wires
    // lon←$.lat and lat←$.long, so the compiler faithfully preserves the author's wiring — the
    // lon/lat source mapping is the author's responsibility, not the compiler's to second-guess.
    JsonNode row =
        map(parse("fixtures/frontend-mapping-geopoint.json"), "{\"lat\": 1, \"long\": 2}");

    assertEquals("POINT(1 2)", row.get("geo").asText());
    assertEquals(1, row.size());
  }

  private MappingConfig parse(String resource) throws Exception {
    return new MappingConfigParser()
        .parse(mapper.readTree(getClass().getClassLoader().getResourceAsStream(resource)));
  }

  private JsonNode map(MappingConfig mapping, String record) throws Exception {
    String expression =
        new JsltMappingCompiler(null).compile(mapping, GeometryEncoding.WKT, false).expression();
    return new Parser(new StringReader(expression))
        .withObjectFilter("true")
        .compile()
        .apply(mapper.readTree(record))
        .get(0);
  }
}
