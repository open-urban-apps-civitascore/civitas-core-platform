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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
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

  /**
   * L-02: Scorpio keeps no stable order over pages when timestamps are equal. One read of all pages
   * then misses some IDs; the cleanup repeats until nothing of a removed type remains.
   */
  @Test
  void deletesEveryEntityAlsoWhenThePageOrderChangesBetweenCalls() {
    UnstableScorpio scorpio = new UnstableScorpio(false);
    for (int i = 0; i < 2500; i++) {
      scorpio.entities.put("urn:ngsi-ld:Old:" + i, "Old");
    }
    for (int i = 0; i < 600; i++) {
      scorpio.entities.put("urn:ngsi-ld:Device:" + i, "Device");
    }

    int deleted = new EntityCleanup(scorpio).deleteExcept(Set.of("Device"));

    assertEquals(2500, deleted);
    assertEquals(600, scorpio.entities.size());
    assertTrue(scorpio.entities.values().stream().allMatch("Device"::equals));
    assertTrue(scorpio.passes > 1, "the first read misses IDs: " + scorpio.passes);
  }

  @Test
  void failsWhenEntitiesRemainAfterTheLastPass() {
    UnstableScorpio scorpio = new UnstableScorpio(true);
    scorpio.entities.put("urn:ngsi-ld:Old:1", "Old");

    EntityCleanup cleanup = new EntityCleanup(scorpio);

    assertThrows(SagaApiException.class, () -> cleanup.deleteExcept(Set.of()));
    assertEquals(EntityCleanup.MAX_PASSES, scorpio.passes);
  }

  /** A Scorpio tenant that returns its entities in a new order for every page request. */
  private static final class UnstableScorpio extends ScorpioClient {
    final Map<String, String> entities = new LinkedHashMap<>();
    private final Random random = new Random(42);
    private final boolean ignoreDeletes;
    int passes;

    UnstableScorpio(boolean ignoreDeletes) {
      super(() -> null, "http://scorpio", "0b6f1c6e-3c1a-4e7b-9a55-2f0c8d1e4a10", false);
      this.ignoreDeletes = ignoreDeletes;
    }

    @Override
    Optional<List<Map<String, Object>>> entities(int offset) {
      if (offset == 0) {
        passes++;
      }
      List<String> ids = new ArrayList<>(entities.keySet());
      Collections.shuffle(ids, random);
      List<Map<String, Object>> page = new ArrayList<>();
      for (String id :
          ids.subList(Math.min(offset, ids.size()), Math.min(offset + PAGE_SIZE, ids.size()))) {
        page.add(Map.of("id", id, "type", entities.get(id)));
      }
      return Optional.of(page);
    }

    @Override
    Optional<List<Map<String, Object>>> temporalEntities(int offset) {
      return Optional.empty();
    }

    @Override
    void deleteEntities(List<String> ids) {
      if (!ignoreDeletes) {
        ids.forEach(entities::remove);
      }
    }

    @Override
    boolean deleteTemporalEntity(String id) {
      return false;
    }
  }
}
