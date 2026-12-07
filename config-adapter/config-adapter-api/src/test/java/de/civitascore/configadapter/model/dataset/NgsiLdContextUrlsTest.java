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

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class NgsiLdContextUrlsTest {

  private static final String BASE = "http://civitas-context-backend:8080";
  private static final String DS = "6f1c2a3e-0000-4000-8000-000000000001";
  private static final String ELEMENT =
      "urn:core:platform:civitas:element:common:c9280090-dc73-84a5-be15-9e6b878f1cb7:1.0.0";

  @Test
  void contextUrl_withValidParts_isBelowTheDatasetFolder() {
    assertEquals(
        BASE + "/" + DS + "/" + ELEMENT + ":ParkingSpot",
        NgsiLdContextUrls.contextUrl(BASE + "//", DS, ELEMENT, "ParkingSpot"));
    assertEquals(
        BASE + "/" + DS + "/" + ELEMENT + ":ParkingSpot",
        NgsiLdContextUrls.contextUrl(BASE, DS, new NgsiLdContextId(ELEMENT, "ParkingSpot")));
  }

  @Test
  void datasetBase_withAUuid_isTheFolderWithoutSlash() {
    assertEquals(BASE + "/" + DS, NgsiLdContextUrls.datasetBase(BASE + "/", DS));
  }

  @Test
  void datasetBase_withADatasetIdThatIsNoUuid_isRejected() {
    for (String id :
        Arrays.asList(null, "", "..", "../x", DS + "/..", "1-1-1-1-1", DS + " ", "x.*|urn")) {
      assertFalse(NgsiLdContextUrls.isDatasetId(id), String.valueOf(id));
      assertThrows(
          IllegalArgumentException.class,
          () -> NgsiLdContextUrls.datasetBase(BASE, id),
          String.valueOf(id));
    }
    assertTrue(NgsiLdContextUrls.isDatasetId(DS.toUpperCase(java.util.Locale.ROOT)));
  }

  @Test
  void contextUrl_withAnInvalidContextId_isRejected() {
    assertThrows(
        IllegalArgumentException.class,
        () -> NgsiLdContextUrls.contextUrl(BASE, DS, ELEMENT, "../Spot"));
    assertThrows(
        IllegalArgumentException.class,
        () -> NgsiLdContextUrls.contextUrl(BASE, DS, "urn:x", "ParkingSpot"));
  }

  @Test
  void datasetBase_withABlankBase_isRejected() {
    assertThrows(IllegalArgumentException.class, () -> NgsiLdContextUrls.datasetBase(" ", DS));
    assertThrows(IllegalArgumentException.class, () -> NgsiLdContextUrls.datasetBase(null, DS));
  }
}
