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

import de.civitascore.configadapter.model.dataset.NgsiLdContextId;
import de.civitascore.configadapter.model.dataset.NgsiLdContextUrls;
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
 * <p>{@code context_internal_base} is the folder of the Dataset on the read listener of the context
 * backend, {@code <apisix.ngsild.context.internal.base>/<datasetId>} (C12, D16). Per entity type
 * the configuration holds the internal {@code @context} URL below it ({@code
 * <context_internal_base>/<element URN>:<entity type>}, see {@link NgsiLdContextId} and {@link
 * NgsiLdContextUrls}), the NGSI-LD attribute types, the JSON Schema of each attribute value and the
 * required attributes ({@link NgsiLdValueSchemas}). The values come from the {@code NGSI_LD} data
 * sinks of the saga payload and from {@link NgsiLdGuardSettings}.
 *
 * <p>{@code context_public_base} is the public URL of the Dataset, {@code
 * <apisix.api.public.url>/v1/datasets/<datasetId>}. The plugin builds the public form of a context
 * URL from it and the slug of the route: {@code
 * <context_public_base>/<slug>/ngsi-ld/v1/jsonldContexts/<element URN>:<entity type>}.
 *
 * <p>{@link #build} gives the configuration of the Dataset. {@link #forRoute} adds the values that
 * are different for each named API:
 *
 * <ul>
 *   <li>{@code subscriptions_enabled}, the switch "Enable subscriptions" (AC-55). When it is false,
 *       the plugin rejects {@code POST /subscriptions} and {@code PATCH /subscriptions/{id}} with
 *       403.
 *   <li>{@code writes_enabled}, the switch "Enable data writes" (AC-50, AC-51). When it is false,
 *       the plugin rejects the write operations on entities with 403.
 *   <li>{@code notification_allowlist}, the allowlist of notification targets of the named API
 *       (AC-49, R-49). The plugin accepts a subscription only with a target that an entry matches;
 *       an empty list accepts no target. There is no union across the named APIs.
 * </ul>
 */
final class NgsiLdGuardConfig {

  /** Name of the plugin in the route's {@code plugins}. */
  static final String PLUGIN_NAME = "ngsi-ld-guard";

  /**
   * NGSI-LD tenant header. A client must not select a broker tenant: all Datasets share the default
   * tenant, so NGSI_LD routes always strip it.
   */
  static final String TENANT_HEADER = "NGSILD-Tenant";

  /** Guard key of the switch "Enable subscriptions" of the named API of the route. */
  static final String SUBSCRIPTIONS_ENABLED = "subscriptions_enabled";

  /** Guard key of the switch "Enable data writes" of the named API of the route. */
  static final String WRITES_ENABLED = "writes_enabled";

  /** Guard key of the allowlist of notification targets of the named API of the route. */
  static final String NOTIFICATION_ALLOWLIST = "notification_allowlist";

  private static final String PLUGINS = "plugins";
  private static final String HEADERS = "headers";
  private static final String HEADERS_SET = "set";
  private static final String HEADERS_REMOVE = "remove";

  /** The path of the Datasets below the public API base URL. */
  private static final String DATASETS_PATH = "/v1/datasets/";

  private NgsiLdGuardConfig() {}

  /**
   * The plugin configuration of a Dataset.
   *
   * @throws IllegalArgumentException if the Dataset ID is no UUID (it is a folder in the context
   *     backend and part of every NGSI-LD ID), or a Data structure cannot be mapped onto NGSI-LD
   */
  static Map<String, Object> build(
      String datasetId, NgsiLdSinks sinks, NgsiLdGuardSettings settings) {
    // The plugin builds the ID prefix from the Dataset ID; reject one that cannot be a prefix.
    NgsiLdIds.datasetPrefix(datasetId);
    String contextBase = NgsiLdContextUrls.datasetBase(settings.contextInternalBase(), datasetId);
    List<Map<String, Object>> entityTypes = new ArrayList<>();
    for (NgsiLdSinks.Sink sink : sinks.sinks()) {
      NgsiLdValueSchemas.EntityTypeSchemas schemas = NgsiLdValueSchemas.of(sink.dataStructure());
      Map<String, Object> entityType = new LinkedHashMap<>();
      entityType.put("type", sink.entityType());
      entityType.put(
          "context_url", contextBase + "/" + NgsiLdContextId.of(sink.element(), sink.entityType()));
      entityType.put("attributes", schemas.attributes());
      entityType.put("value_schemas", schemas.valueSchemas());
      entityType.put("required", schemas.required());
      entityTypes.add(entityType);
    }
    Map<String, Object> config = new LinkedHashMap<>();
    config.put("dataset_id", datasetId);
    config.put("broker_url", settings.brokerUrl());
    config.put("context_public_base", settings.apiPublicUrl() + DATASETS_PATH + datasetId);
    config.put("context_internal_base", contextBase);
    config.put("core_context", NgsiLdGuardSettings.CORE_CONTEXT);
    config.put("entity_types", entityTypes);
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
    config.put("resolve_targets", settings.resolveTargets());
  }

  /**
   * The plugin configuration of one route: {@code datasetConfig} plus {@code
   * subscriptions_enabled}, {@code writes_enabled} and {@code notification_allowlist} of the named
   * API {@code slug} in {@code payload}. The three keys are always written. An empty {@code
   * datasetConfig} stays empty, so that {@link #applyTo} keeps the configuration of the route.
   */
  static Map<String, Object> forRoute(
      Map<String, Object> datasetConfig, RoutePayload payload, String slug) {
    if (datasetConfig.isEmpty()) {
      return Map.of();
    }
    Map<String, Object> config = new LinkedHashMap<>(datasetConfig);
    config.put(SUBSCRIPTIONS_ENABLED, payload.subscriptionsEnabled(slug));
    config.put(WRITES_ENABLED, payload.writesEnabled(slug));
    config.put(NOTIFICATION_ALLOWLIST, payload.notificationAllowlist(slug));
    return config;
  }

  /** The plugin configuration a route has, or empty if it has none. */
  @SuppressWarnings("unchecked")
  static Map<String, Object> current(Map<String, Object> route) {
    if (route.get(PLUGINS) instanceof Map<?, ?> plugins
        && plugins.get(PLUGIN_NAME) instanceof Map<?, ?> guard) {
      return (Map<String, Object>) guard;
    }
    return Map.of();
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
    if (route.get(PLUGINS) instanceof Map<?, ?> existing) {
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
    route.put(PLUGINS, plugins);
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
