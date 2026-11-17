/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.flow.stage.sink;

import static de.civitascore.configadapter.nifi.flow.stage.BuildContext.removeAutoTerminated;
import static de.civitascore.configadapter.nifi.flow.stage.BuildContext.setProp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationFeature;
import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.model.dataset.DataStructureSchema;
import de.civitascore.configadapter.model.dataset.NgsiLdContextId;
import de.civitascore.configadapter.model.dataset.NgsiLdContextUrls;
import de.civitascore.configadapter.model.dataset.NgsiLdSchema;
import de.civitascore.configadapter.model.dataset.NgsiLdValueSchemas;
import de.civitascore.configadapter.model.dataset.UnresolvableDataStructureException;
import de.civitascore.configadapter.nifi.flow.NgsiLdPlatformConfig;
import de.civitascore.configadapter.nifi.flow.SinkResolutionContext;
import de.civitascore.configadapter.nifi.flow.SinkType;
import de.civitascore.configadapter.nifi.flow.stage.BuildContext;
import de.civitascore.configadapter.nifi.flow.stage.Fragment;
import de.civitascore.configadapter.nifi.flow.stage.MappingSupport;
import de.civitascore.configadapter.nifi.flow.stage.PayloadForm;
import de.civitascore.configadapter.nifi.flow.stage.PlanContext;
import de.civitascore.configadapter.nifi.flow.stage.Processor;
import de.civitascore.configadapter.nifi.flow.stage.SinkStage;
import de.civitascore.configadapter.nifi.mapping.GeometryEncoding;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * NGSI-LD sink: {@code PutNgsiLdEntity} upserts one entity type into the broker tenant of the
 * dataset ({@code Dataset ID} property). Like FROST it reads one JSON object per FlowFile, so the
 * record array of the writer is split in front of it; a record mapping writes the entity's record
 * shape directly.
 */
public final class NgsiLdSinkStage implements SinkStage<NgsiLdSinkSpec> {

  static final String BROKER_URL = "Broker URL";
  static final String DATASET_ID = "Dataset ID";
  static final String ENTITY_TYPE = "Entity Type";
  static final String ENTITY_ID_FIELD = "Entity Id Field";
  static final String CONTEXT_URL = "Context URL";
  static final String LINKED_CONTEXTS = "Linked Contexts";
  static final String ATTRIBUTE_TYPES = "Attribute Types";
  static final String VALUE_SCHEMAS = "Value Schemas";
  static final String REQUIRED_ATTRIBUTES = "Required Attributes";
  static final String RECORDS_PER_REQUEST = "Records per Request";
  static final String OBSERVED_AT_FIELD = "Observed At Field";

  /** The attribute that gives the time of observation (Smart Data Models convention). */
  static final String DATE_OBSERVED = "dateObserved";

  /** The processor properties the bind half fills, all required by the processor. */
  private static final List<String> REQUIRED_PROPERTIES =
      List.of(BROKER_URL, DATASET_ID, ENTITY_TYPE, ENTITY_ID_FIELD, CONTEXT_URL, ATTRIBUTE_TYPES);

  /** Friendly name of the web client service the processor sends its requests with. */
  static final String NGSI_LD_WEB_CLIENT = "NgsiLdWebClient";

