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

import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.nifi.reporting.InitializationException;
import org.apache.nifi.util.TestRunner;
import org.apache.nifi.util.TestRunners;
import org.apache.nifi.web.client.provider.service.StandardWebClientServiceProvider;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The shared test vectors for one attribute of a write (R-22, R-39, AC-6): the Pipeline sink
 * accepts the same attributes as the API. The plugin reads the same file ({@code
 * t/test_attribute_cases.lua} of {@code apisix-plugins/ngsi-ld-guard}).
 */
class AttributeCasesTest {

  /** Relative to the module directory, which is the working directory of the tests. */
  private static final Path ATTRIBUTE_CASES =
      Path.of("..", "..", "apisix-plugins", "ngsi-ld-guard", "t", "attribute-cases.json");

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String WEB_CLIENT = "web-client";
  private static final String DATASET_ID = "5f0c2a8e-3b1d-4c6e-9a7f-0d2e4b6c8a10";
  private static final String CONTEXT =
      "http://portal-backend:8080/v1/contexts/urn:core:platform:civitas:element:common:"
          + "5cf6e9e7-fa0d-877a-bda7-df0cc339e439:1.0.0:ParkingSpot";

  static List<Arguments> attributeCases() throws IOException {
    JsonNode cases = MAPPER.readTree(ATTRIBUTE_CASES.toFile()).get("cases");
    List<Arguments> arguments = new ArrayList<>();
    for (JsonNode one : cases) {
      arguments.add(
          Arguments.of(
              one.get("note").asText(),
              one.get("declared").asText(),
              one.get("schema"),
              one.get("attribute"),
              one.get("valid").asBoolean()));
    }
    assertFalse(arguments.isEmpty(), "the shared attribute vectors hold no case");
    return arguments;
  }

  @ParameterizedTest(name = "{0}: valid={4}")
  @MethodSource("attributeCases")
  void theSinkGivesTheResultOfThePlugin(
      String note, String declared, JsonNode schema, JsonNode attribute, boolean valid)
      throws InitializationException {
    ObjectNode entity = MAPPER.createObjectNode();
    entity.put("id", "urn:ngsi-ld:ParkingSpot:1");
    entity.put("type", "ParkingSpot");
    entity.set("a", attribute);
    try (BrokerEndpoint broker = BrokerEndpoint.answering(201, "")) {
      TestRunner runner = runner(broker.baseUrl(), declared, schema);
      runner.enqueue(entity.toString().getBytes(StandardCharsets.UTF_8));

      runner.run();

      runner.assertAllFlowFilesTransferred(
          valid ? PutNgsiLdEntity.SUCCESS : PutNgsiLdEntity.FAILURE, 1);
    }
  }

  private static TestRunner runner(String brokerUrl, String declared, JsonNode schema)
      throws InitializationException {
    TestRunner runner = TestRunners.newTestRunner(PutNgsiLdEntity.class);
    StandardWebClientServiceProvider webClient = new StandardWebClientServiceProvider();
    runner.addControllerService(WEB_CLIENT, webClient);
    runner.enableControllerService(webClient);

    ObjectNode types = MAPPER.createObjectNode().put("a", declared);
    ObjectNode schemas = MAPPER.createObjectNode();
    if (schema != null) {
      schemas.set("a", schema);
    }
    runner.setProperty(PutNgsiLdEntity.WEB_CLIENT_SERVICE, WEB_CLIENT);
    runner.setProperty(PutNgsiLdEntity.BROKER_URL, brokerUrl);
    runner.setProperty(PutNgsiLdEntity.DATASET_ID, DATASET_ID);
    runner.setProperty(PutNgsiLdEntity.ENTITY_TYPE, "ParkingSpot");
    runner.setProperty(PutNgsiLdEntity.ENTITY_ID_FIELD, "id");
    runner.setProperty(PutNgsiLdEntity.CONTEXT_URL, CONTEXT);
    runner.setProperty(PutNgsiLdEntity.ATTRIBUTE_TYPES, types.toString());
    runner.setProperty(PutNgsiLdEntity.VALUE_SCHEMAS, schemas.toString());
    return runner;
  }
}
