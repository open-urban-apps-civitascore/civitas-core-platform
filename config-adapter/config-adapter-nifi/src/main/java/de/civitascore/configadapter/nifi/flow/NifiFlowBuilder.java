/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.flow;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.nifi.flow.stage.BuildContext;
import de.civitascore.configadapter.nifi.flow.stage.Fragment;
import de.civitascore.configadapter.nifi.flow.stage.PayloadForm;
import de.civitascore.configadapter.nifi.flow.stage.Processor;
import de.civitascore.configadapter.nifi.flow.stage.SinkStage;
import de.civitascore.configadapter.nifi.flow.stage.SourceStage;
import de.civitascore.configadapter.nifi.flow.stage.StageRegistry;
import de.civitascore.configadapter.nifi.flow.stage.StageResult;
import de.civitascore.configadapter.nifi.flow.stage.StopSource;
import de.civitascore.configadapter.nifi.flow.stage.TransformStage;
import de.civitascore.configadapter.nifi.flow.stage.transform.ConvertRecordStage;
import de.civitascore.configadapter.nifi.flow.stage.transform.JsltMappingStage;
import de.civitascore.configadapter.nifi.flow.stage.transform.RecordMappingStage;
import de.civitascore.configadapter.nifi.mapping.CompiledMapping;
import de.civitascore.configadapter.nifi.mapping.CompiledTransform;
import de.civitascore.configadapter.nifi.mapping.JsltMapping;
import de.civitascore.configadapter.nifi.mapping.SinkPreRegionPlan;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Builds a NiFi 2.x flow-snapshot JSON by orchestrating the registered stages along the chain
 * source → [convert] → [transform...] → sink. All type knowledge lives in the stages; the builder
 * owns the chain order, the controller-service phase, and the snapshot envelope. Components are
 * minted exclusively from the curated fragment whitelist (never scripting), so a constrained graph
 * can never smuggle arbitrary processors in. The produced snapshot carries no secrets; sensitive
 * controller-service properties are pushed post-upload.
 */
public class NifiFlowBuilder {

  private static final String READER = "JsonTreeReader";
  private static final String WRITER = "JsonRecordSetWriter";

  private final ObjectMapper mapper = new ObjectMapper();
  private final StageRegistry registry;

  public NifiFlowBuilder(StageRegistry registry) {
    this.registry = registry;
  }

  /**
   * The resolved inputs for one flow.
   *
   * @param processGroupName the process-group name
   * @param sourceType the datasource connector type
   * @param sourceProperties non-sensitive source processor properties (e.g. Broker URI, Topic
   *     Filter)
   * @param sinkType the datasink type
   * @param sinkProperties non-sensitive sink processor properties (e.g. Table Name)
   * @param transforms the compiled on-path transform units in flow order, one per transform node
   *     (empty if the graph has no transform node)
   * @param controllerServiceProperties non-sensitive controller-service properties, keyed by
   *     friendly name
   * @param sourceCron the cron (Quartz) schedule for the source processor, or {@code null} to keep
   *     the source fragment's built-in schedule
   * @param sinkPreRegion the transform compilation's handoff to the sink's build region (today: the
   *     FROST entity plan for a mapped FROST sink), or {@code null}; the sink validates in its
   *     build half that it can consume it
   */
  public record FlowBuildSpec(
      String processGroupName,
      SourceType sourceType,
      Map<String, String> sourceProperties,
      SinkType sinkType,
      Map<String, String> sinkProperties,
      List<CompiledTransform> transforms,
      Map<String, Map<String, String>> controllerServiceProperties,
      String sourceCron,
      SinkPreRegionPlan sinkPreRegion) {
    public FlowBuildSpec {
      Objects.requireNonNull(processGroupName, "processGroupName");
      Objects.requireNonNull(sourceType, "sourceType");
      Objects.requireNonNull(sinkType, "sinkType");
      sourceProperties = Map.copyOf(Objects.requireNonNull(sourceProperties, "sourceProperties"));
      sinkProperties = Map.copyOf(Objects.requireNonNull(sinkProperties, "sinkProperties"));
      transforms = List.copyOf(Objects.requireNonNull(transforms, "transforms"));
      controllerServiceProperties =
          Map.copyOf(
              Objects.requireNonNull(controllerServiceProperties, "controllerServiceProperties"));
      // sourceCron is intentionally nullable — most flows keep the fragment's built-in schedule.
      // The pre-region plan is deliberately not validated here: only the sink knows which variant
      // it can consume, so its build half owns that check.
    }

    /**
     * Whether a record mapping is part of the chain — the signal the sink declarations key their
     * accepted input forms on ({@code acceptedInputs(mappingPresent)}).
     */
    public boolean mappingPresent() {
      return transforms.stream()
          .anyMatch(unit -> unit instanceof CompiledMapping || unit instanceof JsltMapping);
    }
  }

