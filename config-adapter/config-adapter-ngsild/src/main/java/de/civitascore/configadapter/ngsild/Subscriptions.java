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

import de.civitascore.configadapter.model.dataset.NgsiLdIds;
import de.civitascore.configadapter.util.PiiMaskingUtil;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the members of a subscription as Scorpio returns them, and builds the patches that pause
 * and resume it.
 *
 * <p>The platform marks a subscription it paused with the entry {@code {"key": "}{@value
 * #MARKER_KEY}{@code ", "value": "true"}} in {@code notification.endpoint.receiverInfo}, so that it
 * resumes only those and never one that the client paused itself. Scorpio rejects unknown top-level
 * members of a subscription, so the marker cannot be a member of its own. Only the config adapter
 * sets the entry; the guard plugin rejects it in client bodies and removes it from responses.
 *
 * <p>A PATCH of {@code notification} replaces the whole object in Scorpio, and Scorpio rejects its
 * read-only members, so a patch carries the current notification without {@link #READ_ONLY} and
 * with the marker entry added or removed. Other {@code receiverInfo} entries stay.
 */
final class Subscriptions {

  static final String MARKER_KEY = "X-Civitas-Paused-By-Platform";

  /** Members of {@code notification} that Scorpio maintains and rejects in a PATCH. */
  static final Set<String> READ_ONLY =
      Set.of(
          "status", "timesSent", "timesFailed", "lastNotification", "lastFailure", "lastSuccess");

  private static final String IS_ACTIVE = "isActive";
  private static final String NOTIFICATION = "notification";
  private static final String ENDPOINT = "endpoint";
  private static final String RECEIVER_INFO = "receiverInfo";
  private static final String KEY = "key";

  private Subscriptions() {}

  static String idOf(Map<String, Object> subscription) {
    return subscription.get("id") instanceof String id ? id : null;
  }

  /**
   * The subscription ID for logs and error messages: the owner part is the {@code sub} of a user,
   * so it is masked. An ID of another form is masked as a whole.
   */
  static String masked(String id) {
    return NgsiLdIds.parseSubscriptionId(id)
        .map(
            parsed ->
                NgsiLdIds.URN_PREFIX
                    + "Subscription:"
                    + parsed.datasetId()
                    + ":"
                    + (parsed.anonymous() ? parsed.owner() : PiiMaskingUtil.maskId(parsed.owner()))
                    + ":"
                    + parsed.localId())
        .orElseGet(() -> PiiMaskingUtil.maskId(id));
  }

  /** Active unless {@code isActive} is false or the status is {@code paused}. */
  static boolean isActive(Map<String, Object> subscription) {
    return !Boolean.FALSE.equals(subscription.get(IS_ACTIVE))
        && !"paused".equals(subscription.get("status"));
  }

  /** Whether the platform paused the subscription: its receiverInfo holds the marker entry. */
  static boolean pausedByPlatform(Map<String, Object> subscription) {
    return receiverInfo(endpointOf(map(subscription.get(NOTIFICATION)))).stream()
        .anyMatch(Subscriptions::isMarker);
  }

  /** Whether {@code expiresAt} is set and not after {@code now}. An unreadable value is not. */
  static boolean expired(Map<String, Object> subscription, Instant now) {
    if (!(subscription.get("expiresAt") instanceof String expiresAt)) {
      return false;
    }
    try {
      return !OffsetDateTime.parse(expiresAt).toInstant().isAfter(now);
    } catch (DateTimeParseException e) {
      return false;
    }
  }

  /** {@code isActive: false} and the notification with the marker entry. */
  static Map<String, Object> pausePatch(Map<String, Object> subscription) {
    return patch(subscription, false);
  }

  /** {@code isActive: true} and the notification without the marker entry. */
  static Map<String, Object> resumePatch(Map<String, Object> subscription) {
    return patch(subscription, true);
  }

  private static Map<String, Object> patch(Map<String, Object> subscription, boolean active) {
    Map<String, Object> notification = new LinkedHashMap<>(map(subscription.get(NOTIFICATION)));
    if (notification.isEmpty()) {
      throw new IllegalStateException(
          "Subscription " + masked(idOf(subscription)) + " has no notification");
    }
    notification.keySet().removeAll(READ_ONLY);
    Map<String, Object> endpoint = new LinkedHashMap<>(endpointOf(notification));
    List<Object> receiverInfo = new ArrayList<>(receiverInfo(endpoint));
    receiverInfo.removeIf(Subscriptions::isMarker);
    if (!active) {
      receiverInfo.add(Map.of(KEY, MARKER_KEY, "value", "true"));
    }
    if (receiverInfo.isEmpty()) {
      endpoint.remove(RECEIVER_INFO);
    } else {
      endpoint.put(RECEIVER_INFO, receiverInfo);
    }
    notification.put(ENDPOINT, endpoint);
    Map<String, Object> patch = new LinkedHashMap<>();
    patch.put(IS_ACTIVE, active);
    patch.put(NOTIFICATION, notification);
    return patch;
  }

  private static boolean isMarker(Object entry) {
    return entry instanceof Map<?, ?> map && MARKER_KEY.equals(map.get(KEY));
  }

  private static Map<String, Object> endpointOf(Map<String, Object> notification) {
    return map(notification.get(ENDPOINT));
  }

  /** The receiverInfo entries; Scorpio returns a single entry as an object, not a list. */
  private static List<?> receiverInfo(Map<String, Object> endpoint) {
    Object value = endpoint.get(RECEIVER_INFO);
    if (value instanceof List<?> list) {
      return list;
    }
    return value instanceof Map<?, ?> single ? List.of(single) : List.of();
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> map(Object value) {
    return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
  }
}
