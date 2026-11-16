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
import java.util.function.Function;
import java.util.function.Supplier;
import org.owasp.encoder.Encode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * RECONCILE: deletes the client subscriptions that are no longer allowed (spec 11.5, flow 4). Each
 * dataset is one broker tenant; the run visits the datasets that have a folder in the context
 * backend, which are the released datasets with an NGSI-LD storage. The owner comes from the
 * subscription ID; subscriptions with another ID form are not touched. The platform never pauses a
 * subscription: a dataset that is not released has no route and no running Pipeline, so its data
 * does not change and no notification fires.
 *
 * <ol>
 *   <li>The {@code NGSI_LD} named API of the dataset has "Enable subscriptions" off → delete
 *       (AC-56).
 *   <li>No entry of the allowlist of the API allows the notification target → delete.
 *   <li>Made through an API with another slug, that is, through a removed API → delete.
 *   <li>Anonymous, and the dataset is no longer open data, or the subscription expired → delete.
 *   <li>Owner without {@code DATASET_PAYLOAD_READ} on the dataset → delete.
 * </ol>
 *
 * <p>Only a known fact deletes: an authz-repository error, a dataset that does not exist or unknown
 * owner rights change nothing. A dataset state without {@code subscriptionsEnabled} skips rules 1
 * and 5, one without an allowlist rule 2, one without a slug rule 3. A failure of one subscription
 * does not stop the others.
 */
final class SubscriptionReconciler {

  private static final Logger LOG = LoggerFactory.getLogger(SubscriptionReconciler.class);

  private final Supplier<List<String>> datasets;
  private final Function<String, ScorpioClient> scorpio;
  private final AuthzClient authz;
  private final Clock clock;

  /** The counts of one run. */
  record Result(int checked, int deleted, int failed) {
    Map<String, Object> toMap() {
      return Map.of("checked", checked, "deleted", deleted, "failed", failed);
    }
  }

  /**
   * @param datasets the datasets to visit
   * @param scorpio the broker client of a dataset
   */
  SubscriptionReconciler(
      Supplier<List<String>> datasets,
      Function<String, ScorpioClient> scorpio,
      AuthzClient authz,
      Clock clock) {
    this.datasets = datasets;
    this.scorpio = scorpio;
    this.authz = authz;
    this.clock = clock;
  }

  /**
   * The rule by which RECONCILE deletes one subscription, or empty.
   *
   * @param datasetId its dataset
   * @param dataset the state of its dataset; empty if the dataset does not exist
   * @param ownerRights whether the owner has the read Permission; null if unknown or anonymous
   */
  static Optional<String> delete(
      Map<String, Object> subscription,
      String datasetId,
      boolean anonymous,
      Optional<DatasetState> dataset,
      Boolean ownerRights,
      Instant now) {
    if (dataset.isEmpty()) {
      return Optional.empty();
    }
    DatasetState state = dataset.get();
    Optional<String> setting =
        SubscriptionSettings.fromState(state).deletion(subscription, datasetId);
    if (setting.isPresent()) {
      return setting;
    }
    if (anonymous) {
      if (Boolean.FALSE.equals(state.openData())) {
        return Optional.of("dataset no longer open data");
      }
      return Subscriptions.expired(subscription, now) ? Optional.of("expired") : Optional.empty();
    }
    return Boolean.FALSE.equals(ownerRights)
        ? Optional.of("owner without read right")
        : Optional.empty();
  }

  // One dataset must not stop the run: the next datasets and the next run repeat the work.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  Result run() {
    ReconcileRun run = new ReconcileRun(clock.instant());
    for (String datasetId : datasets.get()) {
      try {
        ScorpioClient broker = scorpio.apply(datasetId);
        for (Map<String, Object> subscription : broker.subscriptions()) {
          String id = Subscriptions.idOf(subscription);
          Optional<SubscriptionId> parsed = NgsiLdIds.parseSubscriptionId(id);
          if (parsed.isPresent()) {
            run.reconcile(broker, datasetId, id, parsed.get(), subscription);
          }
        }
      } catch (RuntimeException e) {
        run.failed++;
        LOG.warn(
            "Reconcile of the NGSI-LD subscriptions of dataset {} failed: {}",
            Encode.forJava(datasetId),
            Encode.forJava(String.valueOf(e.getMessage())));
      }
    }
    Result result = run.result();
    LOG.info("NGSI-LD subscriptions reconciled: {}", result);
    return result;
  }

  /** One run, with the facts read once per dataset and per owner. */
  private final class ReconcileRun {
    private final Instant now;
    private final Map<String, Optional<DatasetState>> states = new HashMap<>();
    private final Map<String, Optional<Map<String, Object>>> owners = new HashMap<>();
    private int checked;
    private int deleted;
    private int failed;

    ReconcileRun(Instant now) {
      this.now = now;
    }

    // One subscription must not stop the run: the next ones and the next run repeat the work.
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    void reconcile(
        ScorpioClient broker,
        String datasetId,
        String id,
        SubscriptionId parsed,
        Map<String, Object> subscription) {
      checked++;
      try {
        Optional<DatasetState> dataset = states.computeIfAbsent(datasetId, authz::datasetState);
        Boolean rights = null;
        // Read the rights of the owner only when they can change the decision.
        if (!parsed.anonymous()
            && dataset.isPresent()
            && Boolean.TRUE.equals(dataset.get().subscriptionsEnabled())) {
          rights =
              owners
                  .computeIfAbsent(parsed.owner(), authz::userContext)
                  .map(
                      context ->
                          PayloadReadRights.granted(context, datasetId, dataset.get().poolId()))
                  .orElse(Boolean.FALSE);
        }
        Optional<String> rule =
            delete(subscription, datasetId, parsed.anonymous(), dataset, rights, now);
        if (rule.isPresent()) {
          broker.deleteSubscription(id);
          deleted++;
          LOG.info(
              "NGSI-LD subscription {} deleted: {}",
              Encode.forJava(Subscriptions.masked(id)),
              rule.get());
        }
      } catch (RuntimeException e) {
        failed++;
        LOG.warn(
            "Reconcile of NGSI-LD subscription {} failed: {}",
            Encode.forJava(Subscriptions.masked(id)),
            Encode.forJava(String.valueOf(e.getMessage())));
      }
    }

    Result result() {
      return new Result(checked, deleted, failed);
    }
  }
}
