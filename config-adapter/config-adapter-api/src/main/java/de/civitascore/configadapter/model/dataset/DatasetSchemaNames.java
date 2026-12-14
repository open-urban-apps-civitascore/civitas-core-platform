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

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Reads the static name of a dataset from a saga payload. The static name is the name of the
 * dataset's readable SQL schema (PostGIS views, FROST dataset schema, Trino and Superset).
 *
 * <p>Only CORE generates the name ({@code de.civitascore.portal.model.dataset.DatasetSchemaNames}
 * in portal-model) and stores it on the dataset. The adapters never derive it, so all components
 * use the same name, also after a rename of the dataset.
 */
public final class DatasetSchemaNames {

  /** Saga payload key of the static name. */
  public static final String PAYLOAD_KEY = "staticName";

  /** Same pattern and length as {@code staticName} in {@code dataset.schema.json}. */
  private static final Pattern STATIC_NAME_PATTERN =
      Pattern.compile("^[a-z][a-z0-9_]*_[0-9a-f]{8}$");

  private static final int STATIC_NAME_MAX_LENGTH = 63;

  private DatasetSchemaNames() {}

  /**
   * The static name of the dataset in a saga payload. The adapters put the name into SQL, so a name
   * that CORE cannot generate is rejected.
   *
   * @return the static name, or {@code null} when the payload has none
   * @throws IllegalArgumentException when the name does not match the dataset schema
   */
  public static String fromPayload(Map<String, Object> payload) {
    if (payload != null && payload.get(PAYLOAD_KEY) instanceof String stored && !stored.isBlank()) {
      if (stored.length() > STATIC_NAME_MAX_LENGTH
          || !STATIC_NAME_PATTERN.matcher(stored).matches()) {
        throw new IllegalArgumentException(PAYLOAD_KEY + " is not a valid dataset schema name");
      }
      return stored;
    }
    return null;
  }
}
