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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EntityCleanupTest {

  @Test
  void keepsTheTypeAsTermOrAsIriEndingWithTheTerm() {
    Set<String> kept = Set.of("Device");
    assertTrue(EntityCleanup.kept("Device", kept));
    assertTrue(EntityCleanup.kept("https://smartdatamodels.org/dataModel.Device/Device", kept));
    assertTrue(EntityCleanup.kept("https://example.org/vocab#Device", kept));
  }

  @Test
  void deletesOtherTypesAndTypesThatOnlyEndWithTheName() {
    Set<String> kept = Set.of("Device");
    assertFalse(EntityCleanup.kept("WeatherObserved", kept));
    assertFalse(EntityCleanup.kept("https://example.org/SmartDevice", kept));
    assertFalse(EntityCleanup.kept("Device", Set.of()));
  }

  /** G-1: an entity with several types stays when at least one of them is kept. */
  @Test
  void keepsAMultiTypedEntityWhenOneTypeIsKept() {
    Set<String> kept = Set.of("ParkingSpot", "ParkingSite");
    assertTrue(EntityCleanup.kept(List.of("ParkingSpot", "ParkingSite"), kept));
    assertTrue(EntityCleanup.kept(List.of("https://example.org/old#Old", "ParkingSite"), kept));
    assertTrue(EntityCleanup.kept(List.of("https://example.org/ctx#ParkingSpot"), kept));
  }

  @Test
  void deletesAMultiTypedEntityOnlyWhenNoTypeIsKept() {
    Set<String> kept = Set.of("ParkingSite");
    assertFalse(EntityCleanup.kept(List.of("ParkingSpot", "https://example.org/old#Old"), kept));
  }

  /** PRUNE deletes only what it can attribute to a removed type. */
  @Test
  void keepsAnEntityWhoseTypeCannotBeRead() {
    Set<String> kept = Set.of("Device");
    assertTrue(EntityCleanup.kept(null, kept));
    assertTrue(EntityCleanup.kept(List.of(), kept));
    assertTrue(EntityCleanup.kept(Map.of("@id", "x"), kept));
    assertTrue(EntityCleanup.kept(List.of(Map.of("@id", "x")), kept));
  }
}
