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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class NgsiLdIdsTest {

  private static final String DS = "3f6c2a1e-0000-4000-8000-000000000001";
  private static final String OTHER = "3f6c2a1e-0000-4000-8000-000000000002";
  private static final String P = "urn:ngsi-ld:" + DS + ":";

  @Test
  void keepsIdWithDatasetPrefixAndTheSameType() {
    assertEquals(P + "ParkingSpot:1", NgsiLdIds.entityId(DS, "ParkingSpot", P + "ParkingSpot:1"));
    assertEquals(
        P + "ParkingSpot:a:b", NgsiLdIds.entityId(DS, "ParkingSpot", P + "ParkingSpot:a:b"));
  }

  /** H-3: an own-prefix value with another type part or no local part gets the entity type. */
  @Test
  void stripsOwnPrefixWhenTypePartDiffersOrLocalPartIsEmpty() {
    assertEquals(P + "ParkingSpot:Other:1", NgsiLdIds.entityId(DS, "ParkingSpot", P + "Other:1"));
    assertEquals(
        P + "ParkingSpot:ParkingSpot", NgsiLdIds.entityId(DS, "ParkingSpot", P + "ParkingSpot"));
    assertEquals(
        P + "ParkingSpot:ParkingSpot:", NgsiLdIds.entityId(DS, "ParkingSpot", P + "ParkingSpot:"));
    // Sink A with the value of sink B and sink B with local ID 1 no longer meet in one entity.
    assertEquals(P + "A:B:1", NgsiLdIds.entityId(DS, "A", P + "B:1"));
  }

  @Test
  void rejectsEmptyRestAfterOwnPrefix() {
    assertThrows(IllegalArgumentException.class, () -> NgsiLdIds.entityId(DS, "ParkingSpot", P));
  }

  /** H-9: whitespace and characters that a URI does not allow are a failure. */
  @Test
  void rejectsWhitespaceAndInvalidUriCharacters() {
    for (String value :
        new String[] {
          "a b",
          " 42",
          "42\t",
          "a\nb",
          "a\"b",
          "a<b",
          "a>b",
          "a{b",
          "a|b",
          "a\\b",
          "a^b",
          "a`b",
          "ä",
          "urn:ngsi-ld:T:1 2",
          P + "T:1 2"
        }) {
      assertThrows(IllegalArgumentException.class, () -> NgsiLdIds.entityId(DS, "T", value), value);
    }
    assertEquals(
        P + "T:a-._~:/?#[]@!$&'()*+,;=%20",
        NgsiLdIds.entityId(DS, "T", "a-._~:/?#[]@!$&'()*+,;=%20"));
  }

  @Test
  void usesRuleThreeForAUrnOfTheSameTypeWithoutLocalPart() {
    assertEquals(P + "T:urn:ngsi-ld:T:", NgsiLdIds.entityId(DS, "T", "urn:ngsi-ld:T:"));
  }

  @Test
  void addsDatasetToForeignUrn() {
    assertEquals(
        P + "WeatherObserved:42",
        NgsiLdIds.entityId(DS, "WeatherObserved", "urn:ngsi-ld:WeatherObserved:42"));
    // A URN of another Dataset stays inside this Dataset, with the entity type as type part (G-3).
    assertEquals(
        P + "T:urn:ngsi-ld:" + OTHER + ":T:1",
        NgsiLdIds.entityId(DS, "T", "urn:ngsi-ld:" + OTHER + ":T:1"));
  }

  /** G-3: the type part of the ID is always the entity type. */
  @Test
  void keepsTheEntityTypeAsTypePartForAUrnOfAnotherType() {
    assertEquals(
        P + "WeatherObserved:urn:ngsi-ld:Sensor:A",
        NgsiLdIds.entityId(DS, "WeatherObserved", "urn:ngsi-ld:Sensor:A"));
  }

  @Test
  void prefixesPlainValueWithTypeAndDataset() {
    assertEquals(P + "WeatherObserved:42", NgsiLdIds.entityId(DS, "WeatherObserved", "42"));
    assertEquals(P + "T:a:b", NgsiLdIds.entityId(DS, "T", "a:b"));
  }

  @Test
  void rejectsBlankValueAndUnusableDatasetId() {
    assertThrows(IllegalArgumentException.class, () -> NgsiLdIds.entityId(DS, "T", " "));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdIds.entityId(DS, "T", null));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdIds.entityId("", "T", "1"));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdIds.entityId("a:b", "T", "1"));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdIds.entityId("a/b", "T", "1"));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdIds.entityId(DS, " ", "1"));
  }

  @Test
  void relationshipObjectUsesTypeFromAttributeName() {
    assertEquals(P + "Device:7", NgsiLdIds.relationshipObject(DS, "refDevice", "7"));
    assertEquals(
        P + "Device:7", NgsiLdIds.relationshipObject(DS, "refDevice", "urn:ngsi-ld:Device:7"));
    assertEquals(P + "Device:7", NgsiLdIds.relationshipObject(DS, "refDevice", P + "Device:7"));
    assertEquals(
        P + "Device:Sensor:7", NgsiLdIds.relationshipObject(DS, "refDevice", P + "Sensor:7"));
    assertEquals(P + "owner:7", NgsiLdIds.relationshipObject(DS, "owner", "7"));
    assertEquals("ref", NgsiLdIds.relationshipTargetType("ref"));
  }

  @Test
  void isOfDatasetAllowsOwnAndBlocksForeignIds() {
    assertTrue(NgsiLdIds.isOfDataset(DS, P + "T:1"));
    assertFalse(NgsiLdIds.isOfDataset(DS, "urn:ngsi-ld:" + OTHER + ":T:1"));
    assertFalse(NgsiLdIds.isOfDataset(DS, "urn:ngsi-ld:" + DS + "x:T:1"));
    assertFalse(NgsiLdIds.isOfDataset(DS, null));
  }

  @Test
  void subscriptionPrefixAndParse() {
    assertEquals("urn:ngsi-ld:Subscription:" + DS + ":", NgsiLdIds.subscriptionPrefix(DS));
    Optional<NgsiLdIds.SubscriptionId> owned =
        NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription:" + DS + ":user-1:abc:def");
    assertTrue(owned.isPresent());
    assertEquals(DS, owned.get().datasetId());
    assertEquals("user-1", owned.get().owner());
    assertEquals("abc:def", owned.get().localId());
    assertFalse(owned.get().anonymous());

    assertTrue(
        NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription:" + DS + ":anonymous:1")
            .orElseThrow()
            .anonymous());
  }

  @Test
  void parseRejectsOtherForms() {
    assertTrue(NgsiLdIds.parseSubscriptionId(null).isEmpty());
    assertTrue(NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription:abc").isEmpty());
    assertTrue(NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription:" + DS + ":u").isEmpty());
    assertTrue(NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription:" + DS + "::x").isEmpty());
    assertTrue(NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription:" + DS + ":u:").isEmpty());
    assertTrue(NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:Subscription::u:x").isEmpty());
    assertTrue(NgsiLdIds.parseSubscriptionId("urn:ngsi-ld:" + DS + ":T:1").isEmpty());
  }
}
