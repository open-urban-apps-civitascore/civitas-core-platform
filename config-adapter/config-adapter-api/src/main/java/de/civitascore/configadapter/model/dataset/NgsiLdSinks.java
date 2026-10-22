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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The {@code NGSI_LD} entries of the saga payload's {@code datasinks}. Every entry carries {@code
 * configuration.element} (the Data structure version URN), {@code configuration.entityType}, the
 * inlined {@code dataStructure} and the finished JSON-LD document {@code context} (C13, D12), which
 * the NGSI-LD adapter writes to the context backend. The APISIX adapter builds the guard plugin
 * configuration from it, the NGSI-LD adapter the entity types of the Dataset. The allowlist of
 * notification targets is on the named API ({@link NamedApi#notificationAllowlist()}, R-49); a
 * {@code notificationAllowlist} in a sink configuration stored before R-49 is not read.
 *
 * @param sinks the {@code NGSI_LD} data sinks, in payload order
 */
public record NgsiLdSinks(List<Sink> sinks) {

  /** Data sink type of an NGSI-LD Data storage. */
  public static final String TYPE_NGSI_LD = "NGSI_LD";

  /** An NGSI-LD entity type name; also the last part of an {@link NgsiLdContextId}. */
  static final Pattern ENTITY_TYPE = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,62}$");

  /** The key that every {@code @context} document has (C13). */
  public static final String CONTEXT_KEY = "@context";

  /**
   * One {@code NGSI_LD} sink: one entity type of the Dataset.
   *
   * @param entityType the NGSI-LD entity type
   * @param element the versioned URN of the Data structure version, or null in a teardown payload
   * @param dataStructure the inlined Data structure, or null in a teardown payload
   * @param context the finished JSON-LD document with the key {@code @context} (C13), or null in a
   *     teardown payload
   */
  public record Sink(
      String entityType,
      String element,
      Map<String, Object> dataStructure,
      Map<String, Object> context) {}

  public NgsiLdSinks {
    sinks = List.copyOf(sinks);
  }

  /**
   * Parses the payload. With {@code complete}, every sink must carry {@code element}, {@code
   * dataStructure} and a {@code context} object with the key {@code @context}. An entry that
   * repeats the {@code id} of an earlier entry is the same Data storage and is read once: one
   * NGSI_LD Data storage can be the target of several Pipelines (spec E10). Several Data storages
   * can have the same entity type (spec D5); with {@code complete} they must use the same Data
   * structure version (spec D6), and they become one entry, so that the entity type is in the guard
   * configuration once. A teardown needs only the entity types.
   *
   * @throws IllegalArgumentException if the payload breaks these rules
   */
  public static NgsiLdSinks from(Map<String, Object> payload, boolean complete) {
    List<Sink> sinks = new ArrayList<>();
    Map<String, Integer> indexByEntityType = new HashMap<>();
    Set<String> sinkIds = new HashSet<>();
    for (Map<String, Object> entry : sinkEntries(payload)) {
      if (!TYPE_NGSI_LD.equals(entry.get("type"))) {
        continue;
      }
      String sinkId = sinkKey(entry.get("id"));
      if (sinkId != null && !sinkIds.add(sinkId)) {
        continue;
      }
      Map<String, Object> configuration = mapValue(entry.get("configuration"));
      String entityType = entityType(configuration);
      String element = stringValue(configuration.get("element"));
      Map<String, Object> dataStructure =
          entry.get("dataStructure") instanceof Map<?, ?>
              ? mapValue(entry.get("dataStructure"))
              : null;
      Map<String, Object> context =
          entry.get("context") instanceof Map<?, ?> ? mapValue(entry.get("context")) : null;
      if (complete) {
        requireComplete(entityType, element, dataStructure, context);
      }
      Sink sink = new Sink(entityType, element, dataStructure, context);
      Integer index = indexByEntityType.get(entityType);
      if (index == null) {
        indexByEntityType.put(entityType, sinks.size());
        sinks.add(sink);
      } else if (complete) {
        requireSameVersion(sinks.get(index), sink);
      }
    }
    return new NgsiLdSinks(sinks);
  }

  /** Two Data storages of one entity type are one entry (D5); their versions must be equal (D6). */
  private static void requireSameVersion(Sink first, Sink second) {
    if (!first.element().equals(second.element())) {
      throw new IllegalArgumentException(
          "Two NGSI_LD data sinks use the entity type '"
              + first.entityType()
              + "' with different Data structure versions; all NGSI_LD data sinks of one entity"
              + " type must use the same Data structure version");
    }
  }

  public boolean isEmpty() {
    return sinks.isEmpty();
  }

  /** The entity types, in first-seen order without duplicates. */
  public List<String> entityTypes() {
    Set<String> types = new LinkedHashSet<>();
    sinks.forEach(sink -> types.add(sink.entityType()));
    return List.copyOf(types);
  }

  private static void requireComplete(
      String entityType,
      String element,
      Map<String, Object> dataStructure,
      Map<String, Object> context) {
    if (element == null || element.isBlank()) {
      throw new IllegalArgumentException(
          "NGSI_LD data sink '" + entityType + "' is missing configuration.element");
    }
    if (dataStructure == null || dataStructure.isEmpty()) {
      throw new IllegalArgumentException(
          "NGSI_LD data sink '" + entityType + "' is missing the inlined dataStructure");
    }
    if (context == null || !context.containsKey(CONTEXT_KEY)) {
      throw new IllegalArgumentException(
          "NGSI_LD data sink '"
              + entityType
              + "' is missing the context document with the key "
              + CONTEXT_KEY);
    }
  }

  /** The identity of a Data storage entry: its logical URN, so a version drift is the same. */
  private static String sinkKey(Object id) {
    if (!(id instanceof String text) || text.isBlank()) {
      return null;
    }
    return CoreUrn.logicalUrn(text);
  }

  private static String entityType(Map<String, Object> configuration) {
    String entityType = stringValue(configuration.get("entityType"));
    if (entityType == null || !ENTITY_TYPE.matcher(entityType).matches()) {
      throw new IllegalArgumentException(
          "NGSI_LD data sink has a missing or invalid configuration.entityType (expected "
              + ENTITY_TYPE.pattern()
              + ")");
    }
    if (NgsiLdCoreTerms.isCoreTerm(entityType)) {
      // W-4: the core context comes last and would give the type its own IRI.
      throw new IllegalArgumentException(
          "NGSI_LD data sink entityType '"
              + entityType
              + "' is a term of the NGSI-LD core context and cannot be an entity type");
    }
    return entityType;
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> sinkEntries(Map<String, Object> payload) {
    Object raw = payload.get("datasinks");
    if (raw == null) {
      return List.of();
    }
    if (!(raw instanceof List<?> list)) {
      throw new IllegalArgumentException("datasinks must be a list");
    }
    List<Map<String, Object>> entries = new ArrayList<>(list.size());
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> map)) {
        throw new IllegalArgumentException("datasinks entries must be objects");
      }
      entries.add((Map<String, Object>) map);
    }
    return entries;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> mapValue(Object value) {
    return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
  }

  private static String stringValue(Object value) {
    return value instanceof String s ? s : null;
  }
}
