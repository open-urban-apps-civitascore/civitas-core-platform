/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.ngsild;

import de.civitascore.configadapter.adapter.AdapterDisabledException;
import de.civitascore.configadapter.configuration.AdapterConfig;

/**
 * The {@code ngsild.*} properties. A blank {@code ngsild.scorpio.url} switches the NGSI-LD
 * integration off: {@link #from(AdapterConfig)} throws {@link AdapterDisabledException}, so the
 * application does not register the handler (INFO log, no error), the create saga of a dataset that
 * needs it fails, unrelease and delete skip their NGSI-LD step with a warning (AC-45), and the
 * reconcile timer is not deployed.
 *
 * @param scorpioUrl Scorpio base URL ({@code ngsild.scorpio.url})
 * @param userContextUrl user context endpoint of the authz-repository, the source OPA reads the
 *     Permissions of a user from ({@code ngsild.authz.user-context.url}); the user ID is appended
 * @param datasetStateUrl dataset attributes endpoint of the authz-repository, the source OPA reads
 *     the open data flag and the Data pool from ({@code ngsild.portal.dataset-state.url}); the
 *     dataset ID is appended
 * @param historyEnabled whether Scorpio keeps the history ({@code ngsild.history.enabled}, default
 *     false); when true, a temporal API that answers 400 is an error and not "history off"
 * @param contextInternalBase base URL of the {@code @context} documents that Scorpio resolves
 *     ({@code ngsild.context.internal.base}, the same value as {@code
 *     apisix.ngsild.context.internal.base}); a PATCH of a subscription sends the internal URL of
 *     its context, because Scorpio replaces the stored context on each PATCH (Q23)
 */
record NgsiLdSettings(
    String scorpioUrl,
    String userContextUrl,
    String datasetStateUrl,
    boolean historyEnabled,
    String contextInternalBase) {

  static final String SCORPIO_URL = "ngsild.scorpio.url";

  private static final String PREFIX = "ngsild.";

  /**
   * Reads and checks the properties.
   *
   * @throws AdapterDisabledException if {@code ngsild.scorpio.url} is blank (feature off)
   * @throws IllegalStateException if another required property is missing
   */
  static NgsiLdSettings from(AdapterConfig config) {
    String scorpioUrl = config.getProperty(SCORPIO_URL);
    if (scorpioUrl == null || scorpioUrl.isBlank()) {
      throw new AdapterDisabledException(
          "NGSI-LD integration is off: " + SCORPIO_URL + " is not set");
    }
    return new NgsiLdSettings(
        trimSlash(scorpioUrl),
        trimSlash(require(config, "authz.user-context.url")),
        trimSlash(require(config, "portal.dataset-state.url")),
        Boolean.parseBoolean(trim(config.getProperty(PREFIX + "history.enabled"))),
        trimSlash(require(config, "context.internal.base")));
  }

  private static String require(AdapterConfig config, String key) {
    String value = config.getProperty(PREFIX + key);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException("Required ngsild property missing: " + PREFIX + key);
    }
    return value;
  }

  private static String trim(String value) {
    return value == null ? null : value.trim();
  }

  private static String trimSlash(String value) {
    String trimmed = value.trim();
    while (trimmed.endsWith("/")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    return trimmed;
  }
}
