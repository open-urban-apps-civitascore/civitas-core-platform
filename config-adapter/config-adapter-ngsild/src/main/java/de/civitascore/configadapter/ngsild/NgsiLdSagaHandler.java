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

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.configuration.AdapterConfig;
import de.civitascore.configadapter.model.dataset.ApiStandards;
import de.civitascore.configadapter.model.dataset.NamedApi;
import de.civitascore.configadapter.model.dataset.NgsiLdContextId;
import de.civitascore.configadapter.model.dataset.NgsiLdContextUrls;
import de.civitascore.configadapter.model.dataset.NgsiLdIds;
import de.civitascore.configadapter.model.dataset.NgsiLdSinks;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.owasp.encoder.Encode;

/**
 * Saga command handler for the NGSI-LD storage of a dataset (adapter {@code ngsild}). All datasets
 * share the default tenant of Scorpio; the dataset is part of every entity and subscription ID.
 *
 * <ul>
 *   <li>{@code PROVISION} (create saga, that is release, before the route, D13): checks that
 *       Scorpio is reachable and writes the {@code @context} documents of the dataset to the
 *       context backend ({@link ContextStoreClient}, D11, D12). It deletes the folder of the
 *       dataset first and then writes one document for each {@code NGSI_LD} sink of the payload, so
 *       the folder holds exactly the documents of this release and a repeated step gives the same
 *       result. Its compensation deletes the folder, never data in Scorpio. When no {@code NGSI_LD}
 *       named API of the payload has {@code subscriptionsEnabled} true, it pauses every active
 *       subscription of the dataset like {@code PAUSE} (AC-56). When the switch is on, it changes
 *       no subscription; the next {@code RECONCILE} resumes the ones the platform paused.
 *   <li>{@code PAUSE} (unrelease saga): deactivates every active subscription of the dataset and
 *       marks it as paused by the platform, and deletes the folder of the dataset in the context
 *       backend. The data stays.
 *   <li>{@code PAUSE_SUBSCRIPTIONS} (unrelease saga, instead of {@code PAUSE} when an earlier step
 *       failed): pauses the subscriptions like {@code PAUSE} but keeps the folder, because the
 *       Dataset stays released and its route can still serve requests (D11 point 4, K-1).
 *   <li>{@code PRUNE} (create saga, after {@code PROVISION}, only for a dataset with an {@code
 *       NGSI_LD} data sink): deletes the entities and the history of entity types the dataset no
 *       longer has an {@code NGSI_LD} data sink for, for example after a change of the entity type
 *       (AC-37). Subscriptions stay. Without an {@code NGSI_LD} sink in the payload it deletes
 *       nothing.
 *   <li>{@code UNPROVISION} (delete saga): deletes the subscriptions, the entities and their
 *       history of the dataset, and its folder in the context backend. Best effort and idempotent.
 *   <li>{@code RECONCILE} (timer, no dataset): see {@link SubscriptionReconciler} and {@link
 *       ContextReconciler}.
 * </ul>
 */
// One method per operation plus the focused delete helpers — the count is inherent to a
// per-operation dispatch handler.
@SuppressWarnings("PMD.TooManyMethods")
public class NgsiLdSagaHandler extends AbstractSagaCommandHandler {

  static final String ADAPTER_NAME = "ngsild";

  private static final String COMPENSATE_TYPE = "COMPENSATE_STEP";

  private final Clock clock;
  private NgsiLdSettings settings;

  /** No-arg constructor for ServiceLoader discovery. Call {@link #initialize} before use. */
  public NgsiLdSagaHandler() {
    this(Clock.systemUTC());
  }

  /** Test seam: a fixed clock for the expiry of subscriptions and the age of context folders. */
  NgsiLdSagaHandler(Clock clock) {
    super(ADAPTER_NAME);
    this.clock = clock;
  }

