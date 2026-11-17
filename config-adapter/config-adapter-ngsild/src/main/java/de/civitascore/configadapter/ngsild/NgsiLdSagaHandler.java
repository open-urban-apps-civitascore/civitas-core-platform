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
import de.civitascore.configadapter.model.dataset.NgsiLdContextId;
import de.civitascore.configadapter.model.dataset.NgsiLdContextUrls;
import de.civitascore.configadapter.model.dataset.NgsiLdIds;
import de.civitascore.configadapter.model.dataset.NgsiLdSinks;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.owasp.encoder.Encode;

/**
 * Saga command handler for the NGSI-LD storage of a dataset (adapter {@code ngsild}). Each dataset
 * is one Scorpio tenant: every request carries {@code NGSILD-Tenant: <datasetId>}.
 *
 * <ul>
 *   <li>{@code PROVISION} (create saga, that is release, before the route, D13): checks that
 *       Scorpio is reachable in the tenant of the dataset, which creates the tenant, and writes the
 *       {@code @context} documents of the dataset to the context backend ({@link
 *       ContextStoreClient}, D11, D12). It deletes the folder of the dataset first and then writes
 *       one document for each {@code NGSI_LD} sink of the payload, so the folder holds exactly the
 *       documents of this release and a repeated step gives the same result. Its compensation
 *       deletes the folder, never data in Scorpio. When the {@code NGSI_LD} named API of the
 *       payload does not have {@code subscriptionsEnabled} true, it deletes every subscription of
 *       the dataset (AC-56). Else it deletes the subscriptions whose target the allowlist of the
 *       API no longer allows, and those made through an API with another slug.
 *   <li>{@code REMOVE_CONTEXTS} (unrelease saga): deletes the folder of the dataset in the context
 *       backend. Data and subscriptions stay: without the route and the Pipelines, the data does
 *       not change and no notification fires.
 *   <li>{@code PRUNE} (create saga, after {@code PROVISION}, only for a dataset with an {@code
 *       NGSI_LD} data sink): deletes the entities and the history of entity types the dataset no
 *       longer has an {@code NGSI_LD} data sink for, for example after a change of the entity type
 *       (AC-37). Subscriptions stay. Without an {@code NGSI_LD} sink in the payload it deletes
 *       nothing.
 *   <li>{@code UNPROVISION} (delete saga, and create saga once the last {@code NGSI_LD} sink of the
 *       dataset is removed): deletes the subscriptions, the entities and their history of the
 *       dataset, and its folder in the context backend. Best effort and idempotent. The empty
 *       tenant stays; Scorpio has no API to delete it.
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

  /** Trigger field: the slug of the NGSI-LD API at the last release, recorded by the portal. */
  private static final String RELEASED_SLUG = "releasedNgsiLdSlug";

  /** Result field of {@code PROVISION}: the slug of the released NGSI-LD API. */
  private static final String RESULT_SLUG = "ngsiLdSlug";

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
      case "REMOVE_CONTEXTS" -> removeContexts(command);
      case "UNPROVISION" -> compensation ? compensateProvision(command) : unprovision(command);
      case "RECONCILE" -> reconcile(command);
      default -> unknownOperation(command);
    };
  }

  private SagaCommandResult provision(SagaCommandMessage command) {
    String datasetId = datasetId(command);
    ScorpioClient scorpio = scorpio(datasetId);
    scorpio.checkReachable();
    log.info(
        "NGSI-LD broker reachable for dataset {}, saga={}",
        Encode.forJava(datasetId),
        Encode.forJava(command.sagaId()));
    Set<String> contexts = writeContexts(command, datasetId);
    log.info(
        "NGSI-LD dataset {}: {} @context document(s) written, saga={}",
        Encode.forJava(datasetId),
        contexts.size(),
        Encode.forJava(command.sagaId()));
    SubscriptionSettings subscriptions = SubscriptionSettings.fromPayload(command.payload());
    boolean slugChanged =
        command.payload().get(RELEASED_SLUG) instanceof String released
            && !released.equals(subscriptions.slug());
    int deleted =
        deleteSubscriptions(
            scorpio,
            subscription ->
                deletion(subscription, datasetId, subscriptions, slugChanged, contexts));
    log.info(
        "NGSI-LD dataset {}: {} subscription(s) deleted, saga={}",
        Encode.forJava(datasetId),
        deleted,
        Encode.forJava(command.sagaId()));
    Map<String, Object> result =
        subscriptions.slug() != null ? Map.of(RESULT_SLUG, subscriptions.slug()) : Map.of();
    return SagaCommandResult.success(command.sagaId(), command.stepId(), result, Map.of());
  }

  /**
   * The rule that deletes a subscription at the release, or empty. With subscriptions off, every
   * subscription goes. Otherwise only subscriptions that clients made through the platform: all of
   * them when the API has another slug than at the last release, else those that the settings no
   * longer allow, and those whose {@code @context} this release does not write (a new Data
   * structure version or another entity type). Such a context answers 404, and the broker cannot
   * change the context of a subscription.
   *
   * @param contexts the context IDs that this release writes
   */
  private static Optional<String> deletion(
      Map<String, Object> subscription,
      String datasetId,
      SubscriptionSettings settings,
      boolean slugChanged,
      Set<String> contexts) {
    if (settings.off()) {
      return settings.deletion(subscription, datasetId);
    }
    if (NgsiLdIds.parseSubscriptionId(Subscriptions.idOf(subscription)).isEmpty()) {
      return Optional.empty();
    }
    if (slugChanged) {
      return Optional.of("API path changed");
    }
    return settings
        .deletion(subscription, datasetId)
        .or(() ->
            SubscriptionSettings.contextIdOf(subscription, datasetId)
                .filter(id -> !contexts.contains(id))
                .map(id -> "@context no longer of the dataset"));
  }

  /**
   * Writes the {@code @context} documents of the dataset (C13): deletes the folder first, so that
   * no document of an earlier release stays, then writes one document for each {@code NGSI_LD}
   * sink. The payload is parsed completely, so a sink without a document fails the step before any
   * write.
   *
   * @return the IDs of the written documents
   */
  private Set<String> writeContexts(SagaCommandMessage command, String datasetId) {
    List<NgsiLdSinks.Sink> sinks = NgsiLdSinks.from(command.payload(), true).sinks();
    ContextStoreClient store = store();
    store.deleteFolder(datasetId);
    List<String> written = new ArrayList<>();
    for (NgsiLdSinks.Sink sink : sinks) {
      store.put(datasetId, new NgsiLdContextId(sink.element(), sink.entityType()), sink.context());
      written.add(NgsiLdContextId.of(sink.element(), sink.entityType()));
    }
    return Set.copyOf(written);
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

  /** Deletes the folder of the dataset in the context backend; data and subscriptions stay. */
  private SagaCommandResult removeContexts(SagaCommandMessage command) {
    deleteContexts(datasetId(command), command.sagaId());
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
      int deleted = new EntityCleanup(scorpio(datasetId)).deleteExcept(Set.copyOf(types));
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
    removeAll(scorpio(datasetId), datasetId, command.sagaId());
    log.info(
        "NGSI-LD data of dataset {} removed, saga={}",
        Encode.forJava(datasetId),
        Encode.forJava(command.sagaId()));
    return SagaCommandResult.success(command.sagaId(), command.stepId(), Map.of(), Map.of());
  }

  /**
   * Deletes subscriptions, entities, history and the {@code @context} folder; runs every part, then
   * reports the failures. The empty tenant stays: Scorpio has no API to delete a tenant.
   */
  private void removeAll(ScorpioClient scorpio, String datasetId, String sagaId) {
    Failures failures = new Failures();
    failures.run(() ->
        deleteSubscriptions(
            scorpio, subscription -> Optional.of("NGSI-LD data of the dataset removed")));
    failures.run(() -> new EntityCleanup(scorpio).deleteExcept(Set.of()));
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
    failures.run(() -> {
      SubscriptionReconciler.Result result =
          new SubscriptionReconciler(this::releasedDatasets, this::scorpio, authz, clock).run();
      counts.putAll(result.toMap());
      if (result.failed() > 0) {
        throw new IllegalStateException(result.failed() + " subscription(s) failed, " + result);
      }
    });
    failures.run(() -> {
      ContextReconciler.Result result =
          new ContextReconciler(store(), authz, clock, settings.contextReconcileGrace()).run();
      counts.putAll(result.toMap());
      if (result.failed() > 0) {
        throw new IllegalStateException(result.failed() + " @context folder(s) failed, " + result);
      }
    });
    failures.throwIfAny("RECONCILE");
    return SagaCommandResult.success(command.sagaId(), command.stepId(), counts, Map.of());
  }

  /**
   * Deletes each subscription that {@code rule} selects and logs it with the rule. A failure of one
   * subscription does not stop the others; at the end the failures fail the step.
   *
   * @return the number of deleted subscriptions
   */
  private int deleteSubscriptions(
      ScorpioClient scorpio, Function<Map<String, Object>, Optional<String>> rule) {
    int[] deleted = {0};
    Failures failures = new Failures();
    for (Map<String, Object> subscription : scorpio.subscriptions()) {
      String id = Subscriptions.idOf(subscription);
      Optional<String> reason = id != null ? rule.apply(subscription) : Optional.empty();
      if (reason.isPresent()) {
        failures.run(() -> {
          if (scorpio.deleteSubscription(id)) {
            deleted[0]++;
            log.info(
                "NGSI-LD subscription {} deleted: {}",
                Encode.forJava(Subscriptions.masked(id)),
                reason.get());
          }
        });
      }
    }
    failures.throwIfAny("Deletion of the NGSI-LD subscriptions");
    return deleted[0];
  }

  /**
   * The datasets whose subscriptions RECONCILE visits: the folders of the context backend, one for
   * each released dataset with an NGSI-LD storage.
   */
  private List<String> releasedDatasets() {
    return store().folders().stream()
        .map(ContextStoreClient.Folder::name)
        .filter(NgsiLdContextUrls::isDatasetId)
        .toList();
  }

  private static String datasetId(SagaCommandMessage command) {
    // The dataset ID is the broker tenant and a URL path segment: a UUID only.
    return NgsiLdContextUrls.requireDatasetId(requireString(command, "datasetId"));
  }

  private ScorpioClient scorpio(String datasetId) {
    return new ScorpioClient(
        this::client, settings.scorpioUrl(), datasetId, settings.historyEnabled());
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
