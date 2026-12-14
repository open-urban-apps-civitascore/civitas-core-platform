/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.configuration.AdapterConfig;
import de.civitascore.configadapter.nifi.flow.DeploymentPlan;
import de.civitascore.configadapter.nifi.rest.NifiRestClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;

class NifiSagaHandlerTest {

  private static final String MASTER_KEY_HEX =
      "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

  private final ObjectMapper mapper = new ObjectMapper();
  private AdapterConfig config;
  private NifiRestClient restClient;
  private NifiSagaHandler handler;

  @BeforeEach
  void setUp() {
    config = mock(AdapterConfig.class);
    when(config.getProperty(any(), any()))
        .thenAnswer(invocation -> invocation.getArgument(1)); // return defaults
    when(config.getProperty("nifi.master-key", null)).thenReturn(MASTER_KEY_HEX);
    // platform sink connections the planner requires (FROST base URL / PostGIS DB URL)
    when(config.getProperty("nifi.frost.url", null))
        .thenReturn("http://frost:8080/FROST-Server/v1.1");
    when(config.getProperty("frost.basic.auth.username")).thenReturn("frost");
    when(config.getProperty("frost.basic.auth.password")).thenReturn("secret");
    when(config.getProperty("nifi.postgis.url", null))
        .thenReturn("jdbc:postgresql://db:5432/civitas");

    restClient = mock(NifiRestClient.class);
    handler = new NifiSagaHandler();
    handler.setTestNifiClient(restClient);
    handler.initialize(config);
  }

  private Map<String, Object> map(String json) throws Exception {
    return mapper.readValue(json, new TypeReference<>() {});
  }

  private Map<String, Object> deployPayload() throws Exception {
    return map(
        """
        {
          "type": "EXECUTE_STEP",
          "sagaId": "saga-1",
          "stepId": "deploy-pipelines",
          "adapter": "nifi",
          "operation": "DEPLOY_PIPELINES",
          "projectId": "5",
          "artifacts": {
            "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] },
            "sk-1": { "connectionType": "postgis", "tables": [ { "id": "tbl-obs", "name": "obs", "element": "el-1" } ] },
            "el-1": { "type": "object", "properties": { "id": { "type": "string" } },
              "required": ["id"] },
            "map-1": { "fields": { "$.id": "$.id" } }
          },
          "dataPipelines": [
            { "id": "p-1", "version": "1", "action": "ADD",
              "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-1"],
              "data": { "nodes": [
                  { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                  { "id": "m", "kind": "mapping", "mappingRef": "map-1" },
                  { "id": "sink", "kind": "sink", "sinkRef": "sk-1", "tableId": "tbl-obs" } ],
                "edges": [
                  { "id": "e1", "source": "src", "target": "m" },
                  { "id": "e2", "source": "m", "target": "sink" } ] } }
          ]
        }
        """);
  }

  private SagaCommandMessage deployCommand() throws Exception {
    return SagaCommandMessage.fromMap(deployPayload());
  }

  @Test
  void deployDispatchesToClientAndReportsIds() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-99");

    SagaCommandResult result = handler.handle(deployCommand());

    assertEquals("STEP_COMPLETED", result.type());
    assertEquals(List.of("p-1"), result.resultData().get("pipelineIds"));
    assertEquals(List.of("pg-99"), result.resultData().get("nifiProcessGroupIds"));

