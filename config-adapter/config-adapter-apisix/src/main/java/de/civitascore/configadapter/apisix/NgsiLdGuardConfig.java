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
import de.civitascore.configadapter.model.dataset.NgsiLdSinks;
import de.civitascore.configadapter.model.dataset.NgsiLdValueSchemas;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the configuration of the {@code ngsi-ld-guard} APISIX plugin on an {@link
 * RouteUpstreamKind#NGSI_LD} route (contract C3). The plugin selects the broker tenant of the
 * Dataset ({@code NGSILD-Tenant: <dataset_id>}), maps the {@code @context} URLs and validates
 * writes against the Data structures; it reads only this configuration.
 *
 * <p>{@code context_internal_base} is the folder of the Dataset on the read listener of the context
 * backend, {@code <apisix.ngsild.context.internal.base>/<datasetId>} (C12, D16). Per entity type
 * the configuration holds the internal {@code @context} URL below it ({@code
 * <context_internal_base>/<element URN>:<entity type>}, see {@link NgsiLdContextId} and {@link
 * NgsiLdContextUrls}), the NGSI-LD attribute types, the JSON Schema of each attribute value and the
 * required attributes ({@link NgsiLdValueSchemas}). The values come from the {@code NGSI_LD} data
 * sinks of the saga payload and from {@link NgsiLdGuardSettings}. The configuration holds only the
 * facts of the Dataset; the settings of the gateway (broker and OPA for the plugin's own calls,
 * history switch, limits) are the plugin metadata, which the deployment writes.
 *
 * <p>{@code context_public_base} is the public URL of the Dataset, {@code
 * <apisix.api.public.url>/v1/datasets/<datasetId>}. The plugin builds the public form of a context
 * URL from it and the slug of the route: {@code
 * <context_public_base>/<slug>/ngsi-ld/v1/jsonldContexts/<element URN>:<entity type>}.
 *
 * <p>{@link #build} gives the configuration of the Dataset. {@link #forRoute} adds {@code
 * notification_allowlist}, the allowlist of notification targets of the named API (AC-49, R-49).
 * The plugin accepts a subscription only with a target that an entry matches; an empty list accepts
 * no target. There is no union across the named APIs.
 *
 * <p>The switches of the named API are route labels, which the OPA decision of the route reads
 * ({@link #applySwitches}):
 *
 * <ul>
 *   <li>{@value #SUBSCRIPTIONS_ENABLED_LABEL}, the switch "Enable subscriptions" (AC-55).
 *   <li>{@value #WRITES_ENABLED_LABEL}, the switch "Enable data writes" (AC-50, AC-51).
 * </ul>
 */
final class NgsiLdGuardConfig {

  /** Name of the plugin in the route's {@code plugins}. */
  static final String PLUGIN_NAME = "ngsi-ld-guard";

  /** Route label of the switch "Enable subscriptions" of the named API, "true" or "false". */
  static final String SUBSCRIPTIONS_ENABLED_LABEL = "civitas-ngsild-subscriptions-enabled";

  /** Route label of the switch "Enable data writes" of the named API, "true" or "false". */
  static final String WRITES_ENABLED_LABEL = "civitas-ngsild-writes-enabled";

  /** Guard key of the allowlist of notification targets of the named API of the route. */
  static final String NOTIFICATION_ALLOWLIST = "notification_allowlist";

  private static final String DATASET_ID = "dataset_id";

  /** The keys of the route configuration; the plugin schema rejects any other key. */
  private static final List<String> ROUTE_KEYS =
      List.of(
          DATASET_ID,
          "context_public_base",
          "context_internal_base",
          "entity_types",
          NOTIFICATION_ALLOWLIST);

  private static final String PLUGINS = "plugins";

  /** The path of the Datasets below the public API base URL. */
  private static final String DATASETS_PATH = "/v1/datasets/";

  private NgsiLdGuardConfig() {}

  /**
   * The plugin configuration of a Dataset.
   *
   * @throws IllegalArgumentException if the Dataset ID is no UUID (it is the broker tenant and a
   *     folder in the context backend), or a Data structure cannot be mapped onto NGSI-LD
   */
  static Map<String, Object> build(
      String datasetId, NgsiLdSinks sinks, NgsiLdGuardSettings settings) {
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
    config.put(DATASET_ID, datasetId);
    config.put("context_public_base", settings.apiPublicUrl() + DATASETS_PATH + datasetId);
    config.put("context_internal_base", contextBase);
    config.put("entity_types", entityTypes);
    return config;
  }

  /**
   * The plugin configuration of one route: {@code datasetConfig} plus {@code
   * notification_allowlist} of the named API {@code slug} in {@code payload}. An empty {@code
   * datasetConfig} stays empty, so that {@link #applyTo} keeps the configuration of the route.
   */
  static Map<String, Object> forRoute(
      Map<String, Object> datasetConfig, RoutePayload payload, String slug) {
    if (datasetConfig.isEmpty()) {
      return Map.of();
    }
    Map<String, Object> config = new LinkedHashMap<>(datasetConfig);
    config.put(NOTIFICATION_ALLOWLIST, payload.notificationAllowlist(slug));
    return config;
  }

  /** The plugin configuration a route has, or empty if it has none (see {@link #routeKeys}). */
  static Map<String, Object> current(Map<String, Object> route) {
    if (route.get(PLUGINS) instanceof Map<?, ?> plugins
        && plugins.get(PLUGIN_NAME) instanceof Map<?, ?> guard) {
      return routeKeys(guard);
    }
    return Map.of();
  }

  /** The Dataset of the plugin configuration of a route, or {@code null} if it has none. */
  static String datasetId(Map<String, Object> route) {
    return current(route).get(DATASET_ID) instanceof String id ? id : null;
  }

  /**
   * Sets the plugin on an NGSI_LD route, or keeps the one the route has when {@code guardConfig} is
   * empty. Without the plugin a client could select any broker tenant, so an NGSI_LD route without
   * it is never written.
   *
   * @throws IllegalStateException if the route would carry no plugin configuration
   */
  @SuppressWarnings("unchecked")
  static void applyTo(Map<String, Object> route, Map<String, Object> guardConfig) {
    Map<String, Object> config = guardConfig.isEmpty() ? current(route) : routeKeys(guardConfig);
    if (config.isEmpty()) {
      throw new IllegalStateException(
          "NGSI_LD route has no "
              + PLUGIN_NAME
              + " configuration and the payload carries no NGSI_LD data sink to build it — an"
              + " unguarded NGSI_LD route is not written");
    }
    Map<String, Object> plugins = new HashMap<>();
    if (route.get(PLUGINS) instanceof Map<?, ?> existing) {
      plugins.putAll((Map<String, Object>) existing);
    }
    plugins.put(PLUGIN_NAME, config);
    route.put(PLUGINS, plugins);
  }

  /**
   * The keys of a plugin configuration that the plugin accepts. Any other key of a stored route or
   * of saved compensation data is dropped, because the plugin schema rejects it.
   */
  private static Map<String, Object> routeKeys(Map<?, ?> guard) {
    Map<String, Object> config = new LinkedHashMap<>();
    for (String key : ROUTE_KEYS) {
      if (guard.containsKey(key)) {
        config.put(key, guard.get(key));
      }
    }
    return config;
  }

  /** The switch labels of the named API {@code slug} in {@code payload}, by label. */
  static Map<String, String> switches(RoutePayload payload, String slug) {
    Map<String, String> switches = new LinkedHashMap<>();
    switches.put(WRITES_ENABLED_LABEL, Boolean.toString(payload.writesEnabled(slug)));
    switches.put(SUBSCRIPTIONS_ENABLED_LABEL, Boolean.toString(payload.subscriptionsEnabled(slug)));
    return switches;
  }

  /** The switch labels a route has, by label; empty if it has none. */
  static Map<String, String> currentSwitches(Map<String, Object> route) {
    Map<String, String> switches = new LinkedHashMap<>();
    for (String label : List.of(WRITES_ENABLED_LABEL, SUBSCRIPTIONS_ENABLED_LABEL)) {
      String value = RouteLabels.read(route, label);
      if (value != null) {
        switches.put(label, value);
      }
    }
    return switches;
  }

  /** Sets the switch labels on a route; an empty map keeps the labels the route has. */
  static void applySwitches(Map<String, Object> route, Map<String, String> switches) {
    switches.forEach((label, value) -> RouteLabels.put(route, label, value));
  }
}
