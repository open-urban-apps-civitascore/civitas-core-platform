/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.flow.stage.transform;

import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.nifi.flow.stage.BuildContext;
import de.civitascore.configadapter.nifi.flow.stage.Fragment;
import de.civitascore.configadapter.nifi.flow.stage.Processor;
import de.civitascore.configadapter.nifi.flow.stage.StageResult;
import de.civitascore.configadapter.nifi.flow.stage.TransformStage;
import de.civitascore.configadapter.nifi.mapping.JsltMapping;
import java.util.List;

/**
 * One mapping node as {@code SplitRecord} → {@code JSLTTransformJSON}. The split puts each record
 * into a FlowFile of its own, so a record that the expression rejects reaches the error sink alone
 * instead of with its whole batch.
 */
public final class JsltMappingStage implements TransformStage {

  private final JsltMapping mapping;
  private final int chainIndex;

  /**
   * Creates the stage for one mapping node.
   *
   * @param mapping the node's compiled expression
   * @param chainIndex the node's position in the mapping chain, which keeps the processor ids of
   *     chained nodes distinct
   */
  public JsltMappingStage(JsltMapping mapping, int chainIndex) {
    this.mapping = mapping;
    this.chainIndex = chainIndex;
  }

  @Override
  public StageResult build(BuildContext ctx) throws FatalAdapterException {
    String discriminator = String.valueOf(chainIndex);
    Processor split = ctx.loadProcessor(Fragment.SPLIT_RECORD, "splits", discriminator);
    Processor transform = ctx.loadProcessor(Fragment.JSLT_TRANSFORM_JSON, "success", discriminator);
    BuildContext.setProp(transform, "JSLT Transformation", mapping.expression());
    return new StageResult(List.of(split, transform), List.of(split, transform));
  }
}
