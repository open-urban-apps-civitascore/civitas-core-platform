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

import de.civitascore.configadapter.model.dataset.ApiStandards;
import de.civitascore.configadapter.model.dataset.NamedApi;
import de.civitascore.configadapter.ngsild.AuthzClient.DatasetState;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The settings of the {@code NGSI_LD} named API of a dataset that decide which subscriptions stay:
 * the switch "Enable subscriptions", the allowlist of notification targets and the slug. A dataset
 * has at most one such API. In the state of a dataset, a setting that is null is unknown and
 * deletes nothing. In a release payload, a missing switch is off and a missing allowlist is empty.
 *
 * @param subscriptionsEnabled false deletes every subscription
 * @param allowlist a subscription whose target no entry allows is deleted
 * @param slug a subscription made through an API with another slug is deleted: its {@code
 *     jsonldContext} names the slug of the API it was made through
 */
record SubscriptionSettings(Boolean subscriptionsEnabled, List<String> allowlist, String slug) {

  private static final String DATASETS_PATH = "/v1/datasets/";
  private static final String CONTEXTS_PATH = "/ngsi-ld/v1/jsonldContexts/";

  /**
   * The settings of the {@code NGSI_LD} named API in a release payload. Without such an API, or
   * without its switch, subscriptions are off (AC-55).
   */
  static SubscriptionSettings fromPayload(Map<String, Object> payload) {
    if (payload.get("namedApis") instanceof List<?> namedApis) {
      for (Object item : namedApis) {
        if (item instanceof Map<?, ?> api
            && api.get("standard") instanceof String standard
            && ApiStandards.NGSI_LD.equalsIgnoreCase(standard)) {
          return new SubscriptionSettings(
              NamedApi.subscriptionsEnabled(api),
              NamedApi.notificationAllowlist(api),
              api.get("slug") instanceof String slug ? slug : null);
        }
      }
    }
    return new SubscriptionSettings(false, null, null);
  }

  /** The settings in the state of a dataset that the authz-repository returns. */
  static SubscriptionSettings fromState(DatasetState state) {
    return new SubscriptionSettings(
        state.subscriptionsEnabled(), state.notificationAllowlist(), state.slug());
  }

  /** Whether the switch is off. */
  boolean off() {
    return Boolean.FALSE.equals(subscriptionsEnabled);
  }

  /**
   * The rule of these settings that deletes the subscription, or empty: the switch is off, no entry
   * of the allowlist allows its target, or it was made through an API with another slug.
   */
  Optional<String> deletion(Map<String, Object> subscription, String datasetId) {
    String target = targetOf(subscription);
    if (off()) {
      return Optional.of("subscriptions switched off");
    }
    if (allowlist != null && target != null && !NotificationTargets.allowed(target, allowlist)) {
      return Optional.of("target not in the allowlist");
    }
    if (slug != null && slugOf(subscription, datasetId).filter(s -> !s.equals(slug)).isPresent()) {
      return Optional.of("made through another API");
    }
    return Optional.empty();
  }

  private static String targetOf(Map<String, Object> subscription) {
    return subscription.get("notification") instanceof Map<?, ?> notification
            && notification.get("endpoint") instanceof Map<?, ?> endpoint
            && endpoint.get("uri") instanceof String uri
        ? uri
        : null;
  }

  /**
   * The slug in {@code jsonldContext}, which the gateway sets to {@code <api
   * base>/v1/datasets/<datasetId>/<slug>/ngsi-ld/v1/jsonldContexts/<context ID>}. Empty for another
   * form, for example the core context.
   */
  static Optional<String> slugOf(Map<String, Object> subscription, String datasetId) {
    return datasetPath(subscription, datasetId)
        .flatMap(rest -> {
          int end = rest.indexOf('/');
          return end > 0 ? Optional.of(rest.substring(0, end)) : Optional.empty();
        });
  }

  /**
   * The context ID in {@code jsonldContext}, the last path segment of the form that {@link #slugOf}
   * reads. Empty for another form, for example the core context.
   */
  static Optional<String> contextIdOf(Map<String, Object> subscription, String datasetId) {
    return datasetPath(subscription, datasetId)
        .flatMap(rest -> {
          int start = rest.indexOf(CONTEXTS_PATH);
          if (start <= 0) {
            return Optional.empty();
          }
          String id = rest.substring(start + CONTEXTS_PATH.length());
          return id.isEmpty() || id.contains("/") ? Optional.empty() : Optional.of(id);
        });
  }

  /** The part of {@code jsonldContext} after {@code /v1/datasets/<datasetId>/}, or empty. */
  private static Optional<String> datasetPath(Map<String, Object> subscription, String datasetId) {
    if (!(subscription.get("jsonldContext") instanceof String context)) {
      return Optional.empty();
    }
    String prefix = DATASETS_PATH + datasetId + "/";
    int start = context.indexOf(prefix);
    return start < 0 ? Optional.empty() : Optional.of(context.substring(start + prefix.length()));
  }
}