  @Override
  protected void doInitialize(AdapterConfig config) {
    this.settings = NgsiLdSettings.from(config);
    log.info(
        "NGSI-LD integration on: scorpio={}, user context={}, dataset state={}, history={},"
            + " context store={}, context reconcile grace={}",
        Encode.forJava(settings.scorpioUrl()),
        Encode.forJava(settings.userContextUrl()),
        Encode.forJava(settings.datasetStateUrl()),
        settings.historyEnabled(),
        Encode.forJava(settings.contextStore().url()),
        settings.contextReconcileGrace());
  }

  @Override
  protected SagaCommandResult doHandle(SagaCommandMessage command) {
    boolean compensation = COMPENSATE_TYPE.equals(command.type());
    return switch (command.operation()) {
      case "PROVISION" -> provision(command);
      case "PRUNE" -> prune(command);
      case "PAUSE" -> pause(command);
      case "PAUSE_SUBSCRIPTIONS" -> pauseKeepingContexts(command);
      case "UNPROVISION" -> compensation ? compensateProvision(command) : unprovision(command);
      case "RECONCILE" -> reconcile(command);
      default -> unknownOperation(command);
    };
  }

  private SagaCommandResult provision(SagaCommandMessage command) {
    String datasetId = datasetId(command);
    ScorpioClient scorpio = scorpio();
    scorpio.checkReachable();
    log.info(
        "NGSI-LD broker reachable for dataset {}, saga={}",
        Encode.forJava(datasetId),
        Encode.forJava(command.sagaId()));
    int written = writeContexts(command, datasetId);
    log.info(
        "NGSI-LD dataset {}: {} @context document(s) written, saga={}",
        Encode.forJava(datasetId),
        written,
        Encode.forJava(command.sagaId()));
    if (!subscriptionsEnabled(command)) {
      int paused = pauseSubscriptions(scorpio, datasetId);
      log.info(
          "NGSI-LD dataset {}: subscriptions off, {} subscription(s) paused, saga={}",
          Encode.forJava(datasetId),
          paused,
          Encode.forJava(command.sagaId()));
    }
    return SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
  }

  /**
   * Whether at least one {@code NGSI_LD} named API of the payload has the switch "Enable
   * subscriptions" on (AC-55). A payload without named APIs or without the flag has it off.
   */
  private static boolean subscriptionsEnabled(SagaCommandMessage command) {
    return command.payload().get("namedApis") instanceof List<?> namedApis
        && namedApis.stream()
            .anyMatch(
                item ->
                    item instanceof Map<?, ?> api
                        && api.get("standard") instanceof String standard
                        && ApiStandards.NGSI_LD.equalsIgnoreCase(standard)
                        && NamedApi.subscriptionsEnabled(api));
  }

  /**
   * Pauses every active subscription of the dataset with the platform marker, so that it sends no
   * notifications (AC-56). A failure of one subscription does not stop the others; at the end the
   * failures fail the step. The compensation of PROVISION does not resume them: a paused
   * subscription is the secure state, and RECONCILE resumes it when the switch is on again.
   *
   * @return the number of paused subscriptions
   */
  private int pauseSubscriptions(ScorpioClient scorpio, String datasetId) {
    List<Map<String, Object>> active =
        SubscriptionReconciler.activeOfDataset(scorpio.subscriptions(), datasetId);
    Failures failures = new Failures();
    for (Map<String, Object> subscription : active) {
      failures.run(
          () -> scorpio.patchSubscription(subscription, Subscriptions.pausePatch(subscription)));
    }
    failures.throwIfAny("Pause of the NGSI-LD subscriptions of dataset " + datasetId);
    return active.size();
  }

  /**
   * Writes the {@code @context} documents of the dataset (C13): deletes the folder first, so that
   * no document of an earlier release stays, then writes one document for each {@code NGSI_LD}
   * sink. The payload is parsed completely, so a sink without a document fails the step before any
   * write.
   *
   * @return the number of written documents
   */
  private int writeContexts(SagaCommandMessage command, String datasetId) {
    List<NgsiLdSinks.Sink> sinks = NgsiLdSinks.from(command.payload(), true).sinks();
    ContextStoreClient store = store();
    store.deleteFolder(datasetId);
    for (NgsiLdSinks.Sink sink : sinks) {
      store.put(datasetId, new NgsiLdContextId(sink.element(), sink.entityType()), sink.context());
    }
    return sinks.size();
  }

