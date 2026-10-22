/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.flow;

/**
 * Platform-managed NGSI-LD endpoints (not tenant credentials). A blank value switches the feature
 * off: a pipeline that needs it fails its deploy with a message that names the property. The
 * adapter plans every pipeline of a saga command before the first NiFi call, so the other pipelines
 * of the same command are not deployed either (R-34). Datasets without an NGSI_LD sink are not
 * affected.
 *
 * @param brokerUrl base URL of the NGSI-LD context broker ({@code nifi.ngsild.broker.url})
 * @param contextBase internal base URL of the JSON-LD contexts, without the trailing slash ({@code
 *     nifi.ngsild.context.internal.base}); the sink element URN is appended
 */
public record NgsiLdPlatformConfig(String brokerUrl, String contextBase) {}
