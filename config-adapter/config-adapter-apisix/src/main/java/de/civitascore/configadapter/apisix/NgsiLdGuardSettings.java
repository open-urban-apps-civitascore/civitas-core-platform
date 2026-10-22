/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.apisix;

import de.civitascore.configadapter.configuration.AdapterConfig;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * The {@code apisix.ngsild.*} settings of {@code NGSI_LD} named-API routes: the NGSI-LD broker
 * upstream and the values the adapter writes into the {@code ngsi-ld-guard} plugin configuration of
 * each route (see {@link NgsiLdGuardConfig}).
 *
 * <p>All settings are optional at startup, so an installation without NGSI-LD needs none of them.
 * {@link #requireRoutable()} checks the required ones when an NGSI_LD slug is routed. The defaults
 * are the secure ones: history off, anonymous subscriptions live at most one hour and at most 100
 * exist for each Dataset, {@code joinLevel} at most 1, notification target hosts are resolved and
 * private addresses rejected.
 *
 * @param brokerUrl NGSI-LD broker (Scorpio) base URL, upstream of NGSI_LD routes ({@code
 *     apisix.ngsild.broker.url}, required for routing)
 * @param apiPublicUrl public base URL of the API ({@code apisix.api.public.url}, without trailing
 *     slash). The public {@code @context} URLs of a Dataset start with {@code <apiPublicUrl>
 *     /v1/datasets/<datasetId>}
 * @param contextInternalBase root URL of the read listener of the context backend, where the broker
 *     resolves the {@code @context} documents ({@code apisix.ngsild.context.internal.base},
 *     required for routing, D11, C12). The documents of a Dataset are in the folder {@code
 *     <contextInternalBase>/<datasetId>}; the listener is reachable only inside the cluster
 * @param historyEnabled whether the broker records the history ({@code
 *     apisix.ngsild.history.enabled}, default true, D-e)
 * @param anonymousMaxLifetime maximum lifetime of an anonymous subscription ({@code
 *     apisix.ngsild.anonymous-max-lifetime}, ISO-8601, default {@code PT1H})
 * @param maxJoinLevel maximum {@code joinLevel} of a query ({@code apisix.ngsild.max-join-level},
 *     default 1)
 * @param opaUrl OPA base URL for the decisions of the plugin ({@code apisix.ngsild.opa.url},
 *     required for routing). OPA decides the rules of the plugin (D10, contract C11)
 * @param opaPolicy OPA policy path of these decisions ({@code apisix.ngsild.opa.policy}, default
 *     {@code civitas/ngsild/decision})
 * @param resolveTargets whether the plugin resolves the host of a notification target and rejects
 *     private, cluster-internal and reserved addresses ({@code apisix.ngsild.resolve-targets},
 *     default true; false only in a local dev environment)
 */
record NgsiLdGuardSettings(
    String brokerUrl,
    String apiPublicUrl,
    String contextInternalBase,
    boolean historyEnabled,
    Duration anonymousMaxLifetime,
    int maxJoinLevel,
    String opaUrl,
    String opaPolicy,
    boolean resolveTargets) {

  /** The NGSI-LD core context that clients may send next to the contexts of the Dataset. */
  static final String CORE_CONTEXT =
      "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld";

  /** Request body limit of the plugin (1 MiB). */
  static final int MAX_BODY_BYTES = 1_048_576;

  /** Maximum number of entities in one batch operation. */
  static final int MAX_BATCH_ENTITIES = 1000;

  static final String OPA_POLICY_DEFAULT = "civitas/ngsild/decision";
  static final Duration ANONYMOUS_MAX_LIFETIME_DEFAULT = Duration.ofHours(1);
  static final int MAX_JOIN_LEVEL_DEFAULT = 1;

  private static final String PREFIX = "apisix.ngsild.";
  private static final String BROKER_URL = PREFIX + "broker.url";
  private static final String CONTEXT_INTERNAL_BASE = PREFIX + "context.internal.base";
  private static final String OPA_URL = PREFIX + "opa.url";

  /**
   * Reads the settings. Blank optional values take their default.
   *
   * @throws IllegalArgumentException if a value is set but not valid
   */
  static NgsiLdGuardSettings from(AdapterConfig config, String apiPublicUrl) {
    return new NgsiLdGuardSettings(
        url(config.getProperty(BROKER_URL)),
        url(apiPublicUrl),
        url(config.getProperty(CONTEXT_INTERNAL_BASE)),
        historyEnabled(trimmed(config.getProperty(PREFIX + "history.enabled"))),
        lifetime(trimmed(config.getProperty(PREFIX + "anonymous-max-lifetime"))),
        joinLevel(trimmed(config.getProperty(PREFIX + "max-join-level"))),
        url(config.getProperty(OPA_URL)),
        orDefault(trimmed(config.getProperty(PREFIX + "opa.policy")), OPA_POLICY_DEFAULT),
        resolveTargets(trimmed(config.getProperty(PREFIX + "resolve-targets"))));
  }

  /**
   * Checks the settings an NGSI_LD route needs.
   *
   * @throws IllegalStateException naming every blank required setting
   */
  void requireRoutable() {
    List<String> missing = new ArrayList<>();
    if (brokerUrl.isEmpty()) {
      missing.add(BROKER_URL);
    }
    if (contextInternalBase.isEmpty()) {
      missing.add(CONTEXT_INTERNAL_BASE);
    }
    if (opaUrl.isEmpty()) {
      missing.add(OPA_URL);
    }
    if (!missing.isEmpty()) {
      throw new IllegalStateException(
          String.join(", ", missing)
              + " must be configured to route an NGSI_LD named API to the NGSI-LD broker");
    }
  }

  private static Duration lifetime(String value) {
    if (value.isEmpty()) {
      return ANONYMOUS_MAX_LIFETIME_DEFAULT;
    }
    Duration duration;
    try {
      duration = Duration.parse(value);
    } catch (DateTimeParseException e) {
      throw new IllegalArgumentException(
          PREFIX + "anonymous-max-lifetime must be an ISO-8601 duration, e.g. PT1H", e);
    }
    if (duration.isNegative() || duration.isZero()) {
      throw new IllegalArgumentException(PREFIX + "anonymous-max-lifetime must be positive");
    }
    return duration;
  }

  private static int joinLevel(String value) {
    if (value.isEmpty()) {
      return MAX_JOIN_LEVEL_DEFAULT;
    }
    try {
      int level = Integer.parseInt(value);
      if (level < 0) {
        throw new IllegalArgumentException(PREFIX + "max-join-level must not be negative");
      }
      return level;
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException(PREFIX + "max-join-level must be an integer", e);
    }
  }

  /** Blank → true (the secure default); only {@code true} or {@code false} are accepted. */
  /** D-e (R-42): the history is on unless the value is {@code false}. */
  private static boolean historyEnabled(String value) {
    if (value.isEmpty()) {
      return true;
    }
    boolean enabled = Boolean.parseBoolean(value);
    if (!enabled && !Boolean.FALSE.toString().equalsIgnoreCase(value)) {
      throw new IllegalArgumentException(PREFIX + "history.enabled must be true or false");
    }
    return enabled;
  }

  private static boolean resolveTargets(String value) {
    if (value.isEmpty()) {
      return true;
    }
    boolean resolve = Boolean.parseBoolean(value);
    if (!resolve && !Boolean.FALSE.toString().equalsIgnoreCase(value)) {
      throw new IllegalArgumentException(PREFIX + "resolve-targets must be true or false");
    }
    return resolve;
  }

  private static String url(String value) {
    return trimmed(value).replaceAll("/+$", "");
  }

  private static String trimmed(String value) {
    return value == null ? "" : value.trim();
  }

  private static String orDefault(String value, String fallback) {
    return value.isEmpty() ? fallback : value;
  }
}