  /**
   * Builds the flow snapshot for the given spec.
   *
   * @param spec the resolved flow inputs
   * @return the NiFi flow-snapshot JSON
   * @throws FatalAdapterException if a source/sink combination is unsupported or a fragment is
   *     missing
   */
  public String build(FlowBuildSpec spec) throws FatalAdapterException {
    String pgId = deterministicId(spec.processGroupName());

    ObjectNode flow = mapper.createObjectNode();
    flow.put("identifier", pgId);
    flow.put("name", spec.processGroupName());
    flow.put("comments", "");
    flow.put("defaultFlowFileExpiration", "0 sec");
    flow.put("defaultBackPressureObjectThreshold", 10_000);
    flow.put("defaultBackPressureDataSizeThreshold", "1 GB");
    flow.put("flowFileConcurrency", "UNBOUNDED");
    flow.put("flowFileOutboundPolicy", "STREAM_WHEN_AVAILABLE");
    flow.put("scheduledState", "ENABLED");
    flow.put("executionEngine", "INHERITED");
    flow.put("maxConcurrentTasks", 1);
    flow.put("statelessFlowTimeout", "1 min");
    flow.put("componentType", "PROCESS_GROUP");
    ObjectNode pgPosition = flow.putObject("position");
    pgPosition.put("x", 0.0);
    pgPosition.put("y", 0.0);
    flow.putArray("processGroups");
    flow.putArray("remoteProcessGroups");
    flow.putArray("inputPorts");
    flow.putArray("outputPorts");
    flow.putArray("labels");
    flow.putArray("funnels");
    ArrayNode processors = flow.putArray("processors");
    ArrayNode controllerServices = flow.putArray("controllerServices");
    ArrayNode connections = flow.putArray("connections");

    BuildContext ctx =
        new BuildContext(mapper, pgId, spec, processors, controllerServices, connections);
    SourceStage sourceStage = registry.source(spec.sourceType());
    SinkStage<?> sinkStage = registry.sink(spec.sinkType());
    requireCompatibleSource(sourceStage, sinkStage, spec.mappingPresent());

    // Controller services first — processors reference them by id.
    addControllerServices(ctx, sourceStage, sinkStage);

    // Processor chain: source -> [convert] -> [transform...] -> sink. A mapping may need more than
    // one UpdateRecord because a single processor allows only one Replacement Value Strategy, so
    // const (literal-value) fields and record-path fields land on separate processors. The convert
    // step exists only to turn a raw (non-record) source payload into records — the MQTT source
    // emits raw bytes on 'Message'; the SQL source (QueryDatabaseTableRecord) already emits records
    // on 'success', so it is wired straight into the transform/sink with no convert. The sink stage
    // differs: PostGIS is a single terminal processor (PutDatabaseRecord), FROST is a multi-stage
    // find-or-create sub-flow.
    StageResult sourceResult = sourceStage.build(ctx);
    List<Processor> prefix = new ArrayList<>(sourceResult.chain());
    List<Processor> failureSources = new ArrayList<>(sourceResult.failureSources());
    List<StopSource> stopSources = new ArrayList<>(sourceResult.stopSources());
    for (TransformStage transform : transformsFor(sourceStage, sinkStage, spec)) {
      StageResult result = transform.build(ctx);
      prefix.addAll(result.chain());
      failureSources.addAll(result.failureSources());
      stopSources.addAll(result.stopSources());
    }
    for (int i = 0; i < prefix.size(); i++) {
      ctx.addProcessor(prefix.get(i));
      if (i > 0) {
        ctx.addChainConnection(prefix.get(i - 1), prefix.get(i));
      }
    }
    Processor tail = prefix.get(prefix.size() - 1);
    sinkStage.build(ctx, tail, failureSources);
    addStopPath(ctx, stopSources);

    ObjectNode root = mapper.createObjectNode();
    root.set("flowContents", flow);
    root.putObject("externalControllerServices");
    ObjectNode parameterContexts = root.putObject("parameterContexts");
    sourceStage
        .parameterContext(ctx)
        .ifPresent(context -> {
          flow.put("parameterContextName", context.name());
          ObjectNode parameterContext = parameterContexts.putObject(context.name());
          parameterContext.put("name", context.name());
          ArrayNode parameters = parameterContext.putArray("parameters");
          for (SourceStage.ParameterSpec parameter : context.parameters()) {
            ObjectNode declaration = parameters.addObject();
            declaration.put("name", parameter.name());
            declaration.put("description", parameter.description());
            declaration.put("sensitive", parameter.sensitive());
            declaration.put("provided", false);
          }
          parameterContext.putArray("inheritedParameterContexts");
          parameterContext.put("componentType", "PARAMETER_CONTEXT");
        });
    root.putObject("parameterProviders");
    root.put("flowEncodingVersion", "1.0");
    root.put("latest", false);
    return serialize(root);
  }

