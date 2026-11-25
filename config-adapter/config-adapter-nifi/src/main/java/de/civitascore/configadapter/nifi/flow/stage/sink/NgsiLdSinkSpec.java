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

import de.civitascore.configadapter.model.dataset.CoreUrn;
import de.civitascore.configadapter.model.dataset.NgsiLdContextUrls;
import de.civitascore.configadapter.nifi.flow.SinkType;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * An NGSI-LD sink's resolved configuration: one entity type of the dataset's NGSI-LD storage. Each
 * dataset is one broker tenant.
 *
 * @param datasetId the dataset id, a UUID; the broker tenant of the processor, and the folder of
 *     the context URL (C12)
 * @param entityType the NGSI-LD entity type the sink writes
 * @param element the versioned URN of the data structure version; names the JSON-LD context
 * @param entityIdField the record field that holds the entity id
 * @param attributeTypes the NGSI-LD attribute type per attribute name, in declaration order
 * @param valueSchemas the JSON Schema of the value per attribute name, the same as the guard plugin
 *     validates API writes with; an attribute without an entry is not validated
 * @param requiredAttributes the attribute names a record must have a value for
 * @param linkedElements the element per other entity type with an NGSI-LD storage in the dataset,
 *     sorted by type; a link to one of these types gets its objectType
 * @param observedAtField the record field that gives observedAt, or null for none
 */
public record NgsiLdSinkSpec(
    String datasetId,
    String entityType,
    String element,
    String entityIdField,
    Map<String, String> attributeTypes,
    Map<String, Map<String, Object>> valueSchemas,
    List<String> requiredAttributes,
    Map<String, String> linkedElements,
    String observedAtField)
    implements SinkSpec {

  /** The entity type rule of the data storage configuration. */
  static final Pattern ENTITY_TYPE = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,62}");

  public NgsiLdSinkSpec {
    if (datasetId == null || datasetId.isBlank()) {
      throw new IllegalArgumentException(
          "NGSI_LD sink requires the saga's 'datasetId' (the broker tenant)");
    }
    // The dataset id is the broker tenant and a folder of the context URL: a UUID only.
    NgsiLdContextUrls.requireDatasetId(datasetId);
    requireEntityType(entityType, "NGSI_LD");
    // The element becomes the path of the context URL, so only a well-formed CORE URN may pass.
    if (!CoreUrn.isValid(element)) {
      throw new IllegalArgumentException(
          "NGSI_LD sink requires 'element', the versioned URN of a data structure version");
    }
    if (entityIdField == null || entityIdField.isBlank()) {
      throw new IllegalArgumentException("NGSI_LD sink requires an entity id field");
    }
    if (attributeTypes == null) {
      throw new IllegalArgumentException("NGSI_LD sink requires the attribute types");
    }
    // Map.copyOf would lose the declaration order, and the order is part of the snapshot bytes.
    attributeTypes = Collections.unmodifiableMap(new LinkedHashMap<>(attributeTypes));
    valueSchemas =
        valueSchemas == null
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(valueSchemas));
    requiredAttributes = requiredAttributes == null ? List.of() : List.copyOf(requiredAttributes);
    // Sorted, so that the property value does not change between runs (snapshot bytes).
    Map<String, String> linked =
        linkedElements == null ? new TreeMap<>() : new TreeMap<>(linkedElements);
    linked.remove(entityType);
    linkedElements = Collections.unmodifiableMap(linked);
  }

  /** Rejects an entity type outside {@code ^[A-Za-z][A-Za-z0-9_]{0,62}$}. */
  static void requireEntityType(String entityType, String sink) {
    if (entityType == null || !ENTITY_TYPE.matcher(entityType).matches()) {
      throw new IllegalArgumentException(
          sink + " sink requires 'entityType' matching " + ENTITY_TYPE.pattern());
    }
  }

  @Override
  public SinkType type() {
    return SinkType.NGSI_LD;
  }
}
