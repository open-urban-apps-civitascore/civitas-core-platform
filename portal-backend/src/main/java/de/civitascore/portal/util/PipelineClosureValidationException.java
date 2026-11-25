package de.civitascore.portal.util;

import de.civitascore.portal.problem.ProblemException;
import de.civitascore.portal.problem.ProblemType;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Thrown when the artifacts a Data Set's flows and sinks reach cannot carry a release.
 *
 * <p>Names the offending pipelines and sinks and not the artifacts behind them: an artifact the
 * caller may not read would otherwise be disclosed by its name, and telling an absent artifact from
 * a withheld one would disclose it just as well. The message states every condition instead, and
 * the log records which one applied.
 */
public class PipelineClosureValidationException extends ProblemException {

  private final List<UUID> offendingPipelineIds;
  private final List<UUID> offendingDataSinkIds;

  public PipelineClosureValidationException(
      List<UUID> offendingPipelineIds, List<UUID> offendingDataSinkIds) {
    super(
        ProblemType.PIPELINE_CLOSURE_INVALID,
        "One or more Pipelines or Data sinks reach an artifact that cannot carry a release. Each"
            + " artifact they reach must exist, be readable, and be released. Pipelines: "
            + offendingPipelineIds
            + ", Data sinks: "
            + offendingDataSinkIds);
    this.offendingPipelineIds = List.copyOf(offendingPipelineIds);
    this.offendingDataSinkIds = List.copyOf(offendingDataSinkIds);
  }

  public List<UUID> getOffendingPipelineIds() {
    return offendingPipelineIds;
  }

  public List<UUID> getOffendingDataSinkIds() {
    return offendingDataSinkIds;
  }

  @Override
  public Map<String, Object> properties() {
    return Map.of(
        "offendingPipelineIds", offendingPipelineIds, "offendingDataSinkIds", offendingDataSinkIds);
  }
}
