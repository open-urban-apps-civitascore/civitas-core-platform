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
import java.util.Map;

/** Reads the members of a subscription as Scorpio returns them. */
final class Subscriptions {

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
                    + (parsed.anonymous() ? parsed.owner() : PiiMaskingUtil.maskId(parsed.owner()))
                    + ":"
                    + parsed.localId())
        .orElseGet(() -> PiiMaskingUtil.maskId(id));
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
}
