/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.flowable.common.kafka;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import de.civitascore.configadapter.model.saga.SagaType;
import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.runtime.ProcessInstance;
import org.owasp.encoder.Encode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Kafka consumer that listens for dataset lifecycle trigger events and starts the corresponding
 * Flowable process. Drop-in replacement for the custom orchestrator's {@code SagaTriggerConsumer}.
 *
 * <p>Consumes from {@code de.civitascore.dataset.saga.trigger} and expects the same JSON format:
 * {@code sagaType} (DATASET_CREATE/UPDATE/DELETE), {@code datasetId}, plus trigger payload fields.
 */
public class FlowableTriggerConsumer {

  private static final Logger LOG = LoggerFactory.getLogger(FlowableTriggerConsumer.class);
  static final String TRIGGER_TOPIC = "de.civitascore.dataset.saga.trigger";
  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};
  private static final String DATASINK_TYPE_POSTGIS = "POSTGIS";
  private static final String DATASINK_TYPE_FROST = "FROST";
  private static final String DATASINK_TYPE_NGSI_LD = "NGSI_LD";
  private static final String API_STANDARD_NGSI_LD = "NGSI_LD";
  private static final String SINKS = "datasinks";
  private static final String PENDING_SINKS = "pendingUnprovisionDatasinks";

  private final RuntimeService runtimeService;
  private final HistoryService historyService;
  private final ObjectMapper objectMapper;
  private volatile boolean running;
  private Thread consumerThread;
  private KafkaConsumer<String, byte[]> kafkaConsumer;

  public FlowableTriggerConsumer(RuntimeService runtimeService, HistoryService historyService) {
    this.runtimeService = runtimeService;
    this.historyService = historyService;
    this.objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
  }

  /**
   * Start consuming trigger events in a virtual thread.
   *
   * @param kafkaConsumer the Kafka consumer (caller manages creation and config)
   */
  public void start(KafkaConsumer<String, byte[]> kafkaConsumer) {
    if (running) {
      throw new IllegalStateException("FlowableTriggerConsumer is already running");
    }
    this.kafkaConsumer = kafkaConsumer;
    kafkaConsumer.subscribe(List.of(TRIGGER_TOPIC));
    running = true;
    consumerThread = Thread.ofVirtual().name("flowable-trigger-consumer").start(this::pollLoop);
    LOG.info("FlowableTriggerConsumer started, subscribed to {}", TRIGGER_TOPIC);
  }

  /** Stop consuming. */
  public void stop() {
    running = false;
    if (kafkaConsumer != null) {
      kafkaConsumer.wakeup();
    }
    if (consumerThread != null) {
      try {
        consumerThread.join(5000);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
    if (kafkaConsumer != null) {
      kafkaConsumer.close();
    }
    LOG.info("FlowableTriggerConsumer stopped");
  }

  @SuppressWarnings("PMD.AvoidCatchingGenericException") // Loop must survive transient poll errors
  private void pollLoop() {
    while (running) {
      try {
        processRecordBatch(kafkaConsumer.poll(Duration.ofSeconds(1)));
      } catch (WakeupException e) {
        // stop() calls kafkaConsumer.wakeup(). A wakeup while still running is unexpected and must
        // propagate; otherwise it's the normal shutdown signal and we exit the loop quietly.
        if (running) {
          throw e;
        }
        return;
      } catch (RuntimeException e) {
        // Survive transient consumer errors (auth/rebalance/deserialization) instead of silently
        // killing the consumer thread — mirrors RetryConsumerLoop. During shutdown (running=false)
        // we exit quietly on the next loop check.
        if (running) {
          LOG.error("Error in trigger consumer poll loop, continuing", e);
        }
      }
    }
  }

  /**
   * Processes a batch of records from a single poll. Tracks the first unprocessed offset per
   * partition. On transient error, ALL partitions are seeked back so no records are lost — even
   * from partitions whose records were never attempted because an earlier partition failed.
   */
  @SuppressWarnings("PMD.AvoidCatchingGenericException") // Transient errors must be caught broadly
  private void processRecordBatch(ConsumerRecords<String, byte[]> records) {
    Map<TopicPartition, Long> recoveryOffsets = new HashMap<>();
    for (TopicPartition tp : records.partitions()) {
      var partRecords = records.records(tp);
      if (!partRecords.isEmpty()) {
        recoveryOffsets.put(tp, partRecords.get(0).offset());
      }
    }

    for (var record : records) {
      try {
        processTriggerRecord(record);
        commitOffset(record);
        recoveryOffsets.put(
            new TopicPartition(record.topic(), record.partition()), record.offset() + 1);
      } catch (IOException e) {
        // Permanent payload error (malformed JSON, wrong types) — skip and commit
        LOG.error(
            "Skipping malformed trigger (permanent error): {}", Encode.forJava(e.getMessage()), e);
        commitOffset(record);
        recoveryOffsets.put(
            new TopicPartition(record.topic(), record.partition()), record.offset() + 1);
      } catch (Exception e) {
        // Transient error — seek ALL partitions to their last safe offset
        LOG.error(
            "Failed to process trigger (transient error): {}", Encode.forJava(e.getMessage()), e);
        recoveryOffsets.forEach(kafkaConsumer::seek);
        return;
      }
    }
  }

  /**
   * Process a single trigger record. Uses Kafka record metadata (topic+partition+offset) as a
   * deterministic, stable business key for durable idempotency.
   */
  void processTriggerRecord(ConsumerRecord<String, byte[]> record) throws IOException {
    Map<String, Object> trigger = objectMapper.readValue(record.value(), MAP_TYPE);

    Object rawSagaType = trigger.get("sagaType");
    Object rawDatasetId = trigger.get("datasetId");

    if (!(rawSagaType instanceof String sagaTypeStr)
        || !(rawDatasetId instanceof String datasetId)) {
      LOG.error("Dropping malformed trigger: missing or wrong type for sagaType/datasetId");
      return;
    }

    SagaType sagaType;
    try {
      sagaType = SagaType.valueOf(sagaTypeStr);
    } catch (IllegalArgumentException e) {
      LOG.error("Dropping trigger with unknown sagaType: {}", Encode.forJava(sagaTypeStr));
      return;
    }

    String processKey = sagaType.getKey();
    if (processKey == null) {
      LOG.error("Dropping trigger: no process key for saga type: {}", sagaType);
      return;
    }

    // Deterministic business key from Kafka record metadata — stable across replays.
    // Same record = same topic+partition+offset = same business key.
    // New trigger for same dataset = different offset = different business key.
    String businessKey = record.topic() + ":" + record.partition() + ":" + record.offset();

    // Idempotency: check active (runtime) first, then completed (history).
    long active =
        runtimeService.createProcessInstanceQuery().processInstanceBusinessKey(businessKey).count();
    if (active > 0) {
      LOG.warn(
          "Ignoring duplicate trigger: businessKey={} has {} active instance(s)",
          Encode.forJava(businessKey),
          active);
      return;
    }
    long completed =
        historyService
            .createHistoricProcessInstanceQuery()
            .processInstanceBusinessKey(businessKey)
            .finished()
            .count();
    if (completed > 0) {
      LOG.warn(
          "Ignoring replayed trigger: businessKey={} already completed",
          Encode.forJava(businessKey));
      return;
    }

    Map<String, Object> variables = new HashMap<>(trigger);
    variables.remove("sagaType");
    variables.computeIfAbsent("sagaId", k -> UUID.randomUUID().toString());
    // Always derive — never trust external payload for these control flags
    variables.put("hasPipelines", hasNonEmptyList(trigger, "dataPipelines", "pipelineIds"));
    // A POSTGIS sink gates the GeoServer branch (GeoServer publishes it via a PostGIS datastore); a
    // FROST sink gates FROST provisioning. FROST teardown in the delete saga is deliberately
    // ungated: it keys on the recorded project id, so removing the sink first cannot orphan the
    // project.
    variables.put("hasGeoSink", hasDataSinkOfType(trigger, SINKS, DATASINK_TYPE_POSTGIS));
    variables.put("hasFrostSink", hasDataSinkOfType(trigger, SINKS, DATASINK_TYPE_FROST));
    // Any NGSI-LD sink gates the NGSI-LD storage steps (broker check, removal of entities and
    // subscriptions). The unrelease trigger carries no datasinks; there an NGSI-LD named API gates
    // the wait for running writes and the removal of the @context folder.
    variables.put(
        "hasNgsiLdSink",
        hasDataSinkOfType(trigger, SINKS, DATASINK_TYPE_NGSI_LD)
            || hasNamedApiOfStandard(trigger, API_STANDARD_NGSI_LD));
    variables.put(
        "hasPendingGeoSink", hasDataSinkOfType(trigger, PENDING_SINKS, DATASINK_TYPE_POSTGIS));
    variables.put(
        "hasPendingFrostSink", hasDataSinkOfType(trigger, PENDING_SINKS, DATASINK_TYPE_FROST));
    variables.put(
        "hasPendingNgsiLdSink", hasDataSinkOfType(trigger, PENDING_SINKS, DATASINK_TYPE_NGSI_LD));
    // Gates the conditional layer-provisioning step within the GeoServer branch.
    variables.put("hasLayers", hasNonEmptyList(trigger, "layers"));
    // Run Superset when dashboards need to be synced or removed: deleting the last dashboard leaves
    // dashboards empty but still requires the Superset cleanup step. A delete also needs Superset
    // cleanup when the dashboard row was removed earlier but datasets registered for a FROST or
    // PostGIS sink still exist.
    variables.put(
        "hasDashboards",
        hasNonEmptyList(trigger, "dashboards", "dashboardIds", "deletedDashboardIds")
            || (SagaType.DATASET_DELETE == sagaType
                && (hasDataSinkOfType(trigger, SINKS, DATASINK_TYPE_POSTGIS)
                    || hasDataSinkOfType(trigger, SINKS, DATASINK_TYPE_FROST))));

    ProcessInstance instance =
        runtimeService.startProcessInstanceByKey(processKey, businessKey, variables);

    LOG.info(
        "Started Flowable process: type={}, datasetId={}, processKey={}, instanceId={}",
        sagaType,
        Encode.forJava(datasetId),
        processKey,
        instance.getId());
  }

  private void commitOffset(ConsumerRecord<String, byte[]> record) {
    kafkaConsumer.commitSync(
        Map.of(
            new TopicPartition(record.topic(), record.partition()),
            new OffsetAndMetadata(record.offset() + 1)));
  }

  /** True if at least one of the given fields of the trigger is a non-empty list. */
  private static boolean hasNonEmptyList(Map<String, Object> trigger, String... fields) {
    for (String field : fields) {
      if (trigger.get(field) instanceof List<?> list && !list.isEmpty()) {
        return true;
      }
    }
    return false;
  }

  /**
   * True if the trigger's sink list {@code field} carries a data sink of the given type. Absent,
   * non-list and empty lists all collapse to false, so the derived flags are total over any payload
   * shape.
   */
  private static boolean hasDataSinkOfType(
      Map<String, Object> trigger, String field, String sinkType) {
    return trigger.get(field) instanceof List<?> datasinks
        && datasinks.stream()
            .anyMatch(sink -> sink instanceof Map<?, ?> map && sinkType.equals(map.get("type")));
  }

  /** True if the trigger carries a named API of the given standard. */
  private static boolean hasNamedApiOfStandard(Map<String, Object> trigger, String standard) {
    return trigger.get("namedApis") instanceof List<?> apis
        && apis.stream()
            .anyMatch(api -> api instanceof Map<?, ?> map && standard.equals(map.get("standard")));
  }
}
