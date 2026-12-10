package de.civitascore.portal.model.saga;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;

/**
 * An entry of a Data storage in the dataset saga trigger payload. The config-adapter is
 * callback-free, so the entry carries everything a write target needs.
 *
 * <p>This type lives in portal-model so it can be shared by both the portal-backend (which produces
 * the trigger) and the config-adapter (which consumes it).
 *
 * <ul>
 *   <li>{@code id} — the configuration CORE URN of the Data storage; a sink node names the same
 *       artifact. Several entries of one storage share it: one per POSTGIS table and one per
 *       NGSI_LD entity type. {@code null} for an entry that waits for its removal.
 *   <li>{@code configuration} — {@code connectionType} plus, for {@code POSTGIS}, {@code tableName}
 *       and {@code element}; for {@code NGSI_LD}, {@code entityType} and {@code element}.
 *   <li>{@code dataStructure} — the inlined model of {@code element}; {@code null} without one.
 *   <li>{@code context} — only on an {@code NGSI_LD} entry of a {@code DATASET_CREATE} or {@code
 *       DATASET_UPDATE} trigger: the finished JSON-LD {@code @context} document of the entity type,
 *       ID {@code <configuration.element>:<configuration.entityType>}.
 * </ul>
 *
 * <p>An entry that waits for its removal carries only {@code type}: a POSTGIS table with its {@code
 * tableName} in {@code configuration}, a FROST or NGSI_LD storage as one entry without {@code
 * configuration}.
 */
public record DataSinkPayload(
    String id,
    String type,
    Map<String, Object> configuration,
    Map<String, Object> dataStructure,
    @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> context) {}
