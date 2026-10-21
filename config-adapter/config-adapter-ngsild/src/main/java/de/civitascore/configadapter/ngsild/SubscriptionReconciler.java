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
import de.civitascore.configadapter.model.dataset.NgsiLdIds.SubscriptionId;
import de.civitascore.configadapter.ngsild.AuthzClient.DatasetState;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.owasp.encoder.Encode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * RECONCILE: brings every client subscription in line with the release state and open data flag of
 * its dataset and with the rights of its owner (spec 11.5, flow 4). The dataset and the owner come
 * from the subscription ID; subscriptions with another ID form are not touched.
 *
 * <ol>
 *   <li>Dataset not released (or deleted) → pause.
 *   <li>Anonymous, and the dataset is no longer open data, or the subscription expired → delete.
 *   <li>No {@code NGSI_LD} named API of the dataset has "Enable subscriptions" on → pause (AC-56).
 *   <li>Owner without {@code DATASET_PAYLOAD_READ} on the dataset → pause.
 *   <li>Paused by the platform, valid again and not expired → resume.
 * </ol>
 *
 * <p>Fail-secure: a fact that cannot be read (authz-repository error, a dataset state without
 * status or without {@code subscriptionsEnabled}) never resumes a subscription. A failure of one
 * subscription does not stop the others.
 */
final class SubscriptionReconciler {

  private static final Logger LOG = LoggerFactory.getLogger(SubscriptionReconciler.class);

  private final ScorpioClient scorpio;
  private final AuthzClient authz;
  private final Clock clock;

  /** What RECONCILE does with one subscription. */
  enum Action {
    NONE,
    PAUSE,
    RESUME,
    DELETE
  }

  /** The counts of one run. */
  record Result(int checked, int paused, int resumed, int deleted, int failed) {
    Map<String, Object> toMap() {
      return Map.of(
          "checked", checked, "paused", paused, "resumed", resumed, "deleted", deleted, "failed",
          failed);
    }
  }

  SubscriptionReconciler(ScorpioClient scorpio, AuthzClient authz, Clock clock) {
    this.scorpio = scorpio;
    this.authz = authz;
    this.clock = clock;
  }

  /**
   * Decides the action for one subscription.
   *
   * @param dataset the state of its dataset; empty if the dataset does not exist
   * @param ownerRights whether the owner has the read Permission; null if unknown or anonymous
   */
  static Action decide(
      Map<String, Object> subscription,
      boolean anonymous,
      Optional<DatasetState> dataset,
      Boolean ownerRights,
      Instant now) {
    boolean active = Subscriptions.isActive(subscription);
    Boolean released = dataset.map(DatasetState::released).orElse(Boolean.FALSE);
    if (Boolean.FALSE.equals(released)) {
      return pauseIfActive(active);
    }
    if (anonymous && anonymousEnded(subscription, dataset.get(), now)) {
      return Action.DELETE;
    }
    if (!dataset.get().subscriptionsEnabled()) {
      // Subscriptions are switched off: pause, and never resume while the switch is off.
      return pauseIfActive(active);
    }
    if (!anonymous && !Boolean.TRUE.equals(ownerRights)) {
      // Unknown rights change nothing; only a known loss pauses.
      return Boolean.FALSE.equals(ownerRights) ? pauseIfActive(active) : Action.NONE;
    }
    return resumeIfPausedByPlatform(subscription, released, active, now);
  }

  /**
   * Resumes only a subscription the platform paused, only for a dataset known released, and only if
   * it has not expired (AC-34).
   */
  private static Action resumeIfPausedByPlatform(
      Map<String, Object> subscription, Boolean released, boolean active, Instant now) {
    return Boolean.TRUE.equals(released)
            && !active
            && Subscriptions.pausedByPlatform(subscription)
            && !Subscriptions.expired(subscription, now)
        ? Action.RESUME
        : Action.NONE;
  }

  private static Action pauseIfActive(boolean active) {
    return active ? Action.PAUSE : Action.NONE;
  }

  /** An anonymous subscription ends with the open data of its dataset, or when it expires. */
  private static boolean anonymousEnded(
      Map<String, Object> subscription, DatasetState dataset, Instant now) {
    return !dataset.openData() || Subscriptions.expired(subscription, now);
  }

  Result run() {
    ReconcileRun run = new ReconcileRun(clock.instant());
    for (Map<String, Object> subscription : scorpio.subscriptions()) {
      String id = Subscriptions.idOf(subscription);
      Optional<SubscriptionId> parsed = NgsiLdIds.parseSubscriptionId(id);
      if (parsed.isPresent()) {
        run.reconcile(id, parsed.get(), subscription);
      }
    }
    Result result = run.result();
    LOG.info("NGSI-LD subscriptions reconciled: {}", result);
    return result;
  }

  /** One run, with the facts read once per dataset and per owner. */
  private final class ReconcileRun {
    private final Instant now;
    private final Map<String, Optional<DatasetState>> datasets = new HashMap<>();
    private final Map<String, Optional<Map<String, Object>>> owners = new HashMap<>();
    private int checked;
    private int paused;
    private int resumed;
    private int deleted;
    private int failed;

    ReconcileRun(Instant now) {
      this.now = now;
    }

    // One subscription must not stop the run: the next ones and the next run repeat the work.
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    void reconcile(String id, SubscriptionId parsed, Map<String, Object> subscription) {
      checked++;
      try {
        Optional<DatasetState> dataset =
            datasets.computeIfAbsent(parsed.datasetId(), authz::datasetState);
        Boolean rights = null;
        // Read the rights of the owner only when they can change the decision.
        if (!parsed.anonymous() && dataset.isPresent() && dataset.get().subscriptionsEnabled()) {
          rights =
              owners
                  .computeIfAbsent(parsed.owner(), authz::userContext)
                  .map(
                      context ->
                          PayloadReadRights.granted(
                              context, parsed.datasetId(), dataset.get().poolId()))
                  .orElse(Boolean.FALSE);
        }
        apply(id, subscription, decide(subscription, parsed.anonymous(), dataset, rights, now));
      } catch (RuntimeException e) {
        failed++;
        LOG.warn(
            "Reconcile of NGSI-LD subscription {} failed: {}",
            Encode.forJava(Subscriptions.masked(id)),
            Encode.forJava(String.valueOf(e.getMessage())));
      }
    }

    private void apply(String id, Map<String, Object> subscription, Action action) {
      switch (action) {
        case PAUSE -> {
          scorpio.patchSubscription(subscription, Subscriptions.pausePatch(subscription));
          paused++;
        }
        case RESUME -> {
          scorpio.patchSubscription(subscription, Subscriptions.resumePatch(subscription));
          resumed++;
        }
        case DELETE -> {
          scorpio.deleteSubscription(id);
          deleted++;
        }
        case NONE -> {
          // valid as it is
        }
      }
      if (action != Action.NONE) {
        LOG.info("NGSI-LD subscription {}: {}", Encode.forJava(Subscriptions.masked(id)), action);
      }
    }

    Result result() {
      return new Result(checked, paused, resumed, deleted, failed);
    }
  }

  /** The subscriptions of a dataset that are active, for PAUSE. */
  static List<Map<String, Object>> activeOfDataset(
      List<Map<String, Object>> subscriptions, String datasetId) {
    String prefix = NgsiLdIds.subscriptionPrefix(datasetId);
    return subscriptions.stream()
        .filter(Subscriptions::isActive)
        .filter(
            subscription -> {
              String id = Subscriptions.idOf(subscription);
              return id != null && id.startsWith(prefix);
            })
        .toList();
  }
}
