/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.flowable.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.civitascore.configadapter.configuration.AdapterConfig;
import java.util.Map;
import java.util.Properties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.junit.jupiter.api.Test;

class FlowableInfrastructureFactoryTest {

  @Test
  void createDataSource_missingJdbcUrl_throwsIllegalState() {
    AdapterConfig config =
        mapConfig(
            Map.of(
                "flowable.jdbc.username", "user",
                "flowable.jdbc.password", "pass"));

    IllegalStateException ex =
        assertThrows(
            IllegalStateException.class,
            () -> FlowableInfrastructureFactory.createDataSource(config));
    assertTrue(ex.getMessage().contains("flowable.jdbc.url"));
  }

  @Test
  void createDataSource_missingPassword_throwsIllegalState() {
    AdapterConfig config =
        mapConfig(
            Map.of(
                "flowable.jdbc.url", "jdbc:h2:mem:test",
                "flowable.jdbc.username", "user"));

    IllegalStateException ex =
        assertThrows(
            IllegalStateException.class,
            () -> FlowableInfrastructureFactory.createDataSource(config));
    assertTrue(ex.getMessage().contains("flowable.jdbc.password"));
  }

  @Test
  void createDataSource_allPropertiesSet_returnsDataSource() {
    AdapterConfig config =
        mapConfig(
            Map.of(
                "flowable.jdbc.url", "jdbc:h2:mem:test",
                "flowable.jdbc.username", "sa",
                "flowable.jdbc.password", ""));

    try (var ds = FlowableInfrastructureFactory.createDataSource(config)) {
      assertNotNull(ds);
    }
  }

  @Test
  void createKafkaConsumer_returnsConsumer() {
    AdapterConfig config = mapConfig(Map.of());

    var consumer = FlowableInfrastructureFactory.createKafkaConsumer(config);
    assertNotNull(consumer);
    consumer.close();
  }

  @Test
  void triggerConsumerProperties_withDefaults_allowsASlowSagaPerPoll() {
    Properties props = FlowableInfrastructureFactory.triggerConsumerProperties(mapConfig(Map.of()));

    assertEquals(1, props.get(ConsumerConfig.MAX_POLL_RECORDS_CONFIG));
    assertEquals(600_000, props.get(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG));
    assertEquals("false", props.get(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG));
  }

  @Test
  void createKafkaProducer_returnsProducer() {
    AdapterConfig config = mapConfig(Map.of());

    var producer = FlowableInfrastructureFactory.createKafkaProducer(config);
    assertNotNull(producer);
    producer.close();
  }

  private AdapterConfig mapConfig(Map<String, String> props) {
    AdapterConfig config = mock(AdapterConfig.class);
    when(config.getProperty(anyString())).thenAnswer(inv -> props.get(inv.getArgument(0)));
    when(config.getProperty(anyString(), anyString()))
        .thenAnswer(inv -> props.getOrDefault(inv.getArgument(0), inv.getArgument(1)));
    return config;
  }
}