  /**
   * PROVISION created only the folder in the context backend, so its compensation deletes the
   * folder (idempotent) — never the dataset's data in Scorpio.
   */
  private SagaCommandResult compensateProvision(SagaCommandMessage command) {
    String datasetId = datasetId(command);
    boolean deleted = store().deleteFolder(datasetId);
    log.info(
        "NGSI-LD PROVISION compensated: @context folder of dataset {} {}, saga={}",
        Encode.forJava(datasetId),
        deleted ? "deleted" : "already absent",
        Encode.forJava(command.sagaId()));
    return SagaCommandResult.compensationSuccess(command.sagaId(), command.stepId());
  }

  /** Pauses the subscriptions and deletes the folder; runs both parts, then reports failures. */
  private SagaCommandResult pause(SagaCommandMessage command) {
    String datasetId = datasetId(command);
    Failures failures = new Failures();
    failures.run(
        () -> {
          ScorpioClient scorpio = scorpio();
          List<Map<String, Object>> active =
              SubscriptionReconciler.activeOfDataset(scorpio.subscriptions(), datasetId);
          for (Map<String, Object> subscription : active) {
            scorpio.patchSubscription(subscription, Subscriptions.pausePatch(subscription));
          }
          log.info(
              "NGSI-LD dataset {}: {} subscription(s) paused, saga={}",
              Encode.forJava(datasetId),
              active.size(),
              Encode.forJava(command.sagaId()));
        });
    failures.run(() -> deleteContexts(datasetId, command.sagaId()));
    failures.throwIfAny("Unrelease of the NGSI-LD dataset " + datasetId);
    return SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
  }

  /**
   * Pauses the subscriptions and keeps the folder: an earlier unrelease step failed, so the Dataset
   * stays released (D11 point 4).
   */
  private SagaCommandResult pauseKeepingContexts(SagaCommandMessage command) {
    String datasetId = datasetId(command);
    int paused = pauseSubscriptions(scorpio(), datasetId);
    log.warn(
        "NGSI-LD dataset {}: {} subscription(s) paused, @context folder kept because an earlier"
            + " unrelease step failed, saga={}",
        Encode.forJava(datasetId),
        paused,
        Encode.forJava(command.sagaId()));
    return SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
  }

  private void deleteContexts(String datasetId, String sagaId) {
    boolean deleted = store().deleteFolder(datasetId);
    log.info(
        "NGSI-LD dataset {}: @context folder {}, saga={}",
        Encode.forJava(datasetId),
        deleted ? "deleted" : "already absent",
        Encode.forJava(sagaId));
  }

  private SagaCommandResult prune(SagaCommandMessage command) {
    String datasetId = datasetId(command);
    List<String> types = NgsiLdSinks.from(command.payload(), false).entityTypes();
    if (types.isEmpty()) {
      // An empty set would delete everything; the saga gate makes this case unexpected.
      log.warn(
          "NGSI-LD PRUNE for dataset {} without NGSI_LD data sink: nothing deleted, saga={}",
          Encode.forJava(datasetId),
          Encode.forJava(command.sagaId()));
    } else {
      int deleted = new EntityCleanup(scorpio()).deleteExcept(datasetId, Set.copyOf(types));
      log.info(
          "NGSI-LD dataset {}: {} entity(ies) or histories of removed types deleted, saga={}",
          Encode.forJava(datasetId),
          deleted,
          Encode.forJava(command.sagaId()));
    }
    return SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
  }

