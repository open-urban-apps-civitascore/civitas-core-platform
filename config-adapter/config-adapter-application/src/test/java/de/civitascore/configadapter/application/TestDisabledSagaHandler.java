/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2025 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.application;

import de.civitascore.configadapter.adapter.AbstractSagaCommandHandler;
import de.civitascore.configadapter.adapter.AdapterDisabledException;
import de.civitascore.configadapter.adapter.SagaCommandMessage;
import de.civitascore.configadapter.adapter.SagaCommandResult;
import de.civitascore.configadapter.configuration.AdapterConfig;

/** A saga handler that the configuration always switches off, like ngsild without a Scorpio URL. */
public class TestDisabledSagaHandler extends AbstractSagaCommandHandler {

  static final String REASON = "switched off for the test";

  public TestDisabledSagaHandler() {
    super("test-disabled");
  }

  @Override
  protected void doInitialize(AdapterConfig config) {
    throw new AdapterDisabledException(REASON);
  }

  @Override
  protected SagaCommandResult doHandle(SagaCommandMessage command) {
    return unknownOperation(command);
  }
}
