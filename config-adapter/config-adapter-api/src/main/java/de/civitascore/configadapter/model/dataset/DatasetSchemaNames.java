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

  private DatasetSchemaNames() {}

  /**
   * The static name of the dataset in a saga payload.
   *
   * @return the static name, or {@code null} when the payload has none
   */
  public static String fromPayload(Map<String, Object> payload) {
    if (payload != null && payload.get(PAYLOAD_KEY) instanceof String stored && !stored.isBlank()) {
      return stored;
    }
    return null;
  }
}
