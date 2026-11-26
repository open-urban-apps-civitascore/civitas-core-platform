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

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Deletes the entities of a dataset, and their history, whose type is not kept. The client works in
 * the tenant of the dataset, so every entity it finds is one of the dataset. The types come from
 * Scorpio and not from the payload: first with a query without type ({@code POST
 * /entityOperations/query} with an {@code idPattern} for every ID); if Scorpio rejects it, per type
 * of {@code GET /types}.
 *
 * <p>The history is also deleted for entities that no longer exist as current entities: their IDs
 * come from the temporal API ({@code POST /temporal/entityOperations/query}). Without a temporal
 * API (history off) this part does nothing.
 *
 * <p>Scorpio returns a type as a full IRI when it is not a term of the core context, so a kept type
 * also matches an IRI that ends with {@code /} or {@code #} and the type name.
 */
final class EntityCleanup {

  /** Passes until the cleanup gives up; one pass normally finds all, the next confirms it. */
  static final int MAX_PASSES = 10;

  private static final int CONFLICT = 409;

  private final ScorpioClient scorpio;

  EntityCleanup(ScorpioClient scorpio) {
    this.scorpio = scorpio;
  }

  /**
   * Deletes every entity of the dataset whose type is not in {@code keptTypes}, and its history; an
   * empty set deletes every entity whose type can be read (see {@link #kept}). Idempotent.
   *
   * <p>Scorpio pages with limit and offset but keeps no stable order when timestamps are equal (for
   * example after a batch write), so one read of all pages can return an ID twice and miss another.
   * The cleanup therefore repeats until a read finds nothing more to delete.
   *
   * @return the number of deleted entities and histories, each ID counted once
   * @throws SagaApiException if entities remain after {@link #MAX_PASSES} passes
   */
  int deleteExcept(Set<String> keptTypes) {
    Set<String> deleted = new HashSet<>();
    for (int pass = 0; pass < MAX_PASSES; pass++) {
      if (!deletePass(keptTypes, deleted)) {
        return deleted.size();
      }
    }
    throw new SagaApiException(
        "Scorpio entities remain after " + MAX_PASSES + " cleanup passes", CONFLICT);
  }

  /**
   * One read of all entities and histories, and the deletion of those whose type is not kept.
   *
   * @return whether the read found something to delete
   */
  private boolean deletePass(Set<String> keptTypes, Set<String> deleted) {
    Set<String> ids = new LinkedHashSet<>(selected(entities(), keptTypes));
    List<String> idList = new ArrayList<>(ids);
    for (int from = 0; from < idList.size(); from += ScorpioClient.PAGE_SIZE) {
      List<String> batch =
          idList.subList(from, Math.min(from + ScorpioClient.PAGE_SIZE, idList.size()));
      for (String id : batch) {
        scorpio.deleteTemporalEntity(id);
      }
      scorpio.deleteEntities(batch);
    }
    Set<String> historyOnly = new LinkedHashSet<>(selected(histories(), keptTypes));
    historyOnly.removeAll(ids);
    for (String id : historyOnly) {
      scorpio.deleteTemporalEntity(id);
    }
    deleted.addAll(ids);
    deleted.addAll(historyOnly);
    return !ids.isEmpty() || !historyOnly.isEmpty();
  }

  /** The IDs whose type is not kept. */
  private static List<String> selected(List<Map<String, Object>> entities, Set<String> keptTypes) {
    List<String> ids = new ArrayList<>();
    for (Map<String, Object> entity : entities) {
      if (entity.get("id") instanceof String id && !kept(entity.get("type"), keptTypes)) {
        ids.add(id);
      }
    }
    return ids;
  }

  /**
   * Whether an entity stays. An entity with several types (NGSI-LD multi-typing, or a type array
   * that an upsert merged) stays when at least one of its types is kept. An entity whose type
   * cannot be read stays too: PRUNE deletes only what it can attribute to a removed type.
   */
  static boolean kept(Object type, Set<String> keptTypes) {
    if (type instanceof String name) {
      return isKeptName(name, keptTypes);
    }
    if (!(type instanceof Collection<?> names)) {
      return true;
    }
    boolean anyName = false;
    for (Object element : names) {
      if (element instanceof String name) {
        anyName = true;
        if (isKeptName(name, keptTypes)) {
          return true;
        }
      }
    }
    return !anyName;
  }

  private static boolean isKeptName(String name, Set<String> keptTypes) {
    for (String kept : keptTypes) {
      if (name.equals(kept) || name.endsWith("/" + kept) || name.endsWith("#" + kept)) {
        return true;
      }
    }
    return false;
  }

  /** All entities of the dataset (ID and type), page by page. */
  private List<Map<String, Object>> entities() {
    List<Map<String, Object>> all = new ArrayList<>();
    for (int offset = 0; ; offset += ScorpioClient.PAGE_SIZE) {
      Optional<List<Map<String, Object>>> page = scorpio.entities(offset);
      if (page.isEmpty()) {
        return entitiesPerType();
      }
      all.addAll(page.get());
      if (page.get().size() < ScorpioClient.PAGE_SIZE) {
        return all;
      }
    }
  }

  /** All entities of the dataset with history (ID and type), page by page; none without history. */
  private List<Map<String, Object>> histories() {
    List<Map<String, Object>> all = new ArrayList<>();
    for (int offset = 0; ; offset += ScorpioClient.PAGE_SIZE) {
      Optional<List<Map<String, Object>>> page = scorpio.temporalEntities(offset);
      if (page.isEmpty()) {
        return all;
      }
      all.addAll(page.get());
      if (page.get().size() < ScorpioClient.PAGE_SIZE) {
        return all;
      }
    }
  }

  /** The fallback when Scorpio rejects a query without type. */
  private List<Map<String, Object>> entitiesPerType() {
    List<Map<String, Object>> all = new ArrayList<>();
    for (String type : scorpio.types()) {
      for (int offset = 0; ; offset += ScorpioClient.PAGE_SIZE) {
        List<Map<String, Object>> page = scorpio.entitiesOfType(type, offset);
        all.addAll(page);
        if (page.size() < ScorpioClient.PAGE_SIZE) {
          break;
        }
      }
    }
    return all;
  }
}