    verify(restClient, times(1)).deployFlow(any(DeploymentPlan.class));
  }

  @Test
  void initializeWiresOidcTokenProviderFromNifiOidcProperties() throws Exception {
    // Pins the nifi.oidc.* property-key contract. doInitialize() builds the real token provider
    // from
    // these keys and no other test exercises it (the rest inject the client), so a typo in a key or
    // default would pass the whole suite and only fail at deploy. Point token-uri + nifi.url at
    // WireMock, run a real deploy, and assert the token endpoint got the configured credentials.
    WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    server.start();
    try {
      server.stubFor(
          post(urlEqualTo("/realms/civitas-core/protocol/openid-connect/token"))
              .willReturn(
                  aResponse()
                      .withStatus(200)
                      .withHeader("Content-Type", "application/json")
                      .withBody("{\"access_token\":\"tok\",\"expires_in\":300}")));
      // NiFi's first call fails fatally — we only need the preceding token fetch to have happened.
      server.stubFor(
          get(urlEqualTo("/nifi-api/process-groups/root")).willReturn(aResponse().withStatus(400)));

      AdapterConfig config = mock(AdapterConfig.class);
      when(config.getProperty(any(), any())).thenAnswer(inv -> inv.getArgument(1));
      when(config.getProperty("nifi.master-key", null)).thenReturn(MASTER_KEY_HEX);
      when(config.getProperty("nifi.frost.url", null))
          .thenReturn("http://frost:8080/FROST-Server/v1.1");
      when(config.getProperty("frost.basic.auth.username")).thenReturn("frost");
      when(config.getProperty("frost.basic.auth.password")).thenReturn("secret");
      when(config.getProperty("nifi.postgis.url", null))
          .thenReturn("jdbc:postgresql://db:5432/civitas");
      when(config.getProperty(eq("nifi.url"), any())).thenReturn(server.baseUrl());
      when(config.getProperty(eq("nifi.oidc.token-uri"), any()))
          .thenReturn(server.baseUrl() + "/realms/civitas-core/protocol/openid-connect/token");
      when(config.getProperty(eq("nifi.oidc.client-id"), any())).thenReturn("nifi-test-id");
      when(config.getProperty(eq("nifi.oidc.client-secret"), any())).thenReturn("nifi-test-secret");

      try (NifiSagaHandler realHandler = new NifiSagaHandler()) {
        realHandler.initialize(config); // no setTestNifiClient → real client + token provider
        realHandler.handle(deployCommand()); // deploy → authenticate() → token fetch, then NiFi 400

        server.verify(
            postRequestedFor(urlEqualTo("/realms/civitas-core/protocol/openid-connect/token"))
                .withRequestBody(containing("grant_type=client_credentials"))
                .withRequestBody(containing("client_id=nifi-test-id"))
                .withRequestBody(containing("client_secret=nifi-test-secret")));
      }
    } finally {
      server.stop();
    }
  }

  private static final String INVALID_PAYLOAD_ERROR = "DEPLOY_PIPELINES failed: Validation failed";

  @SuppressWarnings("unchecked")
  private static Map<String, Object> artifacts(Map<String, Object> payload) {
    return (Map<String, Object>) payload.get("artifacts");
  }

  /**
   * The deploy command with the Data structure that the selected table's {@code element} names
   * replaced by the given JSON object.
   */
  private SagaCommandMessage deployWithDataStructure(String dataStructureJson) throws Exception {
    Map<String, Object> payload = deployPayload();
    artifacts(payload).put("el-1", map(dataStructureJson));
    return SagaCommandMessage.fromMap(payload);
  }

  private SagaCommandMessage deployCommandWith(String extra) throws Exception {
    Map<String, Object> payload = deployPayload();
    payload.putAll(map(extra));
    return SagaCommandMessage.fromMap(payload);
  }

  @Test
  void absentArtifactsFailsBeforeDeploying() throws Exception {
    Map<String, Object> payload = deployPayload();
    payload.remove("artifacts");

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_FAILED", result.type());
    assertEquals(INVALID_PAYLOAD_ERROR, result.error());
    verify(restClient, never()).deployFlow(any());
  }

  @Test
  void nonObjectArtifactsFailsBeforeDeploying() throws Exception {
    SagaCommandResult result = handler.handle(deployCommandWith("{ \"artifacts\": [\"ds-1\"] }"));

    assertEquals(INVALID_PAYLOAD_ERROR, result.error());
    verify(restClient, never()).deployFlow(any());
  }

  @Test
  void nonObjectArtifactFailsBeforeDeploying() throws Exception {
    Map<String, Object> payload = deployPayload();
    artifacts(payload).put("unused", "document");

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals(INVALID_PAYLOAD_ERROR, result.error());
    verify(restClient, never()).deployFlow(any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"sk-1", "map-1"})
  void nodeReferenceMissingFromArtifactsFailsBeforeDeploying(String ref) throws Exception {
    Map<String, Object> payload = deployPayload();
    artifacts(payload).remove(ref);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_FAILED", result.type());
    assertEquals(INVALID_PAYLOAD_ERROR, result.error());
    verify(restClient, never()).deployFlow(any());
  }

  private static final String PINNED_SOURCE =
      "urn:core:dataset:d:datasource:c:9787c3df-5325-8a02-8722-d44c626bed38:1.0.0";
  private static final String CURRENT_SOURCE =
      "urn:core:dataset:d:datasource:c:9787c3df-5325-8a02-8722-d44c626bed38:1.1.0";
  private static final String LATEST_SOURCE =
      "urn:core:dataset:d:datasource:c:9787c3df-5325-8a02-8722-d44c626bed38:latest";
  private static final String PINNED_SINK =
      "urn:core:dataset:d:datasink:c:5e0d3a41-7b2c-8f19-a6d4-3c2b1a0f9e8d:1.0.0";
  private static final String CURRENT_SINK =
      "urn:core:dataset:d:datasink:c:5e0d3a41-7b2c-8f19-a6d4-3c2b1a0f9e8d:1.1.0";

  /**
   * The deploy command with its source and sink nodes pinned to the 1.0.0 configurations and the
   * pipeline associated with the 1.1.0 ones, as after an edit of the Data source and the Data sink
   * that the pipeline was not saved again for. {@code artifacts} holds the current ones only.
   */
  private Map<String, Object> deployPayloadWithDriftedConfigurations() throws Exception {
    Map<String, Object> payload = deployPayload();
    Map<String, Object> artifacts = artifacts(payload);
    artifacts.put(
        CURRENT_SOURCE,
        map(
            "{ \"connectionType\": \"mqtt\", \"urls\": [\"tcp://m:1883\"], \"topics\": [\"t/current\"] }"));
    artifacts.put(
        CURRENT_SINK,
        map(
            "{ \"connectionType\": \"postgis\", \"tables\": [ { \"id\": \"tbl-obs\", \"name\": \"obs_current\", \"element\": \"el-1\" } ] }"));
    String json =
        mapper
            .writeValueAsString(payload)
            .replace("\"sourceRef\":\"ds-1\"", "\"sourceRef\":\"" + PINNED_SOURCE + "\"")
            .replace("\"sinkRef\":\"sk-1\"", "\"sinkRef\":\"" + PINNED_SINK + "\"")
            .replace("[\"ds-1\"]", "[\"" + CURRENT_SOURCE + "\"]")
            .replace("[\"sk-1\"]", "[\"" + CURRENT_SINK + "\"]");
    Map<String, Object> drifted = map(json);
    artifacts(drifted).remove("ds-1");
    artifacts(drifted).remove("sk-1");
    return drifted;
  }

  @Test
  void deployUsesTheCurrentConfigurationsThatTheAssociationNames() throws Exception {
    Map<String, Object> payload = deployPayloadWithDriftedConfigurations();
    artifacts(payload)
        .put(
            PINNED_SOURCE,
            map(
                "{ \"connectionType\": \"mqtt\", \"urls\": [\"tcp://m:1883\"], \"topics\": [\"t/pinned\"] }"));
    artifacts(payload)
        .put(
            PINNED_SINK,
            map(
                "{ \"connectionType\": \"postgis\", \"tables\": [ { \"id\": \"tbl-obs\", \"name\": \"obs_pinned\", \"element\": \"el-1\" } ] }"));
    when(restClient.deployFlow(any())).thenReturn("pg-1");

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_COMPLETED", result.type());
    ArgumentCaptor<DeploymentPlan> plan = ArgumentCaptor.forClass(DeploymentPlan.class);
    verify(restClient, times(1)).deployFlow(plan.capture());
    String snapshot = plan.getValue().snapshotJson();
    assertTrue(snapshot.contains("t/current"), "the current Data source configuration deploys");
    assertTrue(snapshot.contains("obs_current"), "the current Data sink configuration deploys");
    assertFalse(snapshot.contains("t/pinned"), "the pinned Data source configuration does not");
    assertFalse(snapshot.contains("obs_pinned"), "the pinned Data sink configuration does not");
  }

  @ParameterizedTest
  @ValueSource(strings = {LATEST_SOURCE, PINNED_SOURCE})
  void sourceReferenceDeploysTheCurrentConfigurationWithoutAnArtifactOfItsOwn(String sourceRef)
      throws Exception {
    Map<String, Object> drifted = deployPayloadWithDriftedConfigurations();
    artifacts(drifted).put(PINNED_SINK, artifacts(drifted).get(CURRENT_SINK));
    Map<String, Object> payload =
        map(
            mapper
                .writeValueAsString(drifted)
                .replace(
                    "\"sourceRef\":\"" + PINNED_SOURCE + "\"",
                    "\"sourceRef\":\"" + sourceRef + "\""));
    when(restClient.deployFlow(any())).thenReturn("pg-1");

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_COMPLETED", result.type());
    ArgumentCaptor<DeploymentPlan> plan = ArgumentCaptor.forClass(DeploymentPlan.class);
    verify(restClient, times(1)).deployFlow(plan.capture());
    assertTrue(plan.getValue().snapshotJson().contains("t/current"));
  }

  @Test
  void currentConfigurationMissingFromArtifactsFailsBeforeDeploying() throws Exception {
    Map<String, Object> payload = deployPayloadWithDriftedConfigurations();
    artifacts(payload).put(PINNED_SOURCE, artifacts(payload).remove(CURRENT_SOURCE));
    artifacts(payload).put(PINNED_SINK, artifacts(payload).get(CURRENT_SINK));

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals(INVALID_PAYLOAD_ERROR, result.error());
    verify(restClient, never()).deployFlow(any());
  }

  @Test
  void sinkElementMissingFromArtifactsFailsBeforeDeploying() throws Exception {
    Map<String, Object> payload = deployPayload();
    artifacts(payload).remove("el-1");

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals(INVALID_PAYLOAD_ERROR, result.error());
    verify(restClient, never()).deployFlow(any());
  }

  @Test
  void deployWithMissingReferenceInALaterPipelineDeploysNothing() throws Exception {
    // A failed step stores no compensation data, so a flow deployed before the defective pipeline
    // would stay in NiFi.
    Map<String, Object> payload = deployPayload();
    Map<String, Object> second =
        map(
            """
            { "id": "p-2", "version": "1", "action": "ADD",
              "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-missing"],
              "data": { "nodes": [
                  { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                  { "id": "sink", "kind": "sink", "sinkRef": "sk-missing", "tableId": "tbl-obs" } ],
                "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } }
            """);
    @SuppressWarnings("unchecked")
    List<Object> pipelines = (List<Object>) payload.get("dataPipelines");
    pipelines.add(second);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_FAILED", result.type());
    assertEquals(INVALID_PAYLOAD_ERROR, result.error());
    verify(restClient, never()).deployFlow(any());
  }

  @Test
  void updateWithMissingReferenceInALaterPipelineChangesNothing() throws Exception {
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "u", "adapter": "nifi",
              "operation": "UPDATE_PIPELINES",
              "artifacts": {
                "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] },
                "sk-1": { "connectionType": "postgis", "tables": [ { "id": "tbl-obs", "name": "obs" } ] } },
              "dataPipelines": [
                { "id": "p-1", "version": "2", "action": "UPDATE",
                  "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-1"],
                  "data": { "nodes": [
                      { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                      { "id": "sink", "kind": "sink", "sinkRef": "sk-1", "tableId": "tbl-obs" } ],
                    "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } },
                { "id": "p-0", "version": "1", "action": "DELETE", "data": null,
                  "dataSourceIds": [], "dataSinkIds": [] },
                { "id": "p-2", "version": "1", "action": "ADD",
                  "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-missing"],
                  "data": { "nodes": [
                      { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                      { "id": "sink", "kind": "sink", "sinkRef": "sk-missing", "tableId": "tbl-obs" } ],
                    "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } } ] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("UPDATE_PIPELINES failed: Validation failed", result.error());
    verify(restClient, never()).deployFlow(any());
    verify(restClient, never()).deleteFlowByName(any());
  }

  @Test
  void updateRemovesTheFlowOfADeletedPipelineAndStopsMonitoringIt() throws Exception {
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "u", "adapter": "nifi",
              "operation": "UPDATE_PIPELINES",
              "artifacts": {},
              "dataPipelines": [
                { "id": "p-0", "version": "1", "action": "DELETE", "data": null,
                  "dataSourceIds": [], "dataSinkIds": [] } ] }
            """);

    try (MockedConstruction<NifiRuntimeMonitor> monitors =
        mockConstruction(NifiRuntimeMonitor.class)) {
      NifiSagaHandler monitored = new NifiSagaHandler();
      monitored.setTestNifiClient(restClient);
      monitored.initialize(config);

      SagaCommandResult result = monitored.handle(SagaCommandMessage.fromMap(payload));

      assertEquals("STEP_COMPLETED", result.type());
      assertEquals(List.of("p-0"), result.resultData().get("pipelineIds"));
      verify(restClient).deleteFlowByName("pipeline-p-0");
      verify(monitors.constructed().getFirst()).unregister("p-0");
    }
  }

  private Map<String, Object> restorePayload() throws Exception {
    Map<String, Object> payload = deployPayload();
    payload.put("type", "COMPENSATE_STEP");
    payload.put("operation", "RESTORE_PIPELINES");
    return payload;
  }

  @Test
  void restoreRedeploysFromArtifacts() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-1");

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(restorePayload()));

    assertEquals("COMPENSATION_COMPLETED", result.type());
    verify(restClient, times(1)).deployFlow(any(DeploymentPlan.class));
  }

  @Test
  void restoreWithoutArtifactsFailsTheCompensation() throws Exception {
    Map<String, Object> payload = restorePayload();
    payload.remove("artifacts");

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("COMPENSATION_FAILED", result.type());
    assertEquals("RESTORE_PIPELINES failed: Validation failed", result.error());
    verify(restClient, never()).deployFlow(any());
  }

  @Test
  void restoreWithMissingReferenceInALaterPipelineDeploysNothing() throws Exception {
    // A restore that deploys the pipelines before the defective one would leave a partial
    // compensation behind.
    Map<String, Object> payload = restorePayload();
    Map<String, Object> second =
        map(
            """
            { "id": "p-2", "version": "1", "action": "ADD",
              "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-missing"],
              "data": { "nodes": [
                  { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                  { "id": "sink", "kind": "sink", "sinkRef": "sk-missing", "tableId": "tbl-obs" } ],
                "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } }
            """);
    @SuppressWarnings("unchecked")
    List<Object> pipelines = (List<Object>) payload.get("dataPipelines");
    pipelines.add(second);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("COMPENSATION_FAILED", result.type());
    assertEquals("RESTORE_PIPELINES failed: Validation failed", result.error());
    verify(restClient, never()).deployFlow(any());
  }

  @ParameterizedTest
  @CsvSource({
    "EXECUTE_STEP, DEPLOY_PIPELINES, STEP_FAILED",
    "EXECUTE_STEP, UPDATE_PIPELINES, STEP_FAILED",
    "COMPENSATE_STEP, RESTORE_PIPELINES, COMPENSATION_FAILED"
  })
  void planningErrorInALaterPipelineDeploysNothing(String type, String operation, String failedType)
      throws Exception {
    Map<String, Object> payload = deployPayload();
    payload.put("type", type);
    payload.put("operation", operation);
    artifacts(payload)
        .put(
            "map-el",
            map("{ \"fields\": { \"$.id\": { \"op\": \"const\", \"value\": \"${HOSTNAME}\" } } }"));
    Map<String, Object> second =
        map(
            """
            { "id": "p-2", "version": "1", "action": "ADD",
              "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-1"],
              "data": { "nodes": [
                  { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                  { "id": "m", "kind": "mapping", "mappingRef": "map-el" },
                  { "id": "sink", "kind": "sink", "sinkRef": "sk-1", "tableId": "tbl-obs" } ],
                "edges": [
                  { "id": "e1", "source": "src", "target": "m" },
                  { "id": "e2", "source": "m", "target": "sink" } ] } }
            """);
    @SuppressWarnings("unchecked")
    List<Object> pipelines = (List<Object>) payload.get("dataPipelines");
    pipelines.add(second);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals(failedType, result.type());
    assertEquals(operation + " failed: Unsupported pipeline combination", result.error());
    verify(restClient, never()).deployFlow(any());
  }

  /**
   * The deploy command with a second pipeline from an HTTP/REST Data source through a cron node to
   * the PostGIS sink. Its source node {@code http-src} reads the API call {@code stations} by its
   * id.
   */
  private Map<String, Object> deployPayloadWithHttpPipeline() throws Exception {
    Map<String, Object> payload = deployPayload();
    artifacts(payload)
        .put(
            "ds-http",
            map(
                """
                { "id": "ds-http", "connectionType": "http", "element": "el-http",
                  "baseUrl": "https://api.example.org/v1",
                  "authentication": { "type": "NONE" },
                  "apiCalls": [ { "id": "3f6b2c1e-8d4a-4c7b-9e21-5a0f7d3c9b14", "name": "stations", "method": "GET", "path": "/stations",
                    "headers": [ { "name": "Accept", "value": "application/json" } ] } ] }
                """));
    artifacts(payload)
        .put(
            "el-http",
            map(
                """
                { "type": "object", "properties": { "stationid": { "type": "string" } } }
                """));
    pipelines(payload)
        .add(
            map(
                """
                { "id": "p-2", "version": "1", "action": "ADD",
                  "dataSourceIds": ["ds-http"], "dataSinkIds": ["sk-1"],
                  "data": { "nodes": [
                      { "id": "start", "kind": "start" },
                      { "id": "cron", "kind": "cron", "cronExpression": "0 */10 * * * ?" },
                      { "id": "http-src", "kind": "source", "sourceRef": "ds-http",
                        "apiCallId": "3f6b2c1e-8d4a-4c7b-9e21-5a0f7d3c9b14" },
                      { "id": "sink", "kind": "sink", "sinkRef": "sk-1", "tableId": "tbl-obs" } ],
                    "edges": [
                      { "id": "e0", "source": "start", "target": "cron" },
                      { "id": "e1", "source": "cron", "target": "http-src" },
                      { "id": "e2", "source": "http-src", "target": "sink" } ] } }
                """));
    return payload;
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> pipelines(Map<String, Object> payload) {
    return (List<Map<String, Object>>) payload.get("dataPipelines");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> graph(Map<String, Object> payload, int pipeline) {
    return (Map<String, Object>) pipelines(payload).get(pipeline).get("data");
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> nodes(Map<String, Object> payload, int pipeline) {
    return (List<Map<String, Object>>) graph(payload, pipeline).get("nodes");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> httpSource(Map<String, Object> payload) {
    return (Map<String, Object>) artifacts(payload).get("ds-http");
  }

  @Test
  void deployWithHttpPipelineDeploysBothPipelines() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-1", "pg-2");

    SagaCommandResult result =
        handler.handle(SagaCommandMessage.fromMap(deployPayloadWithHttpPipeline()));

    assertEquals("STEP_COMPLETED", result.type());
    assertEquals(List.of("p-1", "p-2"), result.resultData().get("pipelineIds"));
  }

  @SuppressWarnings("unchecked")
  static List<Arguments> refusedHttpPipelines() {
    return List.of(
        Arguments.of(
            "unknown API call",
            (Consumer<Map<String, Object>>)
                payload -> nodes(payload, 1).get(2).put("apiCallId", "stations"),
            List.of("'http-src'", "'stations'")),
        Arguments.of(
            "no API call",
            (Consumer<Map<String, Object>>) payload -> nodes(payload, 1).get(2).remove("apiCallId"),
            List.of("'http-src'", "names no API call")),
        Arguments.of(
            "API call on an MQTT source node",
            (Consumer<Map<String, Object>>)
                payload -> nodes(payload, 0).getFirst().put("apiCallId", "stations"),
            List.of("'src'", "names an API call")),
        Arguments.of(
            "no cron node",
            (Consumer<Map<String, Object>>)
                payload -> {
                  nodes(payload, 1).remove(1);
                  graph(payload, 1)
                      .put(
                          "edges",
                          List.of(
                              Map.of("id", "e1", "source", "start", "target", "http-src"),
                              Map.of("id", "e2", "source", "http-src", "target", "sink")));
                },
            List.of("'http-src'", "has no cron node")),
        Arguments.of(
            "password in plain text",
            (Consumer<Map<String, Object>>)
                payload ->
                    httpSource(payload)
                        .put(
                            "authentication",
                            Map.of("type", "BASIC", "username", "reader", "password", "pw")),
            List.of("password must be encrypted")),
        Arguments.of(
            "parameter reference in a header value",
            (Consumer<Map<String, Object>>)
                payload -> {
                  List<Map<String, Object>> calls =
                      (List<Map<String, Object>>) httpSource(payload).get("apiCalls");
                  ((List<Map<String, Object>>) calls.getFirst().get("headers"))
                      .getFirst()
                      .put("value", "#{secret}");
                },
            List.of("API Call")));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("refusedHttpPipelines")
  void refusedHttpPipelineStopsTheDeploymentAndNamesTheCause(
      String condition, Consumer<Map<String, Object>> defect, List<String> named) throws Exception {
    Map<String, Object> payload = deployPayloadWithHttpPipeline();
    defect.accept(payload);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("DEPLOY_PIPELINES failed: Unsupported pipeline combination", result.error());
    @SuppressWarnings("unchecked")
    Map<String, Object> status = (Map<String, Object>) result.resultData().get("pipelineStatus");
    String detail = String.valueOf(status.get("stacktrace"));
    for (String expected : named) {
      assertTrue(detail.contains(expected), detail);
    }
    verifyNoInteractions(restClient);
  }

  static List<Arguments> httpPipelinesWithoutTheirDataStructure() {
    return List.of(
        Arguments.of(
            "no element",
            (Consumer<Map<String, Object>>) payload -> httpSource(payload).remove("element")),
        Arguments.of(
            "no artifact for the element",
            (Consumer<Map<String, Object>>) payload -> artifacts(payload).remove("el-http")));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("httpPipelinesWithoutTheirDataStructure")
  void httpPipelineWithoutItsDataStructureIsRefusedBeforeTheFirstNifiCall(
      String condition, Consumer<Map<String, Object>> defect) throws Exception {
    Map<String, Object> payload = deployPayloadWithHttpPipeline();
    defect.accept(payload);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals(INVALID_PAYLOAD_ERROR, result.error());
    @SuppressWarnings("unchecked")
    Map<String, Object> status = (Map<String, Object>) result.resultData().get("pipelineStatus");
    String detail = String.valueOf(status.get("stacktrace"));
    assertTrue(detail.contains("'ds-http'"), detail);
    verifyNoInteractions(restClient);
  }

  @Test
  void deployResolvesMappingFromArtifacts() throws Exception {
    Map<String, Object> payload = deployPayload();
    artifacts(payload).put("map-1", map("{ \"fields\": { \"$.renamed\": \"$.id\" } }"));

    String snapshot = capturedSnapshot(SagaCommandMessage.fromMap(payload));

    assertTrue(
        snapshot.contains("\\\"renamed\\\": field($r, \\\"id\\\", \\\"$.id\\\")"),
        "the mapping's target path is compiled");
  }

  /** Deploys the command and returns the flow snapshot handed to the REST client. */
  private String capturedSnapshot(SagaCommandMessage command) throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-1");
    handler.handle(command);
    ArgumentCaptor<DeploymentPlan> plan = ArgumentCaptor.forClass(DeploymentPlan.class);
    verify(restClient).deployFlow(plan.capture());
    return plan.getValue().snapshotJson();
  }

  @Test
  void deployDerivesUpsertKeysFromTheDataStructureTheSinkElementNames() throws Exception {
    // the cross-adapter "single source of truth": NiFi Update Keys come from x-core-primaryKey,
    // exactly like the PostGIS PRIMARY KEY
    String snapshot =
        capturedSnapshot(
            deployWithDataStructure(
                "{ \"properties\": { \"id\": { \"type\": \"string\", \"x-core-primaryKey\": true },"
                    + " \"v\": { \"type\": \"string\" } } }"));
    assertTrue(snapshot.contains("\"Statement Type\":\"UPSERT\""), "UPSERT enabled by marker");
    assertTrue(snapshot.contains("\"Update Keys\":\"id\""), "Update Keys from marker");
  }

  /** The internal failure detail of a refused step. */
  @SuppressWarnings("unchecked")
  private static String failureDetail(SagaCommandResult result) {
    Map<String, Object> status = (Map<String, Object>) result.resultData().get("pipelineStatus");
    return String.valueOf(status.get("stacktrace"));
  }

  @Test
  void postgisSinkNodeWithoutTableIsRefusedAndNamed() throws Exception {
    Map<String, Object> payload = deployPayload();
    nodes(payload, 0).get(2).remove("tableId");

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("DEPLOY_PIPELINES failed: Unsupported pipeline combination", result.error());
    String detail = failureDetail(result);
    assertTrue(detail.contains("'sink'") && detail.contains("selects no table"), detail);
    verifyNoInteractions(restClient);
  }

  @Test
  void postgisSinkNodeSelectingAnUndefinedTableIsRefused() throws Exception {
    Map<String, Object> payload = deployPayload();
    nodes(payload, 0).get(2).put("tableId", "tbl-other");

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("DEPLOY_PIPELINES failed: Unsupported pipeline combination", result.error());
    String detail = failureDetail(result);
    assertTrue(detail.contains("'sink'") && detail.contains("'tbl-other'"), detail);
    verifyNoInteractions(restClient);
  }

  @Test
  void tableSelectionDeploysTheDefinedTableName() throws Exception {
    String snapshot = capturedSnapshot(SagaCommandMessage.fromMap(deployPayload()));

    assertTrue(snapshot.contains("\"Table Name\":\"obs\""), snapshot);
    assertFalse(snapshot.contains("tbl-obs"), "the table id is not deployed");
  }

  @Test
  void twoPipelinesIntoOnePostgisStorageWriteTheirOwnTables() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-1", "pg-2");
    Map<String, Object> payload = deployPayload();
    artifacts(payload)
        .put(
            "sk-1",
            map(
                """
                { "connectionType": "postgis", "tables": [
                  { "id": "tbl-obs", "name": "obs", "element": "el-1" },
                  { "id": "tbl-stations", "name": "stations", "element": "el-2" } ] }
                """));
    // The stations table has its own version: a primary key that the obs version lacks.
    artifacts(payload)
        .put(
            "el-2",
            map(
                """
                { "type": "object",
                  "properties": { "id": { "type": "string", "x-core-primaryKey": true } },
                  "required": ["id"] }
                """));
    pipelines(payload)
        .add(
            map(
                """
                { "id": "p-2", "version": "1", "action": "ADD",
                  "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-1"],
                  "data": { "nodes": [
                      { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                      { "id": "m", "kind": "mapping", "mappingRef": "map-1" },
                      { "id": "sink", "kind": "sink", "sinkRef": "sk-1", "tableId": "tbl-stations" } ],
                    "edges": [
                      { "id": "e1", "source": "src", "target": "m" },
                      { "id": "e2", "source": "m", "target": "sink" } ] } }
                """));

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_COMPLETED", result.type());
    ArgumentCaptor<DeploymentPlan> plans = ArgumentCaptor.forClass(DeploymentPlan.class);
    verify(restClient, times(2)).deployFlow(plans.capture());
    Map<String, String> snapshots = new LinkedHashMap<>();
    for (DeploymentPlan plan : plans.getAllValues()) {
      snapshots.put(plan.processGroupName(), plan.snapshotJson());
    }
    assertTrue(snapshots.get("pipeline-p-1").contains("\"Table Name\":\"obs\""));
    assertFalse(snapshots.get("pipeline-p-1").contains("\"Table Name\":\"stations\""));
    assertTrue(snapshots.get("pipeline-p-2").contains("\"Table Name\":\"stations\""));
    assertFalse(snapshots.get("pipeline-p-2").contains("\"Table Name\":\"obs\""));
    assertTrue(snapshots.get("pipeline-p-2").contains("\"Update Keys\":\"id\""));
    assertFalse(snapshots.get("pipeline-p-1").contains("\"Update Keys\":\"id\""));
  }

  @Test
  void presentButNonObjectPipelineDataIsRejected() throws Exception {
    // a present-but-non-object 'data' is corrupt — coercing it to an empty graph would misreport
    // the failure as a missing datasource node instead of the real payload corruption.
    SagaCommandResult result =
        handler.handle(
            SagaCommandMessage.fromMap(
                map(
                    """
                    { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "d", "adapter": "nifi",
                      "operation": "DEPLOY_PIPELINES", "artifacts": {},
                      "dataPipelines": [ { "id": "p-1", "version": "1", "action": "ADD", "data": "not-an-object" } ] }
                    """)));
    assertEquals("STEP_FAILED", result.type());
    verify(restClient, times(0)).deployFlow(any());
  }

  @Test
  void deleteDispatchesByProcessGroupName() throws Exception {
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "delete",
              "adapter": "nifi", "operation": "DELETE_PIPELINES",
              "pipelineIds": ["p-1", "p-2"] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_COMPLETED", result.type());
    verify(restClient).deleteFlowByName(eq("pipeline-p-1"));
    verify(restClient).deleteFlowByName(eq("pipeline-p-2"));
  }

  @Test
  void compensationTearsDownEveryDeployedPipeline() throws Exception {
    // The saga replays the deploy step's compensationData (its pipelineIds) as a COMPENSATE_STEP;
    // the sibling pipelines a failed deploy already deployed must all be removed (issue #1842).
    Map<String, Object> payload =
        map(
            """
            { "type": "COMPENSATE_STEP", "sagaId": "s", "stepId": "deploy-pipelines",
              "adapter": "nifi", "operation": "DELETE_PIPELINES",
              "pipelineIds": ["p-1", "p-2", "p-3"] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("COMPENSATION_COMPLETED", result.type());
    verify(restClient).deleteFlowByName(eq("pipeline-p-1"));
    verify(restClient).deleteFlowByName(eq("pipeline-p-2"));
    verify(restClient).deleteFlowByName(eq("pipeline-p-3"));
  }

  /**
   * A FROST-sink command: the shared payload of the FROST deploy tests. {@code projectIdField} is a
   * raw JSON member line (e.g. {@code "projectId": "5",}) or empty for an absent id.
   */
  private SagaCommandMessage frostCommand(String operation, String action, String projectIdField)
      throws Exception {
    return SagaCommandMessage.fromMap(
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "saga-frost", "stepId": "pipelines",
              "adapter": "nifi", "operation": "%s",
              %s
              "artifacts": {
                "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] },
                "sk-f": { "connectionType": "frost" } },
              "dataPipelines": [ { "id": "p-1", "version": "1", "action": "%s",
                "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-f"],
                "data": { "nodes": [
                    { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                    { "id": "sink", "kind": "sink", "sinkRef": "sk-f", "port": "ThingTree" } ],
                  "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } } ] }
            """
                .formatted(operation, projectIdField, action)));
  }

  @Test
  void aSinkNodeNamesItsStorageByLatestAgainstVersionedArtifactKeys() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-1");
    String storage =
        "urn:core:platform:civitas:datasink:common:7d2e4f60-8a1b-4c3d-9e5f-6a7b8c9d0e1f";

    SagaCommandResult result =
        handler.handle(
            SagaCommandMessage.fromMap(
                map(
                    """
                    { "type": "EXECUTE_STEP", "sagaId": "saga-frost", "stepId": "pipelines",
                      "adapter": "nifi", "operation": "DEPLOY_PIPELINES", "projectId": "5",
                      "artifacts": {
                        "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] },
                        "%1$s:1.0.0": { "connectionType": "frost" } },
                      "dataPipelines": [
                        { "id": "p-1", "version": "1", "action": "ADD",
                          "dataSourceIds": ["ds-1"], "dataSinkIds": ["%1$s:1.0.0"],
                          "data": { "nodes": [
                              { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                              { "id": "sink", "kind": "sink", "sinkRef": "%1$s:latest", "port": "ThingTree" } ],
                            "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } } ] }
                    """
                        .formatted(storage))));

    assertEquals("STEP_COMPLETED", result.type());
    verify(restClient).deployFlow(any());
  }

  @Test
  void twoPipelinesIntoOneFrostStorageKeepTheirOwnPorts() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-1", "pg-2");

    SagaCommandResult result =
        handler.handle(
            SagaCommandMessage.fromMap(
                map(
                    """
                    { "type": "EXECUTE_STEP", "sagaId": "saga-frost", "stepId": "pipelines",
                      "adapter": "nifi", "operation": "DEPLOY_PIPELINES", "projectId": "5",
                      "artifacts": {
                        "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] },
                        "sk-f": { "connectionType": "frost" } },
                      "dataPipelines": [
                        { "id": "p-1", "version": "1", "action": "ADD",
                          "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-f"],
                          "data": { "nodes": [
                              { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                              { "id": "sink", "kind": "sink", "sinkRef": "sk-f", "port": "ThingTree" } ],
                            "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } },
                        { "id": "p-2", "version": "1", "action": "ADD",
                          "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-f"],
                          "data": { "nodes": [
                              { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                              { "id": "sink", "kind": "sink", "sinkRef": "sk-f", "port": "Things" } ],
                            "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } } ] }
                    """)));

    assertEquals("STEP_COMPLETED", result.type());
    ArgumentCaptor<DeploymentPlan> plans = ArgumentCaptor.forClass(DeploymentPlan.class);
    verify(restClient, times(2)).deployFlow(plans.capture());
    assertTrue(plans.getAllValues().get(0).snapshotJson().contains("\"Port\":\"ThingTree\""));
    assertTrue(plans.getAllValues().get(1).snapshotJson().contains("\"Port\":\"Things\""));
  }

  /** A Pipeline into a FROST and a POSTGIS storage, whose one sink node names {@code sinkRef}. */
  private SagaCommandMessage twoStorageCommand(String dataSinkIds, String sinkNode)
      throws Exception {
    return SagaCommandMessage.fromMap(
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "saga-1", "stepId": "pipelines",
              "adapter": "nifi", "operation": "DEPLOY_PIPELINES", "projectId": "5",
              "artifacts": {
                "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] },
                "sk-f": { "connectionType": "frost" },
                "sk-1": { "connectionType": "postgis", "tables": [ { "id": "tbl-obs", "name": "obs_table", "element": "el-1" } ] },
                "el-1": { "type": "object", "properties": { "id": { "type": "string" } },
                  "required": ["id"] } },
              "dataPipelines": [ { "id": "p-1", "version": "1", "action": "ADD",
                "dataSourceIds": ["ds-1"], "dataSinkIds": %s,
                "data": { "nodes": [
                    { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                    %s ],
                  "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } } ] }
            """
                .formatted(dataSinkIds, sinkNode)));
  }

  @Test
  void aSinkNodeWritesIntoTheStorageItNamesAmongSeveral() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-1");

    SagaCommandResult result =
        handler.handle(
            twoStorageCommand(
                "[\"sk-f\", \"sk-1\"]",
                "{ \"id\": \"sink\", \"kind\": \"sink\", \"sinkRef\": \"sk-1\","
                    + " \"tableId\": \"tbl-obs\" }"));

    assertEquals("STEP_COMPLETED", result.type());
    ArgumentCaptor<DeploymentPlan> plan = ArgumentCaptor.forClass(DeploymentPlan.class);
    verify(restClient).deployFlow(plan.capture());
    assertTrue(plan.getValue().snapshotJson().contains("obs_table"));
    assertFalse(plan.getValue().snapshotJson().contains("\"Port\""));
  }

  @Test
  void aSinkNodeOfAStorageMissingFromTheDataSinkIdsFailsBeforeDeploying() throws Exception {
    SagaCommandResult result =
        handler.handle(
            twoStorageCommand(
                "[\"sk-f\"]",
                "{ \"id\": \"sink\", \"kind\": \"sink\", \"sinkRef\": \"sk-1\","
                    + " \"tableId\": \"tbl-obs\" }"));

    assertEquals("DEPLOY_PIPELINES failed: Unsupported pipeline combination", result.error());
    verify(restClient, never()).deployFlow(any());
  }

  @Test
  void deployResolvesFrostSinkNodeAndScopesFlowToProject() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-frost");

    SagaCommandResult result =
        handler.handle(frostCommand("DEPLOY_PIPELINES", "ADD", "\"projectId\": \"5\","));

    // the graph's frost sink node resolves from the artifacts; the passthrough flow
    // consumes the raw STA envelope (no mapping node)
    assertEquals("STEP_COMPLETED", result.type());
    ArgumentCaptor<DeploymentPlan> plan = ArgumentCaptor.forClass(DeploymentPlan.class);
    verify(restClient).deployFlow(plan.capture());
    // the saga's projectId scopes the flow to the dataset's FROST project
    assertTrue(plan.getValue().snapshotJson().contains("\"FROST Project Id\":\"5\""));
  }

  @Test
  void updateThreadsProjectIdIntoRedeployedFrostFlow() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-frost-upd");

    SagaCommandResult result =
        handler.handle(frostCommand("UPDATE_PIPELINES", "UPDATE", "\"projectId\": \"9\","));

    assertEquals("STEP_COMPLETED", result.type());
    ArgumentCaptor<DeploymentPlan> plan = ArgumentCaptor.forClass(DeploymentPlan.class);
    verify(restClient).deployFlow(plan.capture());
    assertTrue(plan.getValue().snapshotJson().contains("\"FROST Project Id\":\"9\""));
  }

  @Test
  void frostDeployWithNonNumericProjectIdFailsTheStep() throws Exception {
    // A present-but-non-numeric id must fail the step through the safe-external-message path
    // (never deploy, never leak the raw value across the result topic).
    SagaCommandResult result =
        handler.handle(frostCommand("DEPLOY_PIPELINES", "ADD", "\"projectId\": \"1) or true\","));

    assertEquals("STEP_FAILED", result.type());
    assertFalse(result.error().contains("1) or true"), "raw payload value must not leak");
    verify(restClient, times(0)).deployFlow(any());
  }

  @Test
  void frostDeployWithoutProjectIdFailsTheStep() throws Exception {
    // Without the FROST create-project step's result the flow would post to the server root,
    // invisible through the dataset's named API — fail the saga instead of deploying it.
    SagaCommandResult result = handler.handle(frostCommand("DEPLOY_PIPELINES", "ADD", ""));

    assertEquals("STEP_FAILED", result.type());
    verify(restClient, times(0)).deployFlow(any());
  }

  @Test
  void deployFailureBecomesStepFailed() throws Exception {
    when(restClient.deployFlow(any()))
        .thenThrow(
            new de.civitascore.configadapter.exception.RetryableAdapterException(
                de.civitascore.configadapter.model.AdapterErrorCode.NIFI_ERROR, "boom"));

    SagaCommandResult result = handler.handle(deployCommand());

    assertEquals("STEP_FAILED", result.type());
    assertTrue(result.error().contains("DEPLOY_PIPELINES failed"));
  }

  @Test
  void publishedFailureCarriesOnlySafeExternalMessageNotInternalDetail() throws Exception {
    // The internal message would leak NiFi's raw response (hostnames, DB URL, "Invalid SNI") into
    // the published failure event. Only the safe external message may cross the trust boundary.
    when(restClient.deployFlow(any()))
        .thenThrow(
            new de.civitascore.configadapter.exception.RetryableAdapterException(
                de.civitascore.configadapter.model.AdapterErrorCode.NIFI_ERROR,
                "authenticate: connect to civitas-nifi:8443 failed — Invalid SNI, db civitas-db:5432"));

    SagaCommandResult result = handler.handle(deployCommand());

    assertEquals("STEP_FAILED", result.type());
    assertTrue(
        result.error().contains("Pipeline service error"),
        "published error must be the safe external message");
    assertFalse(result.error().contains("civitas-nifi"), "internal host detail must not leak");
    assertFalse(result.error().contains("Invalid SNI"), "internal NiFi body must not leak");
    assertFalse(result.error().contains("civitas-db"), "internal DB detail must not leak");
  }

  @Test
  void deleteWithNonStringPipelineIdFailsBeforeDeletingAnything() throws Exception {
    // A malformed pipelineIds element must fail the step cleanly (INVALID_PAYLOAD) up front — never
    // after some pipelines have already been deleted by a cast that blows up mid-loop.
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "delete",
              "adapter": "nifi", "operation": "DELETE_PIPELINES",
              "pipelineIds": ["p-1", 42] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_FAILED", result.type());
    verify(restClient, times(0)).deleteFlowByName(any());
  }

  @Test
  void blankPipelineIdIsRejected() throws Exception {
    // a blank id would build a "pipeline-" process-group name that could collide/mis-target —
    // reject
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "d", "adapter": "nifi",
              "operation": "DEPLOY_PIPELINES", "artifacts": {},
              "dataPipelines": [ { "id": "  ", "version": "1", "action": "ADD",
                "data": { "nodes": [], "edges": [] } } ] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_FAILED", result.type());
    verify(restClient, times(0)).deployFlow(any());
  }

  @Test
  void unknownOperationIsReported() throws Exception {
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "x",
              "adapter": "nifi", "operation": "FROBNICATE" }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));
    assertEquals("STEP_FAILED", result.type());
  }

  @Test
  void unreferencedArtifactIsInert() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-1");
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "d", "adapter": "nifi",
              "operation": "DEPLOY_PIPELINES",
              "artifacts": {
                "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] },
                "sk-1": { "connectionType": "postgis", "tables": [ { "id": "tbl-obs", "name": "obs" } ] },
                "sk-unused": { "connectionType": "postgis", "tables": [ { "id": "tbl-other", "name": "other" } ] } },
              "dataPipelines": [ { "id": "p-1", "version": "1", "action": "ADD",
                "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-1"],
                "data": { "nodes": [
                    { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                    { "id": "sink", "kind": "sink", "sinkRef": "sk-1", "tableId": "tbl-obs" } ],
                  "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } } ] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_COMPLETED", result.type());
    verify(restClient, times(1)).deployFlow(any());
  }

  @Test
  void pipelinesResolveTheirOwnSources() throws Exception {
    // Two pipelines with different datasources deploy independently, each from its own sourceRef.
    when(restClient.deployFlow(any())).thenReturn("pg-1", "pg-2");
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "d", "adapter": "nifi",
              "operation": "DEPLOY_PIPELINES",
              "artifacts": {
                "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["a/+"] },
                "ds-2": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["b/+"] },
                "sk-1": { "connectionType": "postgis", "tables": [ { "id": "tbl-t1", "name": "t1" } ] },
                "sk-2": { "connectionType": "postgis", "tables": [ { "id": "tbl-t2", "name": "t2" } ] } },
              "dataPipelines": [
                { "id": "p-1", "version": "1", "action": "ADD",
                  "dataSourceIds": ["ds-1"], "dataSinkIds": ["sk-1"],
                  "data": { "nodes": [
                      { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                      { "id": "sink", "kind": "sink", "sinkRef": "sk-1", "tableId": "tbl-t1" } ],
                    "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } },
                { "id": "p-2", "version": "1", "action": "ADD",
                  "dataSourceIds": ["ds-2"], "dataSinkIds": ["sk-2"],
                  "data": { "nodes": [
                      { "id": "src", "kind": "source", "sourceRef": "ds-2" },
                      { "id": "sink", "kind": "sink", "sinkRef": "sk-2", "tableId": "tbl-t2" } ],
                    "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } }
              ] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_COMPLETED", result.type());
    assertEquals(List.of("p-1", "p-2"), result.resultData().get("pipelineIds"));
    verify(restClient, times(2)).deployFlow(any());
  }

  @Test
  void pipelineWithoutSinkNodeFailsTheStep() throws Exception {
    // The graph is authoritative: a pipeline without a wired sink node cannot deploy — there is
    // no implicit platform-FROST default.
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "d", "adapter": "nifi",
              "operation": "DEPLOY_PIPELINES", "projectId": "5",
              "artifacts": {
                "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] } },
              "dataPipelines": [ { "id": "p-1", "version": "1", "action": "ADD",
                "dataSourceIds": ["ds-1"], "dataSinkIds": [],
                "data": { "nodes": [
                    { "id": "src", "kind": "source", "sourceRef": "ds-1" } ],
                  "edges": [] } } ] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_FAILED", result.type());
    verify(restClient, times(0)).deployFlow(any());
  }

  @Test
  void graphEntityIdMissingFromPipelineAssociationFailsTheStep() throws Exception {
    // The graph's source node must reference an entity the pipeline actually declares — a
    // divergence between graph and dataSourceIds is a corrupt payload, not something to heal.
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "d", "adapter": "nifi",
              "operation": "DEPLOY_PIPELINES",
              "artifacts": {
                "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] },
                "sk-1": { "connectionType": "postgis", "tables": [ { "id": "tbl-obs", "name": "obs" } ] } },
              "dataPipelines": [ { "id": "p-1", "version": "1", "action": "ADD",
                "dataSourceIds": ["ds-other"], "dataSinkIds": ["sk-1"],
                "data": { "nodes": [
                    { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                    { "id": "sink", "kind": "sink", "sinkRef": "sk-1", "tableId": "tbl-obs" } ],
                  "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } } ] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_FAILED", result.type());
    verify(restClient, times(0)).deployFlow(any());
  }

  @Test
  void nonListDataSourceIdsFailsTheStep() throws Exception {
    // A present-but-non-list dataSourceIds is a corrupt payload; coercing it to empty would fail
    // later with a misleading id-association error instead of naming the field defect.
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "d", "adapter": "nifi",
              "operation": "DEPLOY_PIPELINES",
              "artifacts": {
                "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] },
                "sk-1": { "connectionType": "postgis", "tables": [ { "id": "tbl-obs", "name": "obs" } ] } },
              "dataPipelines": [ { "id": "p-1", "version": "1", "action": "ADD",
                "dataSourceIds": "ds-1", "dataSinkIds": ["sk-1"],
                "data": { "nodes": [
                    { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                    { "id": "sink", "kind": "sink", "sinkRef": "sk-1", "tableId": "tbl-obs" } ],
                  "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } } ] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_FAILED", result.type());
    verify(restClient, times(0)).deployFlow(any());
  }

  @Test
  void triggerWithoutPipelineAssociationsFailsTheStep() throws Exception {
    // A trigger that carries no dataSourceIds at all (it predates per-pipeline associations, or
    // the datasource was never associated) must fail the deploy; the internal detail names that
    // condition instead of misreporting an id mismatch.
    Map<String, Object> payload =
        map(
            """
            { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "d", "adapter": "nifi",
              "operation": "DEPLOY_PIPELINES",
              "artifacts": {
                "ds-1": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["t/+"] },
                "sk-1": { "connectionType": "postgis", "tables": [ { "id": "tbl-obs", "name": "obs" } ] } },
              "dataPipelines": [ { "id": "p-1", "version": "1", "action": "ADD",
                "data": { "nodes": [
                    { "id": "src", "kind": "source", "sourceRef": "ds-1" },
                    { "id": "sink", "kind": "sink", "sinkRef": "sk-1", "tableId": "tbl-obs" } ],
                  "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } } ] }
            """);

    SagaCommandResult result = handler.handle(SagaCommandMessage.fromMap(payload));

    assertEquals("STEP_FAILED", result.type());
    verify(restClient, times(0)).deployFlow(any());
  }

  // ─── AC-46: several pipelines into one NGSI_LD sink (spec E10) ──────────────

  private static final String NGSI_SINK_ID =
      "urn:core:dataset:acme:datasink:weather:0b5e3c1a-6f8e-4c55-9d0e-2b8a6d1f7c11:1.0.0";

  private static final String NGSI_ELEMENT =
      "urn:core:dataset:acme:element:weather:cf6397e4-7b2e-855b-9b65-162d59762bb2:1.0.0";

  /** The handler with the NGSI-LD endpoints configured. */
  private NifiSagaHandler ngsiLdHandler() {
    AdapterConfig config = mock(AdapterConfig.class);
    when(config.getProperty(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
    when(config.getProperty("nifi.master-key", null)).thenReturn(MASTER_KEY_HEX);
    when(config.getProperty("nifi.ngsild.broker.url", null))
        .thenReturn("http://civitas-scorpio:9090");
    when(config.getProperty("nifi.ngsild.context.internal.base", null))
        .thenReturn("http://portal-backend:8080/v1/contexts");
    NifiSagaHandler ngsiLd = new NifiSagaHandler();
    ngsiLd.setTestNifiClient(restClient);
    ngsiLd.initialize(config);
    return ngsiLd;
  }

  /** A pipeline into the NGSI_LD storage whose sink node writes WeatherObserved. */
  private static String ngsiLdPipeline(String id, String action, String source) {
    return ngsiLdPipeline(id, action, source, "WeatherObserved");
  }

  /** A pipeline into the NGSI_LD storage whose sink node names the entity type by its id. */
  private static String ngsiLdPipeline(String id, String action, String source, String entityType) {
    return """
    { "id": "%s", "version": "1", "action": "%s",
      "dataSourceIds": ["%s"], "dataSinkIds": ["%s"],
      "data": { "nodes": [
          { "id": "src", "kind": "source", "sourceRef": "%s" },
          { "id": "sink", "kind": "sink", "sinkRef": "%s", "entityTypeId": "et-%s" } ],
        "edges": [ { "id": "e1", "source": "src", "target": "sink" } ] } }
    """
        .formatted(id, action, source, NGSI_SINK_ID, source, NGSI_SINK_ID, entityType);
  }

  private static String deletedPipeline(String id) {
    return """
    { "id": "%s", "version": "0", "action": "DELETE", "dataSourceIds": [], "dataSinkIds": [] }
    """
        .formatted(id);
  }

  private SagaCommandMessage ngsiLdCommand(String operation, String... pipelines) throws Exception {
    return SagaCommandMessage.fromMap(ngsiLdCommandMap(operation, pipelines));
  }

  private Map<String, Object> ngsiLdCommandMap(String operation, String... pipelines)
      throws Exception {
    return (map(
        """
        { "type": "EXECUTE_STEP", "sagaId": "s", "stepId": "d", "adapter": "nifi",
          "operation": "%s",
          "datasetId": "3f2b8c1e-6a4d-4e2f-9b7a-1c5d8e9f0a12",
          "artifacts": {
            "ds-a": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["a/+"] },
            "ds-b": { "connectionType": "mqtt", "urls": ["tcp://m:1883"], "topics": ["b/+"] },
            "%s": { "connectionType": "ngsi_ld", "entityTypes": [
                { "id": "et-WeatherObserved", "entityType": "WeatherObserved", "element": "%s" },
                { "id": "et-Device", "entityType": "Device", "element": "%s" } ] },
            "%s": { "type": "object",
              "properties": {
                "stationCode": { "type": "string", "x-core-primaryKey": true },
                "name": { "type": "string" },
                "temperature": { "type": "number" } },
              "required": ["stationCode", "name", "temperature"] } },
          "dataPipelines": [ %s ] }
        """
            .formatted(
                operation,
                NGSI_SINK_ID,
                NGSI_ELEMENT,
                NGSI_ELEMENT,
                NGSI_ELEMENT,
                String.join(",", pipelines))));
  }

  /** The PutNgsiLdEntity processor of every deployed plan, keyed by process-group name. */
  private Map<String, JsonNode> deployedNgsiLdProcessors(int deployments) throws Exception {
    ArgumentCaptor<DeploymentPlan> plans = ArgumentCaptor.forClass(DeploymentPlan.class);
    verify(restClient, times(deployments)).deployFlow(plans.capture());
    Map<String, JsonNode> byGroup = new LinkedHashMap<>();
    for (DeploymentPlan plan : plans.getAllValues()) {
      JsonNode put = null;
      for (JsonNode p :
          mapper.readTree(plan.snapshotJson()).get("flowContents").get("processors")) {
        if (p.path("type").asText().endsWith(".PutNgsiLdEntity")) {
          put = p;
        }
      }
      assertNotNull(put, "no PutNgsiLdEntity in " + plan.processGroupName());
      byGroup.put(plan.processGroupName(), put);
    }
    return byGroup;
  }

  @Test
  void twoPipelinesIntoOneNgsiLdSinkGetOneProcessorEachWithoutRequiredAttributes()
      throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-a", "pg-b");

    SagaCommandResult result =
        ngsiLdHandler()
            .handle(
                ngsiLdCommand(
                    "DEPLOY_PIPELINES",
                    ngsiLdPipeline("p-a", "ADD", "ds-a"),
                    ngsiLdPipeline("p-b", "ADD", "ds-b")));

    assertEquals("STEP_COMPLETED", result.type());
    assertEquals(List.of("pg-a", "pg-b"), result.resultData().get("nifiProcessGroupIds"));
    Map<String, JsonNode> processors = deployedNgsiLdProcessors(2);
    assertEquals(List.of("pipeline-p-a", "pipeline-p-b"), List.copyOf(processors.keySet()));
    JsonNode a = processors.get("pipeline-p-a");
    JsonNode b = processors.get("pipeline-p-b");
    assertNotEquals(a.get("identifier").asText(), b.get("identifier").asText(), "no id collision");
    for (JsonNode put : processors.values()) {
      JsonNode properties = put.get("properties");
      assertEquals("WeatherObserved", properties.path("Entity Type").asText());
      assertTrue(
          properties.path("Required Attributes").isMissingNode()
              || properties.path("Required Attributes").isNull(),
          "each pipeline writes only part of the attributes");
      assertTrue(properties.path("Value Schemas").asText().contains("temperature"));
    }
  }

  @Test
  void oneNgsiLdPipelineKeepsTheRequiredAttributes() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-a");

    SagaCommandResult result =
        ngsiLdHandler()
            .handle(ngsiLdCommand("DEPLOY_PIPELINES", ngsiLdPipeline("p-a", "ADD", "ds-a")));

    assertEquals("STEP_COMPLETED", result.type());
    JsonNode properties = deployedNgsiLdProcessors(1).get("pipeline-p-a").get("properties");
    assertEquals(
        "[\"stationCode\",\"name\",\"temperature\"]",
        properties.path("Required Attributes").asText());
    assertTrue(properties.path("Value Schemas").asText().contains("temperature"));
  }

  @Test
  void anNgsiLdNodeSelectingAnUndefinedEntityTypeIsRefused() throws Exception {
    SagaCommandResult result =
        ngsiLdHandler()
            .handle(
                ngsiLdCommand(
                    "DEPLOY_PIPELINES", ngsiLdPipeline("p-a", "ADD", "ds-a", "ParkingSpot")));

    assertEquals("STEP_FAILED", result.type());
    String detail = failureDetail(result);
    assertTrue(detail.contains("selects entity type 'et-ParkingSpot'"), detail);
    verifyNoInteractions(restClient);
  }

  @Test
  void aPipelineOfAnotherEntityTypeInTheSameStorageLeavesTheRequiredAttributes() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-a", "pg-b");

    SagaCommandResult result =
        ngsiLdHandler()
            .handle(
                ngsiLdCommand(
                    "DEPLOY_PIPELINES",
                    ngsiLdPipeline("p-a", "ADD", "ds-a"),
                    ngsiLdPipeline("p-b", "ADD", "ds-b", "Device")));

    assertEquals("STEP_COMPLETED", result.type());
    JsonNode properties = deployedNgsiLdProcessors(2).get("pipeline-p-a").get("properties");
    assertEquals(
        "[\"stationCode\",\"name\",\"temperature\"]",
        properties.path("Required Attributes").asText());
  }

  @Test
  void anNgsiLdProcessorGetsTheContextsOfTheOtherEntityTypesOfTheDataset() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-a");
    String deviceElement =
        "urn:core:dataset:acme:element:device:0b6e2d4c-1a3f-4e5d-8c7b-9a0f1e2d3c4b:2.0.0";
    Map<String, Object> command =
        ngsiLdCommandMap("DEPLOY_PIPELINES", ngsiLdPipeline("p-a", "ADD", "ds-a"));
    command.put(
        "datasinks",
        List.of(
            Map.of(
                "id", "sk-weather",
                "type", "NGSI_LD",
                "configuration", Map.of("element", NGSI_ELEMENT, "entityType", "WeatherObserved")),
            Map.of(
                "id", "sk-device",
                "type", "NGSI_LD",
                "configuration", Map.of("element", deviceElement, "entityType", "Device")),
            Map.of("id", "sk-table", "type", "POSTGIS", "configuration", Map.of())));

    ngsiLdHandler().handle(SagaCommandMessage.fromMap(command));

    JsonNode properties = deployedNgsiLdProcessors(1).get("pipeline-p-a").get("properties");
    assertEquals(
        "{\"Device\":\"http://portal-backend:8080/v1/contexts/3f2b8c1e-6a4d-4e2f-9b7a-1c5d8e9f0a12/"
            + deviceElement
            + ":Device\"}",
        properties.path("Linked Contexts").asText());
  }

  /**
   * R-17: only the processor counts the retries (Max Retries). A framework retry of the
   * relationship retry would multiply the attempts (about 66 instead of 6).
   */
  @Test
  void ngsiLdProcessorHasNoFrameworkRetry() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-a");

    ngsiLdHandler().handle(ngsiLdCommand("DEPLOY_PIPELINES", ngsiLdPipeline("p-a", "ADD", "ds-a")));

    JsonNode put = deployedNgsiLdProcessors(1).get("pipeline-p-a");
    assertTrue(put.path("retriedRelationships").isArray());
    assertEquals(0, put.path("retriedRelationships").size(), "no framework retry");
  }

  @Test
  void deletingOnePipelineOfASharedNgsiLdSinkLeavesTheOtherAndRequiresAgain() throws Exception {
    when(restClient.deployFlow(any())).thenReturn("pg-a");

    SagaCommandResult result =
        ngsiLdHandler()
            .handle(
                ngsiLdCommand(
                    "UPDATE_PIPELINES",
                    ngsiLdPipeline("p-a", "UPDATE", "ds-a"),
                    deletedPipeline("p-b")));

    assertEquals("STEP_COMPLETED", result.type());
    verify(restClient).deleteFlowByName("pipeline-p-b");
    verify(restClient, times(0)).deleteFlowByName("pipeline-p-a");
    JsonNode properties = deployedNgsiLdProcessors(1).get("pipeline-p-a").get("properties");
    assertFalse(properties.path("Required Attributes").asText().isEmpty());
  }

  @SafeVarargs
  private static Map<String, Object> sinkPipeline(
      String id, String action, List<String> dataSinkIds, Map<String, Object>... sinkNodes) {
    return Map.of(
        "id",
        id,
        "action",
        action,
        "dataSinkIds",
        dataSinkIds,
        "data",
        Map.of("nodes", List.of(sinkNodes), "edges", List.of()));
  }

  private static Map<String, Object> sinkNode(String sinkRef, String entityType) {
    return sinkNode("sink-" + entityType, sinkRef, entityType);
  }

  private static Map<String, Object> sinkNode(String id, String sinkRef, String entityType) {
    return Map.of("id", id, "kind", "sink", "sinkRef", sinkRef, "entityTypeId", entityType);
  }

  @Test
  @SuppressWarnings("unchecked")
  void ngsiLdEntityTypePipelineCountCountsPipelinesByTheEntityTypeIdOfTheirSinkNodes() {
    String storage = NGSI_SINK_ID;
    String drifted = NGSI_SINK_ID.substring(0, NGSI_SINK_ID.lastIndexOf(':')) + ":1.1.0";
    Map<String, Map<String, Object>> artifacts =
        Map.of(
            storage,
            Map.of("connectionType", "ngsi_ld"),
            drifted,
            Map.of("connectionType", "ngsi_ld"),
            "table-storage",
            Map.of("connectionType", "postgis"));
    List<Map<String, Object>> pipelines =
        List.of(
            sinkPipeline("a", "ADD", List.of(storage), sinkNode(storage, "A")),
            sinkPipeline("b", "UPDATE", List.of(drifted), sinkNode(storage, "A")),
            sinkPipeline("c", "DELETE", List.of(storage), sinkNode(storage, "A")),
            sinkPipeline("d", "ADD", List.of(storage), sinkNode(storage, "B")),
            sinkPipeline("e", "ADD", List.of("table-storage"), sinkNode("table-storage", "A")),
            sinkPipeline(
                "f",
                "ADD",
                List.of(storage),
                sinkNode(storage, "A"),
                sinkNode("sink-A-2", storage, "A")),
            sinkPipeline("g", "ADD", List.of(), sinkNode(storage, "A")),
            sinkPipeline(
                "h",
                "ADD",
                List.of(storage),
                Map.of("id", "src", "kind", "source", "sinkRef", storage, "entityTypeId", "A")));

    assertEquals(3, NifiSagaHandler.ngsiLdEntityTypePipelineCount("A", pipelines, artifacts));
    assertEquals(1, NifiSagaHandler.ngsiLdEntityTypePipelineCount("B", pipelines, artifacts));
    assertEquals(0, NifiSagaHandler.ngsiLdEntityTypePipelineCount(null, pipelines, artifacts));
  }

  @Test
  void sinkPipelineCountSkipsDeletedPipelinesAndToleratesAVersionDrift() {
    String logical = NGSI_SINK_ID.substring(0, NGSI_SINK_ID.lastIndexOf(':'));
    List<Map<String, Object>> pipelines =
        List.of(
            Map.of("id", "a", "action", "ADD", "dataSinkIds", List.of(NGSI_SINK_ID)),
            Map.of("id", "b", "action", "UPDATE", "dataSinkIds", List.of(logical + ":1.1.0")),
            Map.of("id", "c", "action", "DELETE", "dataSinkIds", List.of(NGSI_SINK_ID)),
            Map.of("id", "d", "action", "ADD", "dataSinkIds", List.of("other")));

    assertEquals(2, NifiSagaHandler.sinkPipelineCount(NGSI_SINK_ID, pipelines));
  }

  @Test
  void adapterNameIsNifi() {
    assertEquals("nifi", handler.adapter());
  }
}
