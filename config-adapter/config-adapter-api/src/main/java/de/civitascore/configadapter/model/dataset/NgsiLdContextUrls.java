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

import java.util.regex.Pattern;

/**
 * The URLs of the {@code @context} documents in the context backend (contract C12, spec D11, D16).
 * The backend has one folder for each released Dataset and one document for each entity type of its
 * NGSI-LD Data storages: {@code <base>/<datasetId>/<context ID>}, with the context ID of {@link
 * NgsiLdContextId}. The same layout applies to the read listener (internal URL for the guard
 * plugin, Scorpio and NiFi) and to the write listener (config-adapter-ngsild).
 *
 * <p>Both path segments are checked before a URL is built: the Dataset ID must be a UUID, and the
 * context ID must follow the rules of {@link NgsiLdContextId}. So no value can leave the folder of
 * its Dataset.
 */
public final class NgsiLdContextUrls {

  /** A Dataset ID: a UUID in its canonical form. */
  private static final Pattern DATASET_ID =
      Pattern.compile(
          "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

  private NgsiLdContextUrls() {}

  /** Whether the value is a usable Dataset ID (a UUID) and so a folder of the context backend. */
  public static boolean isDatasetId(String value) {
    return value != null && DATASET_ID.matcher(value).matches();
  }

  /**
   * The Dataset ID, checked.
   *
   * @throws IllegalArgumentException if it is no UUID
   */
  public static String requireDatasetId(String datasetId) {
    if (!isDatasetId(datasetId)) {
      throw new IllegalArgumentException("datasetId must be a UUID");
    }
    return datasetId;
  }

  /**
   * The folder of a Dataset: {@code <base>/<datasetId>}, without a trailing slash.
   *
   * @param base the root URL of a listener; trailing slashes are removed
   * @throws IllegalArgumentException if the Dataset ID is no UUID
   */
  public static String datasetBase(String base, String datasetId) {
    return trimSlash(base) + "/" + requireDatasetId(datasetId);
  }

  /**
   * The URL of the document of one entity type: {@code <base>/<datasetId>/<element URN>:<entity
   * type>}.
   *
   * @throws IllegalArgumentException if the Dataset ID is no UUID or a part of the context ID is
   *     not valid
   */
  public static String contextUrl(
      String base, String datasetId, String element, String entityType) {
    return datasetBase(base, datasetId) + "/" + NgsiLdContextId.of(element, entityType);
  }

  /**
   * The URL of the document with a parsed context ID.
   *
   * @throws IllegalArgumentException if the Dataset ID is no UUID
   */
  public static String contextUrl(String base, String datasetId, NgsiLdContextId contextId) {
    return datasetBase(base, datasetId) + "/" + contextId.value();
  }

  private static String trimSlash(String value) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("the context base URL must not be blank");
    }
    String trimmed = value.trim();
    while (trimmed.endsWith("/")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    return trimmed;
  }
}
