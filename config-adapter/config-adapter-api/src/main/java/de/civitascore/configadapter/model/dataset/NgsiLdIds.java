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
 * NGSI-LD identifiers with the Dataset in the ID. All Datasets share one broker tenant, so the
 * Dataset prefix is the boundary between them.
 *
 * <ul>
 *   <li>Entity: {@code urn:ngsi-ld:<datasetId>:<entityType>:<localId>}
 *   <li>Subscription: {@code urn:ngsi-ld:Subscription:<datasetId>:<owner>:<localId>}
 * </ul>
 *
 * <p>The NiFi processor {@code PutNgsiLdEntity} applies the same rule; keep both in sync.
 */
public final class NgsiLdIds {

  /** The URN prefix of all NGSI-LD identifiers. */
  public static final String URN_PREFIX = "urn:ngsi-ld:";

  /** Owner part of the ID of a subscription that a client made without a token. */
  public static final String ANONYMOUS_OWNER = "anonymous";

  private static final String SUBSCRIPTION_PREFIX = URN_PREFIX + "Subscription:";
  private static final String RELATIONSHIP_PREFIX = "ref";

  /** Unreserved, reserved and percent characters of RFC 3986, besides letters and digits. */
  private static final String URI_SYMBOLS = "-._~:/?#[]@!$&'()*+,;=%";

  private NgsiLdIds() {}

  /** The owner and local part of a subscription ID of a Dataset. */
  public record SubscriptionId(String datasetId, String owner, String localId) {

    /** Whether the subscription was made without a token. */
    public boolean anonymous() {
      return ANONYMOUS_OWNER.equals(owner);
    }
  }

  /** {@code urn:ngsi-ld:<datasetId>:} — every entity ID of the Dataset starts with it. */
  public static String datasetPrefix(String datasetId) {
    return URN_PREFIX + requireDatasetId(datasetId) + ":";
  }

  /** {@code urn:ngsi-ld:Subscription:<datasetId>:} — every subscription ID of the Dataset. */
  public static String subscriptionPrefix(String datasetId) {
    return SUBSCRIPTION_PREFIX + requireDatasetId(datasetId) + ":";
  }

  /**
   * The entity ID for a source value {@code v} (contract section 12, H-3 and H-9):
   *
   * <ol>
   *   <li>{@code v} starts with the Dataset prefix, the type part is the entity type and the local
   *       part is not empty → {@code v}. Any other value with the Dataset prefix loses the prefix
   *       and rule 3 applies to the rest;
   *   <li>{@code v} starts with {@code urn:ngsi-ld:<entityType>:} and has a local part → Dataset
   *       prefix + the rest of {@code v};
   *   <li>else → Dataset prefix + {@code entityType:v}. The type part of the ID is then always the
   *       entity type (G-3), also for a URN of another type or of another Dataset.
   * </ol>
   *
   * @throws IllegalArgumentException if a value is blank, the rest after the Dataset prefix is
   *     empty, the value has whitespace or characters not allowed in a URI, or the Dataset ID is
   *     not usable
   */
  public static String entityId(String datasetId, String entityType, String value) {
    String prefix = datasetPrefix(datasetId);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("entity id value must not be blank");
    }
    if (entityType == null || entityType.isBlank()) {
      throw new IllegalArgumentException("entity type must not be blank");
    }
    requireUriCharacters(value);
    String typePart = entityType + ":";
    String local = value;
    if (value.startsWith(prefix)) {
      String rest = value.substring(prefix.length());
      if (rest.startsWith(typePart) && rest.length() > typePart.length()) {
        return value;
      }
      if (rest.isEmpty()) {
        throw new IllegalArgumentException(
            "not a valid entity id: nothing follows the Dataset prefix");
      }
      local = rest;
    } else if (value.startsWith(URN_PREFIX + typePart)
        && value.length() > URN_PREFIX.length() + typePart.length()) {
      return prefix + value.substring(URN_PREFIX.length());
    }
    return prefix + typePart + local;
  }

  /** Rejects whitespace and every character that RFC 3986 does not allow in a URI. */
  private static void requireUriCharacters(String value) {
    for (int i = 0; i < value.length(); i++) {
      if (!isUriCharacter(value.charAt(i))) {
        throw new IllegalArgumentException(
            "not a valid entity id: whitespace or a character not allowed in a URI");
      }
    }
  }

  private static boolean isUriCharacter(char c) {
    return (c >= 'a' && c <= 'z')
        || (c >= 'A' && c <= 'Z')
        || (c >= '0' && c <= '9')
        || URI_SYMBOLS.indexOf(c) >= 0;
  }

  /**
   * The object of a Relationship that a Pipeline writes: the {@link #entityId} rule with the target
   * type from the attribute name ({@code refDevice} → {@code Device}). An attribute name without
   * the {@code ref} prefix is used as the target type as it is.
   */
  public static String relationshipObject(String datasetId, String attributeName, String value) {
    return entityId(datasetId, relationshipTargetType(attributeName), value);
  }

  /** The target entity type of a Relationship attribute: the part of the name after {@code ref}. */
  public static String relationshipTargetType(String attributeName) {
    if (attributeName == null || attributeName.isBlank()) {
      throw new IllegalArgumentException("attribute name must not be blank");
    }
    if (attributeName.startsWith(RELATIONSHIP_PREFIX)
        && attributeName.length() > RELATIONSHIP_PREFIX.length()) {
      return attributeName.substring(RELATIONSHIP_PREFIX.length());
    }
    return attributeName;
  }

  /** Whether the entity ID belongs to the Dataset. */
  public static boolean isOfDataset(String datasetId, String entityId) {
    return entityId != null && entityId.startsWith(datasetPrefix(datasetId));
  }

  /**
   * Splits a subscription ID {@code urn:ngsi-ld:Subscription:<datasetId>:<owner>:<localId>}. Empty
   * if the ID has another form; such a subscription does not belong to any Dataset.
   */
  public static Optional<SubscriptionId> parseSubscriptionId(String id) {
    if (id == null || !id.startsWith(SUBSCRIPTION_PREFIX)) {
      return Optional.empty();
    }
    String rest = id.substring(SUBSCRIPTION_PREFIX.length());
    int datasetEnd = rest.indexOf(':');
    if (datasetEnd <= 0) {
      return Optional.empty();
    }
    int ownerEnd = rest.indexOf(':', datasetEnd + 1);
    if (ownerEnd <= datasetEnd + 1 || ownerEnd == rest.length() - 1) {
      return Optional.empty();
    }
    return Optional.of(
        new SubscriptionId(
            rest.substring(0, datasetEnd),
            rest.substring(datasetEnd + 1, ownerEnd),
            rest.substring(ownerEnd + 1)));
  }

  private static String requireDatasetId(String datasetId) {
    if (datasetId == null
        || datasetId.isBlank()
        || datasetId.indexOf(':') >= 0
        || datasetId.indexOf('/') >= 0) {
      throw new IllegalArgumentException("dataset id must be a non-blank id without ':' or '/'");
    }
    return datasetId;
  }
}
