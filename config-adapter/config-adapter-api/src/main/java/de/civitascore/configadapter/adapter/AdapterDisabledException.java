/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.adapter;

/**
 * Thrown by {@link SagaCommandHandler#initialize} when the configuration switches the adapter off
 * on purpose (an optional feature that is not used). The application does not register the handler
 * and logs this at INFO level, without a stack trace, because it is no error.
 */
public class AdapterDisabledException extends IllegalStateException {

  private static final long serialVersionUID = 1L;

  public AdapterDisabledException(String message) {
    super(message);
  }
}