  /** The processor relationships that must not drop a record: both route to the error sink. */
  private static final String DEFAULT_RECORDS_PER_REQUEST = "50";

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /**
   * Sorts the keys of the value schemas: nested schemas can be maps without a stable order, and the
   * property value must not change between runs (it is part of the deployment snapshot).
   */
  private static final ObjectWriter SORTED =
      MAPPER.writer().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);

  private final NgsiLdPlatformConfig platform;

  public NgsiLdSinkStage(NgsiLdPlatformConfig platform) {
    this.platform = platform;
  }

  @Override
  public SinkType type() {
    return SinkType.NGSI_LD;
  }

  @Override
  public Class<NgsiLdSinkSpec> specType() {
    return NgsiLdSinkSpec.class;
  }

  @Override
  public Set<PayloadForm> acceptedInputs(boolean mappedUpstream) {
    // Records in both modes, like FROST: the split hands the processor one JSON object per record,
    // so a raw source payload is converted into records first.
    return Set.of(PayloadForm.RECORDS);
  }

  @Override
  public GeometryEncoding geometryEncoding() {
    // A GeoProperty value is a GeoJSON object; the processor parses a string value as JSON.
    return GeometryEncoding.GEOJSON;
  }

  @Override
  public MappingSupport mappingSupport() {
    return MappingSupport.RECORD_PATH;
  }

  @Override
  @SuppressWarnings("unchecked")
  public NgsiLdSinkSpec parseSpec(Map<String, Object> datasink, SinkResolutionContext ctx)
      throws FatalAdapterException {
    Map<String, Object> configuration =
        datasink.get("configuration") instanceof Map<?, ?> config
            ? (Map<String, Object>) config
            : Map.of();
    if (!(datasink.get("dataStructure") instanceof Map<?, ?> structure)) {
      // Without the structure there are no attribute types, and the processor would refuse every
      // attribute of every record.
      throw new FatalAdapterException(
          AdapterErrorCode.INVALID_PAYLOAD,
          "NGSI_LD sink requires the inlined 'dataStructure' of its element; re-publish the"
              + " dataset");
    }
    Map<String, Object> schema = (Map<String, Object>) structure;
    try {
      // The same value schemas as the guard plugin, so both write paths accept the same values.
      NgsiLdValueSchemas.EntityTypeSchemas schemas = NgsiLdValueSchemas.of(schema);
      return new NgsiLdSinkSpec(
          ctx.datasetId(),
          asString(configuration.get("entityType")),
          asString(configuration.get("element")),
          NgsiLdSchema.idField(schema),
          schemas.attributes(),
          schemas.valueSchemas(),
          // Several pipelines into one NGSI_LD sink (spec E10), or into several NGSI_LD sinks of
          // one entity type (spec D5): each writes only part of the attributes and the upsert
          // (options=update) merges them, so no pipeline can require all of them. A single
          // pipeline must deliver the required attributes itself.
          ctx.sharedSink() ? List.of() : schemas.required(),
          ctx.ngsiLdElements(),
          observedAtField(schema));
    } catch (UnresolvableDataStructureException e) {
      throw new FatalAdapterException(
          AdapterErrorCode.UNRESOLVABLE_DATA_STRUCTURE, e, e.getMessage());
    } catch (IllegalArgumentException e) {
      throw new FatalAdapterException(AdapterErrorCode.INVALID_PAYLOAD, e, e.getMessage());
    }
  }

  @Override
  public void bind(NgsiLdSinkSpec spec, PlanContext out) throws FatalAdapterException {
    String brokerUrl = platform == null ? null : platform.brokerUrl();
    if (brokerUrl == null || brokerUrl.isBlank()) {
      // The NGSI-LD feature is off in this installation; the deploy command of the Dataset fails.
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_TEMPLATE_ERROR,
          "NGSI_LD sink requires the NGSI-LD broker URL (nifi.ngsild.broker.url) to be configured");
    }
    String contextBase = platform.contextBase();
    if (contextBase == null || contextBase.isBlank()) {
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_TEMPLATE_ERROR,
          "NGSI_LD sink requires the internal JSON-LD context base URL"
              + " (nifi.ngsild.context.internal.base) to be configured");
    }
    out.putSinkProperty(BROKER_URL, brokerUrl);
    out.putSinkProperty(DATASET_ID, spec.datasetId());
    out.putSinkProperty(ENTITY_TYPE, spec.entityType());
    out.putSinkProperty(ENTITY_ID_FIELD, spec.entityIdField());
    out.putSinkProperty(
        CONTEXT_URL, contextUrl(contextBase, spec.datasetId(), spec.element(), spec.entityType()));
    if (!spec.linkedElements().isEmpty()) {
      Map<String, String> linked = new LinkedHashMap<>();
      for (Map.Entry<String, String> type : spec.linkedElements().entrySet()) {
        linked.put(
            type.getKey(),
            contextUrl(contextBase, spec.datasetId(), type.getValue(), type.getKey()));
      }
      out.putSinkProperty(LINKED_CONTEXTS, toJson(MAPPER.writer(), linked));
    }
    out.putSinkProperty(ATTRIBUTE_TYPES, toJson(MAPPER.writer(), spec.attributeTypes()));
    if (!spec.valueSchemas().isEmpty()) {
      out.putSinkProperty(VALUE_SCHEMAS, toJson(SORTED, spec.valueSchemas()));
    }
    if (!spec.requiredAttributes().isEmpty()) {
      out.putSinkProperty(REQUIRED_ATTRIBUTES, toJson(MAPPER.writer(), spec.requiredAttributes()));
    }
    if (spec.observedAtField() != null) {
      out.putSinkProperty(OBSERVED_AT_FIELD, spec.observedAtField());
    }
    out.putSinkProperty(RECORDS_PER_REQUEST, DEFAULT_RECORDS_PER_REQUEST);
  }

  /**
   * {@value #DATE_OBSERVED} when the Data structure defines it as a string with format date-time,
   * else null: any other date-time attribute would make the time of observation ambiguous.
   */
  private static String observedAtField(Map<String, Object> schema) {
    Object spec = DataStructureSchema.resolveDefinition(schema).properties().get(DATE_OBSERVED);
    return spec instanceof Map<?, ?> property
            && "string".equals(property.get("type"))
            && "date-time".equals(property.get("format"))
        ? DATE_OBSERVED
        : null;
  }

  /**
   * The internal context URL of the entity type on the read listener of the context backend (C12,
   * D16): the base, the dataset folder and the {@link NgsiLdContextId} of the element and the
   * entity type.
   */
  static String contextUrl(String contextBase, String datasetId, String element, String entityType)
      throws FatalAdapterException {
    try {
      return NgsiLdContextUrls.contextUrl(contextBase, datasetId, element, entityType);
    } catch (IllegalArgumentException e) {
      throw new FatalAdapterException(AdapterErrorCode.INVALID_PAYLOAD, e, e.getMessage());
    }
  }

  private static String toJson(ObjectWriter writer, Object value) throws FatalAdapterException {
    try {
      return writer.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_TEMPLATE_ERROR, e, "NGSI_LD sink property serialization");
    }
  }

  /** Registers the web client service the processor sends its batch requests with. */
  @Override
  public void registerControllerServices(BuildContext ctx) throws FatalAdapterException {
    ctx.addControllerService(Fragment.WEB_CLIENT_SERVICE, NGSI_LD_WEB_CLIENT);
  }

  /**
   * Splits the record array into single records and writes them with {@code PutNgsiLdEntity}. Every
   * failure relationship routes to the shared error sink — the split, the upstream convert and
   * mapping, and the processor's own {@code failure}. Its {@code retry} (broker not reachable)
   * loops back to the processor, penalized; after the processor's {@code Max Retries} (default 5)
   * the record goes to {@code failure} and so to the error sink.
   */
  @Override
  public void build(
      BuildContext ctx, Processor upstreamTail, List<Processor> upstreamFailureSources)
      throws FatalAdapterException {
    if (ctx.spec().sinkPreRegion() != null) {
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_TEMPLATE_ERROR, "NGSI_LD sink cannot consume a pre-region plan");
    }
    for (String key : REQUIRED_PROPERTIES) {
      String value = ctx.spec().sinkProperties().get(key);
      if (value == null || value.isBlank()) {
        throw new FatalAdapterException(
            AdapterErrorCode.NIFI_TEMPLATE_ERROR,
            "NGSI_LD sink requires the '" + key + "' property");
      }
    }
    Processor errorSink =
        ctx.addErrorSink("reason=${ngsild.error.message} file=${uuid}", upstreamFailureSources);

    Processor split = ctx.loadProcessor(Fragment.SPLIT_JSON, "split", "ngsiLdRecordSplit");
    setProp(split, "JsonPath Expression", "$[*]");
    ctx.addProcessor(split);
    ctx.addChainConnection(upstreamTail, split);
    ctx.routeFailure(split, errorSink);

    Processor put = ctx.loadProcessor(Fragment.PUT_NGSI_LD_ENTITY, null);
    ctx.spec().sinkProperties().forEach((key, value) -> setProp(put, key, value));
    ctx.setControllerServiceProp(put, "Web Client Service Provider", NGSI_LD_WEB_CLIENT);
    ctx.addProcessor(put);
    ctx.addChainConnection(split, put);
    removeAutoTerminated(put, "failure");
    ctx.addConnection(put, errorSink, "failure");
    removeAutoTerminated(put, "retry");
    ctx.addConnection(put, put, "retry");
  }

  private static String asString(Object value) {
    return value instanceof String text ? text : null;
  }
}
