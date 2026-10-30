/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.model.dataset;

import java.util.Optional;

/**
 * NGSI-LD tenants and subscription identifiers. Each Dataset is one broker tenant: every request
 * for its data carries the header {@code NGSILD-Tenant: <datasetId>}.
 *
 * <p>Subscription: {@code urn:ngsi-ld:Subscription:<owner>:<localId>}. The owner is the user that
 * made the subscription, or {@code anonymous}.
 */
public final class NgsiLdIds {

  /** The header that selects the broker tenant. */
  public static final String TENANT_HEADER = "NGSILD-Tenant";

  /** The URN prefix of all NGSI-LD identifiers. */
  public static final String URN_PREFIX = "urn:ngsi-ld:";

  /** Owner part of the ID of a subscription that a client made without a token. */
  public static final String ANONYMOUS_OWNER = "anonymous";

  private static final String SUBSCRIPTION_PREFIX = URN_PREFIX + "Subscription:";

  private NgsiLdIds() {}

  /** The owner and local part of a subscription ID. */
  public record SubscriptionId(String owner, String localId) {

    /** Whether the subscription was made without a token. */
    public boolean anonymous() {
      return ANONYMOUS_OWNER.equals(owner);
    }
  }

  /**
   * Splits a subscription ID {@code urn:ngsi-ld:Subscription:<owner>:<localId>}. Empty if the ID
   * has another form; the platform does not manage such a subscription.
   */
  public static Optional<SubscriptionId> parseSubscriptionId(String id) {
    if (id == null || !id.startsWith(SUBSCRIPTION_PREFIX)) {
      return Optional.empty();
    }
    String rest = id.substring(SUBSCRIPTION_PREFIX.length());
    int ownerEnd = rest.indexOf(':');
    if (ownerEnd <= 0 || ownerEnd == rest.length() - 1) {
      return Optional.empty();
    }
    return Optional.of(
        new SubscriptionId(rest.substring(0, ownerEnd), rest.substring(ownerEnd + 1)));
  }
}
