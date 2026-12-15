package de.civitascore.portal.service.removal;

import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.Pipeline;
import java.util.List;

/**
 * The link change of a Pipeline that {@link DataSinkRemovalService#prepareLinks} computed, ready
 * for {@link DataSinkRemovalService#apply}. Valid only in the transaction that prepared it: it
 * holds the managed entities that apply changes.
 *
 * @param pipeline the Pipeline whose links change
 * @param linksToAdd the Data sinks that get a link to the Pipeline
 * @param linksToRemove the Data sinks that lose their link to the Pipeline
 */
public record PreparedDataSinkChange(
    Pipeline pipeline, List<DataSink> linksToAdd, List<DataSink> linksToRemove) {

  public PreparedDataSinkChange {
    linksToAdd = List.copyOf(linksToAdd);
    linksToRemove = List.copyOf(linksToRemove);
  }
}
