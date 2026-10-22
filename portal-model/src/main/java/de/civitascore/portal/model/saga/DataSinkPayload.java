package de.civitascore.portal.model.saga;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;

/**
 * A pipeline output sink carried in the dataset saga trigger payload, mirroring how datasources
 * ride at the dataset level. Because the pipeline {@code model} references its sink only by id, the
 * config-adapter needs these resolved fields to build the engine flow's write target without
 * calling back to the backend.
 *
 * <p>This type lives in portal-model so it can be shared by both the portal-backend (which produces
 * the trigger) and the config-adapter (which consumes it).
 *
 * <ul>
 *   <li>{@code id} — the DataSink's configuration CORE URN: the correlation key a pipeline's sink
 *       node carries as its {@code sinkRef}, so the callback-free config-adapter resolves the sink
 *       on URNs rather than GUIDs. {@code null} for a passthrough sink that stores no configuration
 *       (such a sink cannot be referenced by a pipeline node).
 *   <li>{@code configuration} — the type-specific settings stored on the {@code DataSink} entity
 *       (for {@code POSTGIS}: {@code tableName} and {@code dataStructureVersionId}; empty/absent
 *       for {@code FROST}).
 *   <li>{@code dataStructure} — the referenced data-structure version's model (a JSON Schema
 *       document) persisted directly on the {@code DataStructureVersion}, carried as a JSON object.
 *       {@code null} only when the sink references no data-structure version (e.g. FROST sinks). If
 *       a version <em>is</em> referenced but carries no model, the saga publish fails rather than
 *       emitting a null value here.
 *   <li>{@code context} — only on an {@code NGSI_LD} sink of a {@code DATASET_CREATE} or {@code
 *       DATASET_UPDATE} trigger: the finished JSON-LD {@code @context} document of the sink's
 *       entity type, ID {@code <configuration.element>:<configuration.entityType>}. The NGSI-LD
 *       config adapter writes it to the context backend. Absent from the JSON on every other sink.
 * </ul>
 *
 * <p>A sink that waits for removal of its storage carries only {@code type} and, for {@code
 * POSTGIS}, the {@code tableName} in {@code configuration}.
 */
public record DataSinkPayload(
    String id,
    String type,
    Map<String, Object> configuration,
    Map<String, Object> dataStructure,
    @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> context) {}