  // ─── Controller services ────────────────────────────────────────────────────

  /**
   * Adds the controller services the flow needs: the JSON reader/writer always (they are chain
   * infrastructure referenced by convert/mapping fragments), then the source stage's own services,
   * then the sink DB pool for a PostGIS sink. The order is part of the byte-stable snapshot
   * contract.
   */
  private void addControllerServices(
      BuildContext ctx, SourceStage sourceStage, SinkStage<?> sinkStage)
      throws FatalAdapterException {
    ctx.addControllerService(Fragment.JSON_TREE_READER, READER);
    ctx.addControllerService(Fragment.JSON_RECORD_SET_WRITER, WRITER);
    sourceStage.registerControllerServices(ctx);
    sinkStage.registerControllerServices(ctx);
  }

  /** Rejects a source whose emitted payload form the sink can neither consume nor convert. */
  private static void requireCompatibleSource(
      SourceStage source, SinkStage<?> sink, boolean mappingPresent) throws FatalAdapterException {
    PayloadForm offered = source.output();
    Set<PayloadForm> accepted = sink.acceptedInputs(mappingPresent);
    boolean convertible =
        accepted.contains(PayloadForm.RECORDS)
            && PayloadForm.CONVERTIBLE_TO_RECORDS.contains(offered);
    if (!accepted.contains(offered) && !convertible) {
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_TEMPLATE_ERROR, sink.inputRejectionMessage(mappingPresent));
    }
  }

  // ─── Stop path ──────────────────────────────────────────────────────────────

  /**
   * Adds the stop sink and routes every stop source to it. A flow without a stop source gets
   * neither, so its snapshot keeps its bytes.
   */
  private static void addStopPath(BuildContext ctx, List<StopSource> stopSources)
      throws FatalAdapterException {
    if (stopSources.isEmpty()) {
      return;
    }
    Processor stopSink = ctx.loadProcessor(Fragment.PIPELINE_STOP, null);
    ctx.addProcessor(stopSink);
    for (StopSource stopSource : stopSources) {
      ctx.routeStop(stopSource, stopSink);
    }
  }

  // ─── Transforms ─────────────────────────────────────────────────────────────

  /**
   * The transforms between source and sink, derived structurally. The record chain (ConvertRecord
   * when the source does not already emit records, then the mapping) runs whenever the sink
   * consumes {@link PayloadForm#RECORDS} for this flow.
   */
  private List<TransformStage> transformsFor(
      SourceStage source, SinkStage<?> sink, FlowBuildSpec spec) throws FatalAdapterException {
    boolean mapped = spec.mappingPresent();
    List<TransformStage> transforms = new ArrayList<>();
    boolean recordChain = sink.acceptedInputs(mapped).contains(PayloadForm.RECORDS);
    if (recordChain && source.output() != PayloadForm.RECORDS) {
      transforms.add(new ConvertRecordStage());
    }
    // Each kind counts its own chain positions (see CompiledTransform) — the exhaustive switch
    // makes a new transform kind a compile error here rather than a silently dropped unit.
    int mappingIndex = 0;
    for (CompiledTransform transform : spec.transforms()) {
      switch (transform) {
        case CompiledMapping mapping -> {
          transforms.add(new RecordMappingStage(mapping, mappingIndex));
          mappingIndex++;
        }
        case JsltMapping mapping -> {
          transforms.add(new JsltMappingStage(mapping, mappingIndex));
          mappingIndex++;
        }
      }
    }
    return transforms;
  }

  // ─── Helpers ────────────────────────────────────────────────────────────────

  private static String deterministicId(String seed) {
    return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString();
  }

  private String serialize(ObjectNode root) throws FatalAdapterException {
    try {
      return mapper.writeValueAsString(root);
    } catch (JsonProcessingException e) {
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_FLOW_ERROR, e, "snapshot serialization");
    }
  }
}