  private SagaCommandResult unprovision(SagaCommandMessage command) {
    String datasetId = datasetId(command);
    removeAll(scorpio(), datasetId, command.sagaId());
    log.info(
        "NGSI-LD data of dataset {} removed, saga={}",
        Encode.forJava(datasetId),
        Encode.forJava(command.sagaId()));
    return SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
  }

  /**
   * Deletes subscriptions, entities, history and the {@code @context} folder; runs every part, then
   * reports the failures.
   */
  private void removeAll(ScorpioClient scorpio, String datasetId, String sagaId) {
    Failures failures = new Failures();
    failures.run(() -> deleteSubscriptions(scorpio, datasetId));
    failures.run(() -> new EntityCleanup(scorpio).deleteExcept(datasetId, Set.of()));
    failures.run(() -> deleteContexts(datasetId, sagaId));
    failures.throwIfAny("Removal of the NGSI-LD data of dataset " + datasetId);
  }

  /**
   * Reconciles the subscriptions and the {@code @context} folders (D14). The two parts run
   * independently: a failure of one does not stop the other; at the end every failure fails the
   * step.
   */
  private SagaCommandResult reconcile(SagaCommandMessage command) {
    AuthzClient authz = authz();
    Map<String, Object> counts = new HashMap<>();
    Failures failures = new Failures();
    failures.run(
        () -> {
          SubscriptionReconciler.Result result =
              new SubscriptionReconciler(scorpio(), authz, clock).run();
          counts.putAll(result.toMap());
          if (result.failed() > 0) {
            throw new IllegalStateException(result.failed() + " subscription(s) failed, " + result);
          }
        });
    failures.run(
        () -> {
          ContextReconciler.Result result =
              new ContextReconciler(store(), authz, clock, settings.contextReconcileGrace()).run();
          counts.putAll(result.toMap());
          if (result.failed() > 0) {
            throw new IllegalStateException(
                result.failed() + " @context folder(s) failed, " + result);
          }
        });
    failures.throwIfAny("RECONCILE");
    return SagaCommandResult.success(command.sagaId(), command.stepId(), counts, Map.of());
  }

  private static void deleteSubscriptions(ScorpioClient scorpio, String datasetId) {
    String prefix = NgsiLdIds.subscriptionPrefix(datasetId);
    for (Map<String, Object> subscription : scorpio.subscriptions()) {
      String id = Subscriptions.idOf(subscription);
      if (id != null && id.startsWith(prefix)) {
        scorpio.deleteSubscription(id);
      }
    }
  }

  private static String datasetId(SagaCommandMessage command) {
    // The dataset ID becomes part of IDs, regular expressions and URL paths: a UUID only.
    return NgsiLdContextUrls.requireDatasetId(requireString(command, "datasetId"));
  }

  private ScorpioClient scorpio() {
    return new ScorpioClient(
        this::client,
        settings.scorpioUrl(),
        settings.historyEnabled(),
        settings.contextInternalBase());
  }

  private ContextStoreClient store() {
    return new ContextStoreClient(this::client, settings.contextStore());
  }

  private AuthzClient authz() {
    return new AuthzClient(this::client, settings.userContextUrl(), settings.datasetStateUrl());
  }

  /** Runs every part and keeps the failures, so one failing part does not stop the others. */
  private final class Failures {
    private final List<RuntimeException> errors = new ArrayList<>();

    // Best effort: a failing part must not stop the following parts.
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    void run(Runnable part) {
      try {
        part.run();
      } catch (RuntimeException e) {
        log.warn("NGSI-LD part failed: {}", Encode.forJava(String.valueOf(e.getMessage())));
        errors.add(e);
      }
    }

    void throwIfAny(String operation) {
      if (errors.isEmpty()) {
        return;
      }
      StringBuilder message = new StringBuilder(operation).append(" incomplete:");
      for (RuntimeException error : errors) {
        message.append(' ').append(error.getMessage()).append(';');
      }
      IllegalStateException failure = new IllegalStateException(message.toString());
      errors.forEach(failure::addSuppressed);
      throw failure;
    }
  }
}
