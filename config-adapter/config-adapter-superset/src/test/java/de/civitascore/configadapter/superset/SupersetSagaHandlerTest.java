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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler.SagaApiException;
import jakarta.ws.rs.ProcessingException;
import java.io.IOException;
import java.io.UncheckedIOException;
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
}
