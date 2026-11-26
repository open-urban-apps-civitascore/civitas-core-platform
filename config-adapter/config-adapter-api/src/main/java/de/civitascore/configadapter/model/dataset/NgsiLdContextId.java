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

import java.util.Optional;

/**
 * The ID of the JSON-LD {@code @context} of one NGSI-LD entity type: {@code <element URN>:<entity
 * type>}. The element URN is the versioned CORE URN of the Data structure version.
 *
 * <p>The context holds an explicit term for the entity type and for each attribute of the Data
 * structure. The NGSI-LD core context comes last and sets its own {@code @vocab}, so a context
 * without the entity type term would expand the type into the NGSI-LD default namespace (V-2).
 *
 * <p>The ID is one path segment. It is not ambiguous: the URN ends with a version of digits and
 * dots, and an entity type starts with a letter and has no colon.
 *
 * @param element the versioned CORE URN of the Data structure version
 * @param entityType the NGSI-LD entity type
 */
public record NgsiLdContextId(String element, String entityType) {

  /**
   * @throws IllegalArgumentException if the element is no valid versioned CORE URN or the entity
   *     type does not match the entity type pattern (W-5)
   */
  public NgsiLdContextId {
    if (!CoreUrn.isValid(element)
        || entityType == null
        || !NgsiLdSinks.ENTITY_TYPE.matcher(entityType).matches()) {
      throw new IllegalArgumentException(
          "an NGSI-LD context ID needs a valid element URN and a valid entity type");
    }
  }

  /** The ID as one string. */
  public String value() {
    return element + ":" + entityType;
  }

  /**
   * The ID of the context of an entity type.
   *
   * @throws IllegalArgumentException if a part is not valid
   */
  public static String of(String element, String entityType) {
    return new NgsiLdContextId(element, entityType).value();
  }

  /**
   * Parses an ID.
   *
   * @return the parts, or empty when the value is no valid element URN, a colon and a valid entity
   *     type
   */
  public static Optional<NgsiLdContextId> parse(String value) {
    if (value == null) {
      return Optional.empty();
    }
    int colon = value.lastIndexOf(':');
    if (colon < 0) {
      return Optional.empty();
    }
    String element = value.substring(0, colon);
    String entityType = value.substring(colon + 1);
    if (!CoreUrn.isValid(element) || !NgsiLdSinks.ENTITY_TYPE.matcher(entityType).matches()) {
      return Optional.empty();
    }
    return Optional.of(new NgsiLdContextId(element, entityType));
  }
}
