/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.flow.stage;

import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * A loaded processor or port fragment: its JSON node, its deterministic id, and the relationship
 * the next chain component connects to ({@code null} for terminal processors).
 */
public record Processor(ObjectNode node, String id, String outRelationship) {}
