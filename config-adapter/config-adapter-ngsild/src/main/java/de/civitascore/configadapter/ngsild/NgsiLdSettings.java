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
import java.time.Duration;
import java.time.format.DateTimeParseException;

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
 *     true, D-e); when true, a temporal API that answers 400 is an error and not "history off"
 * @param contextInternalBase root URL of the read listener of the context backend, the base of the
 *     {@code @context} documents that Scorpio resolves ({@code ngsild.context.internal.base};
 *     without it the value of {@code apisix.ngsild.context.internal.base}, so that the two values
 *     cannot differ, T-4); a PATCH of a subscription sends the internal URL of its context, {@code
 *     <base>/<datasetId>/<context ID>}, because Scorpio replaces the stored context on each PATCH
 *     (Q23, D16)
 * @param contextStore the write listener of the context backend (C12, D11)
 * @param contextReconcileGrace how long RECONCILE keeps the folder of a Dataset that is not
 *     released, counted from the modification time of the folder ({@code
 *     ngsild.context.reconcile.grace}, env {@code NGSILD_CONTEXT_RECONCILE_GRACE}, ISO-8601,
 *     default {@code PT5M}, D17); covers a short lag of the authz-repository behind the release
 *     saga
 */
record NgsiLdSettings(
    String scorpioUrl,
    String userContextUrl,
    String datasetStateUrl,
    boolean historyEnabled,
    String contextInternalBase,
    ContextStore contextStore,
    Duration contextReconcileGrace) {

  static final String SCORPIO_URL = "ngsild.scorpio.url";

  private static final String PREFIX = "ngsild.";
  private static final String CONTEXT_INTERNAL_BASE = "context.internal.base";
  private static final String CONTEXT_RECONCILE_GRACE = "context.reconcile.grace";

  /** Default of {@code ngsild.context.reconcile.grace} (D17). */
  static final Duration CONTEXT_RECONCILE_GRACE_DEFAULT = Duration.ofMinutes(5);

  /**
   * The write listener of the context backend (NGINX WebDAV with Basic Auth). All three values are
   * required; there are no default credentials.
   *
   * @param url root URL ({@code ngsild.context.store.url}, env {@code NGSILD_CONTEXT_STORE_URL})
   * @param username Basic Auth user ({@code ngsild.context.store.username})
   * @param password Basic Auth password ({@code ngsild.context.store.password}); never logged
   */
  record ContextStore(String url, String username, String password) {

    /** Without the password, so that a log of the settings cannot leak it. */
    @Override
    public String toString() {
      return "ContextStore[url=" + url + ", username=" + username + ", password=***]";
    }
  }

  /**
   * Reads and checks the properties.
   *
   * @throws AdapterDisabledException if {@code ngsild.scorpio.url} is blank (feature off)
   * @throws IllegalStateException if another required property is missing or a value is invalid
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
        historyEnabled(trim(config.getProperty(PREFIX + "history.enabled"))),
        trimSlash(contextInternalBase(config)),
        new ContextStore(
            trimSlash(require(config, "context.store.url")),
            require(config, "context.store.username").trim(),
            // A password is used as it is: spaces can be part of it.
            require(config, "context.store.password")),
        contextReconcileGrace(trim(config.getProperty(PREFIX + CONTEXT_RECONCILE_GRACE))));
  }

  /** D17: an ISO-8601 duration, not negative; without a value {@code PT5M}. */
  private static Duration contextReconcileGrace(String value) {
    if (value == null || value.isEmpty()) {
      return CONTEXT_RECONCILE_GRACE_DEFAULT;
    }
    Duration grace;
    try {
      grace = Duration.parse(value);
    } catch (DateTimeParseException e) {
      throw new IllegalStateException(
          PREFIX + CONTEXT_RECONCILE_GRACE + " must be an ISO-8601 duration, e.g. PT5M", e);
    }
    if (grace.isNegative()) {
      throw new IllegalStateException(PREFIX + CONTEXT_RECONCILE_GRACE + " must not be negative");
    }
    return grace;
  }

  /** The own internal context base, else the one of the NGSI_LD routes (T-4). */
  private static String contextInternalBase(AdapterConfig config) {
    String own = config.getProperty(PREFIX + CONTEXT_INTERNAL_BASE);
    if (own != null && !own.isBlank()) {
      return own;
    }
    String routes = config.getProperty("apisix." + PREFIX + CONTEXT_INTERNAL_BASE);
    if (routes != null && !routes.isBlank()) {
      return routes;
    }
    throw new IllegalStateException(
        "Required ngsild property missing: "
            + PREFIX
            + CONTEXT_INTERNAL_BASE
            + " (or apisix."
            + PREFIX
            + CONTEXT_INTERNAL_BASE
            + ")");
  }

  /** D-e (R-42): the history is on unless the value is {@code false}. */
  private static boolean historyEnabled(String value) {
    return value == null || value.isEmpty() || Boolean.parseBoolean(value);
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
