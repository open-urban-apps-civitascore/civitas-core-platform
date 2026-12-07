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

import de.civitascore.configadapter.model.dataset.NgsiLdContextUrls;
import de.civitascore.configadapter.ngsild.AuthzClient.DatasetState;
import de.civitascore.configadapter.ngsild.ContextStoreClient.Folder;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.owasp.encoder.Encode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * RECONCILE of the context backend (spec D14): deletes the folder of each Dataset that is not
 * released or that the authz-repository does not know. It cannot write missing documents, because
 * it has no source for them; a lost document is repaired by unrelease and release.
 *
 * <ul>
 *   <li>Folder name is no UUID → not touched (not written by the platform).
 *   <li>Dataset unknown (404) → delete.
 *   <li>Dataset status is not {@code AVAILABLE} (the released status, as for the subscriptions) →
 *       delete, unless a saga of the Dataset runs: an unrelease sets the status at once and removes
 *       the folder itself, after the wait for running writes.
 *   <li>Dataset released, or the state has no status → keep. Without a status the run cannot
 *       decide, and a deleted folder of a released Dataset breaks its writes.
 *   <li>Folder younger than the grace period, or without a modification time → keep (D17). The
 *       authz-repository can show a Dataset as not released for a short time after {@code
 *       PROVISION} wrote its folder (restart, Kafka lag). {@code PROVISION} writes the folder again
 *       on each release, so its modification time is the time of the last release.
 * </ul>
 *
 * <p>A failure of one folder (authz-repository error, delete error) does not stop the others.
 */
final class ContextReconciler {

  private static final Logger LOG = LoggerFactory.getLogger(ContextReconciler.class);

  private final ContextStoreClient store;
  private final AuthzClient authz;
  private final Clock clock;
  private final Duration grace;

  /** The counts of one run. */
  record Result(int checked, int deleted, int failed) {
    Map<String, Object> toMap() {
      return Map.of(
          "contextFoldersChecked",
          checked,
          "contextFoldersDeleted",
          deleted,
          "contextFoldersFailed",
          failed);
    }
  }

  ContextReconciler(ContextStoreClient store, AuthzClient authz, Clock clock, Duration grace) {
    this.store = store;
    this.authz = authz;
    this.clock = clock;
    this.grace = grace;
  }

  /**
   * Whether the folder of a Dataset in this state is deleted.
   *
   * @param dataset the state; empty if the Dataset does not exist
   */
  static boolean delete(Optional<DatasetState> dataset) {
    return dataset.isEmpty()
        || Boolean.FALSE.equals(dataset.get().released())
            && Boolean.FALSE.equals(dataset.get().sagaInFlight());
  }

  // One folder must not stop the run: the next folders and the next run repeat the work.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  Result run() {
    int checked = 0;
    int deleted = 0;
    int failed = 0;
    Instant oldest = clock.instant().minus(grace);
    for (Folder entry : store.folders()) {
      String folder = entry.name();
      if (!NgsiLdContextUrls.isDatasetId(folder)) {
        continue;
      }
      checked++;
      if (entry.modified().isEmpty() || entry.modified().get().isAfter(oldest)) {
        // D17: no lookup; the folder may belong to a release that authz does not show yet.
        LOG.debug(
            "NGSI-LD @context folder of dataset {} kept: younger than {} or no modification time",
            folder,
            grace);
        continue;
      }
      try {
        if (delete(authz.datasetState(folder))) {
          store.deleteFolder(folder);
          deleted++;
          LOG.info("NGSI-LD @context folder of dataset {} deleted: not released", folder);
        }
      } catch (RuntimeException e) {
        failed++;
        LOG.warn(
            "Reconcile of the NGSI-LD @context folder of dataset {} failed: {}",
            folder,
            Encode.forJava(String.valueOf(e.getMessage())));
      }
    }
    Result result = new Result(checked, deleted, failed);
    LOG.info("NGSI-LD @context folders reconciled: {}", result);
    return result;
  }
}
