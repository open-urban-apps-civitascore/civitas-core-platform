/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.superset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import de.civitascore.configadapter.configuration.AdapterConfig;
import jakarta.ws.rs.ProcessingException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SupersetSagaHandlerTest {

  @Test
  void serverErrorsRateLimitsAndExpiredSessionsAreTransient() {
    assertTrue(SupersetSagaHandler.isTransient(new SagaApiException("boom", 500)));
    assertTrue(SupersetSagaHandler.isTransient(new SagaApiException("busy", 503)));
    assertTrue(SupersetSagaHandler.isTransient(new SagaApiException("slow down", 429)));
    assertTrue(SupersetSagaHandler.isTransient(new SagaApiException("expired", 401)));
  }

  @Test
  void networkErrorsAreTransient() {
    assertTrue(SupersetSagaHandler.isTransient(new ProcessingException("connection reset")));
    assertTrue(
        SupersetSagaHandler.isTransient(new UncheckedIOException(new IOException("timeout"))));
  }

  @Test
  void validationErrorsAndMissingResourcesAreFinal() {
    assertFalse(SupersetSagaHandler.isTransient(new SagaApiException("invalid", 422)));
    assertFalse(SupersetSagaHandler.isTransient(new SagaApiException("missing", 404)));
    assertFalse(SupersetSagaHandler.isTransient(new IllegalArgumentException("bad payload")));
  }

  @Test
  void initialize_withoutUrl_throws() {
    Map<String, String> properties = requiredProperties();
    properties.remove("superset.url");

    try (SupersetSagaHandler handler = new SupersetSagaHandler()) {
      IllegalArgumentException e =
          assertThrows(
              IllegalArgumentException.class, () -> handler.initialize(config(properties)));
      assertEquals("superset.url must not be blank", e.getMessage());
    }
  }

  @Test
  void initialize_withoutTrinoUrl_throws() {
    Map<String, String> properties = requiredProperties();
    properties.remove("superset.trino.url");

    try (SupersetSagaHandler handler = new SupersetSagaHandler()) {
      IllegalArgumentException e =
          assertThrows(
              IllegalArgumentException.class, () -> handler.initialize(config(properties)));
      assertEquals("superset.trino.url must not be blank", e.getMessage());
    }
  }

  private static Map<String, String> requiredProperties() {
    Map<String, String> properties = new HashMap<>();
    properties.put("superset.url", "https://superset:8088");
    properties.put("superset.service.username", "service");
    properties.put("superset.service.password", "secret");
    properties.put("superset.trino.url", "https://trino:8443");
    properties.put("superset.trino.username", "superset_trino");
    return properties;
  }

  private static AdapterConfig config(Map<String, String> properties) {
    return new AdapterConfig() {
      @Override
      public String getProperty(String key) {
        return properties.get(key);
      }

      @Override
      public String getProperty(String key, String defaultValue) {
        return properties.getOrDefault(key, defaultValue);
      }
    };
  }
}
