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
import java.util.ArrayList;
import java.util.List;

/**
 * The {@code apisix.ngsild.*} settings of {@code NGSI_LD} named-API routes: the NGSI-LD broker
 * upstream and the bases of the {@code @context} URLs the adapter writes into the {@code
 * ngsi-ld-guard} configuration of each route (see {@link NgsiLdGuardConfig}). The settings of the
 * gateway (broker and OPA for the plugin's own calls, history switch, limits) are the plugin
 * metadata, which the deployment writes.
 *
 * <p>All settings are optional at startup, so an installation without NGSI-LD needs none of them.
 * {@link #requireRoutable()} checks the required ones when an NGSI_LD slug is routed.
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
 */
record NgsiLdGuardSettings(String brokerUrl, String apiPublicUrl, String contextInternalBase) {

  private static final String PREFIX = "apisix.ngsild.";
  private static final String BROKER_URL = PREFIX + "broker.url";
  private static final String CONTEXT_INTERNAL_BASE = PREFIX + "context.internal.base";

  /** Reads the settings; trailing slashes are removed. */
  static NgsiLdGuardSettings from(AdapterConfig config, String apiPublicUrl) {
    return new NgsiLdGuardSettings(
        url(config.getProperty(BROKER_URL)),
        url(apiPublicUrl),
        url(config.getProperty(CONTEXT_INTERNAL_BASE)));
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
    if (!missing.isEmpty()) {
      throw new IllegalStateException(
          String.join(", ", missing)
              + " must be configured to route an NGSI_LD named API to the NGSI-LD broker");
    }
  }

  private static String url(String value) {
    return value == null ? "" : value.trim().replaceAll("/+$", "");
  }
}
