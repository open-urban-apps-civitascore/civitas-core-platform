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

import java.util.Map;

/**
 * Saga-level values a sink stage may need when parsing its stage input — values that are not part
 * of the datasink payload itself but of the surrounding saga run.
 *
 * @param frostProjectId the dataset's FROST project id (result of the saga's create-project step),
 *     or null when the saga carries none
 * @param datasetId the dataset's technical id from the trigger, used to derive the dedicated
 *     per-DataSet PostGIS schema (same {@code WorkspaceNames} rule as the GeoServer workspace);
 *     null when the saga carries none
 * @param sinkPipelineCount how many pipelines of the saga write into the data of this datasink, at
 *     least 1. An NGSI_LD sink can be the target of several pipelines (spec E10), and several
 *     NGSI_LD sinks of one entity type write into the same entities (spec D5); each pipeline then
 *     writes only part of the entity's attributes
 * @param ngsiLdElements the element per entity type of the dataset's NGSI_LD sinks, from the saga's
 *     {@code datasinks}; empty when the saga carries none
 */
public record SinkResolutionContext(
    String frostProjectId,
    String datasetId,
    int sinkPipelineCount,
    Map<String, String> ngsiLdElements) {

  public SinkResolutionContext {
    sinkPipelineCount = Math.max(1, sinkPipelineCount);
    ngsiLdElements = ngsiLdElements == null ? Map.of() : Map.copyOf(ngsiLdElements);
  }

  public SinkResolutionContext(String frostProjectId, String datasetId, int sinkPipelineCount) {
    this(frostProjectId, datasetId, sinkPipelineCount, Map.of());
  }

  /** Whether more than one pipeline of the saga writes into this datasink. */
  public boolean sharedSink() {
    return sinkPipelineCount > 1;
  }
}
