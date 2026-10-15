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

import de.civitascore.configadapter.model.dataset.NgsiLdIds;
import de.civitascore.configadapter.model.dataset.NgsiLdSinks;
import de.civitascore.configadapter.model.dataset.NgsiLdValueSchemas;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the configuration of the {@code ngsi-ld-guard} APISIX plugin on an {@link
 * RouteUpstreamKind#NGSI_LD} route (contract C3). The plugin enforces the boundary of the Dataset
 * and validates writes against the Data structures; it reads only this configuration.
 *
 * <p>Per entity type it holds the public {@code @context} URL, the NGSI-LD attribute types, the
 * JSON Schema of each attribute value and the required attributes ({@link NgsiLdValueSchemas}). The
 * values come from the {@code NGSI_LD} data sinks of the saga payload and from {@link
 * NgsiLdGuardSettings}.
 */
final class NgsiLdGuardConfig {

  /** Name of the plugin in the route's {@code plugins}. */
  static final String PLUGIN_NAME = "ngsi-ld-guard";

  /**
   * NGSI-LD tenant header. A client must not select a broker tenant: all Datasets share the default
   * tenant, so NGSI_LD routes always strip it.
   */
  static final String TENANT_HEADER = "NGSILD-Tenant";

  private static final String HEADERS = "headers";
  private static final String HEADERS_SET = "set";
  private static final String HEADERS_REMOVE = "remove";

  private NgsiLdGuardConfig() {}

  /**
   * The plugin configuration of a Dataset.
   *
   * @throws IllegalArgumentException if the Dataset ID is not usable in an NGSI-LD ID, or a Data
   *     structure cannot be mapped onto NGSI-LD
   */
  static Map<String, Object> build(
      String datasetId, NgsiLdSinks sinks, NgsiLdGuardSettings settings) {
    // The plugin builds the ID prefix from the Dataset ID; reject one that cannot be a prefix.
    NgsiLdIds.datasetPrefix(datasetId);
    List<Map<String, Object>> entityTypes = new ArrayList<>();
    for (NgsiLdSinks.Sink sink : sinks.sinks()) {
      NgsiLdValueSchemas.EntityTypeSchemas schemas = NgsiLdValueSchemas.of(sink.dataStructure());
      Map<String, Object> entityType = new LinkedHashMap<>();
      entityType.put("type", sink.entityType());
      entityType.put("context_url", settings.contextPublicBase() + "/" + sink.element());
      entityType.put("attributes", schemas.attributes());
      entityType.put("value_schemas", schemas.valueSchemas());
      entityType.put("required", schemas.required());
      entityTypes.add(entityType);
    }
    Map<String, Object> config = new LinkedHashMap<>();
    config.put("dataset_id", datasetId);
    config.put("broker_url", settings.brokerUrl());
    config.put("context_public_base", settings.contextPublicBase());
    config.put("context_internal_base", settings.contextInternalBase());
    config.put("core_context", NgsiLdGuardSettings.CORE_CONTEXT);
    config.put("entity_types", entityTypes);
    config.put("notification_allowlist", sinks.notificationAllowlist());
    putSubscriptionLimits(config, settings);
    config.put("max_join_level", settings.maxJoinLevel());
    config.put("history_enabled", settings.historyEnabled());
    config.put("opa_url", settings.opaUrl());
    config.put("opa_policy", settings.opaPolicy());
    config.put("max_body_bytes", NgsiLdGuardSettings.MAX_BODY_BYTES);
    config.put("max_batch_entities", NgsiLdGuardSettings.MAX_BATCH_ENTITIES);
    return config;
  }

  /** The rules for client subscriptions: anonymous lifetime and count, target resolution. */
  private static void putSubscriptionLimits(
      Map<String, Object> config, NgsiLdGuardSettings settings) {
    config.put("anonymous_max_lifetime_seconds", settings.anonymousMaxLifetime().toSeconds());
    config.put("max_anonymous_subscriptions", settings.maxAnonymousSubscriptions());
    config.put("resolve_targets", settings.resolveTargets());
  }

  /**
   * Sets the plugin on an NGSI_LD route, or keeps the one the route has when {@code guardConfig} is
   * empty. An NGSI_LD route without the plugin would expose the shared broker tenant, so it is
   * never written.
   *
   * @throws IllegalStateException if the route would carry no plugin configuration
   */
  @SuppressWarnings("unchecked")
  static void applyTo(Map<String, Object> route, Map<String, Object> guardConfig) {
    Map<String, Object> plugins = new HashMap<>();
    if (route.get("plugins") instanceof Map<?, ?> existing) {
      plugins.putAll((Map<String, Object>) existing);
    }
    if (!guardConfig.isEmpty()) {
      plugins.put(PLUGIN_NAME, guardConfig);
    }
    if (!(plugins.get(PLUGIN_NAME) instanceof Map<?, ?>)) {
      throw new IllegalStateException(
          "NGSI_LD route has no "
              + PLUGIN_NAME
              + " configuration and the payload carries no NGSI_LD data sink to build it — an"
              + " unguarded NGSI_LD route is not written");
    }
    route.put("plugins", plugins);
  }

  /**
   * Removes {@link #TENANT_HEADER} from {@code headers.set} and adds it to {@code headers.remove}.
   */
  @SuppressWarnings("unchecked")
  static void stripTenantHeader(Map<String, Object> proxyRewrite) {
    Map<String, Object> headers = new HashMap<>();
    if (proxyRewrite.get(HEADERS) instanceof Map<?, ?> existing) {
      headers.putAll((Map<String, Object>) existing);
    }
    if (headers.get(HEADERS_SET) instanceof Map<?, ?> set && set.containsKey(TENANT_HEADER)) {
      Map<String, Object> remaining = new HashMap<>((Map<String, Object>) set);
      remaining.remove(TENANT_HEADER);
      if (remaining.isEmpty()) {
        headers.remove(HEADERS_SET);
      } else {
        headers.put(HEADERS_SET, remaining);
      }
    }
    List<String> remove = RouteAuthConfigurer.readStringList(headers.get(HEADERS_REMOVE));
    if (!remove.contains(TENANT_HEADER)) {
      remove.add(TENANT_HEADER);
    }
    headers.put(HEADERS_REMOVE, remove);
    proxyRewrite.put(HEADERS, headers);
  }
}
