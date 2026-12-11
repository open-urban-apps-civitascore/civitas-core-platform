/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.mapping;

import java.util.Objects;

/**
 * The compiled output of one mapping node as a JSLT expression for NiFi's {@code
 * JSLTTransformJSON}.
 *
 * @param expression reads an array of source records and returns their target records, and a marker
 *     record for each source record that fails, as one JSON array; it carries tenant text only
 *     inside JSON string literals
 */
public record JsltMapping(String expression) implements CompiledTransform {
  public JsltMapping {
    Objects.requireNonNull(expression, "expression");
  }
}
