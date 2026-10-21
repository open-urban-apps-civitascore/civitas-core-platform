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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class NgsiLdContextIdTest {

  private static final String ELEMENT =
      "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0";

  @Test
  void joinsElementAndEntityType() {
    assertEquals(ELEMENT + ":ParkingSpot", NgsiLdContextId.of(ELEMENT, "ParkingSpot"));
  }

  @Test
  void parsesItsOwnValue() {
    assertEquals(
        Optional.of(new NgsiLdContextId(ELEMENT, "ParkingSpot")),
        NgsiLdContextId.parse(NgsiLdContextId.of(ELEMENT, "ParkingSpot")));
  }

  @Test
  void ofRejectsInvalidParts() {
    assertThrows(IllegalArgumentException.class, () -> NgsiLdContextId.of(ELEMENT, "Parking>Spot"));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdContextId.of(ELEMENT, null));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdContextId.of("urn:x", "ParkingSpot"));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdContextId.of(null, "ParkingSpot"));
  }

  @Test
  void rejectsInvalidValues() {
    for (String value :
        new String[] {
          null,
          "",
          ELEMENT,
          ELEMENT + ":",
          ELEMENT + ":1Spot",
          ELEMENT + ":Parking-Spot",
          ELEMENT + ":Parking/Spot",
          "urn:core:platform:civitas:element:common:x:1.0.0:ParkingSpot",
          ELEMENT.substring(0, ELEMENT.lastIndexOf(':')) + ":ParkingSpot"
        }) {
      assertTrue(NgsiLdContextId.parse(value).isEmpty(), String.valueOf(value));
    }
  }
}
