package de.civitascore.portal.util;

import de.civitascore.portal.problem.ProblemException;
import de.civitascore.portal.problem.ProblemType;

/** Thrown when a dataset's data pool changed between a move's read and its write. */
public class DataSetPoolChangedException extends ProblemException {

  /** The detail names only the dataset id from the request path. */
  public DataSetPoolChangedException(String message) {
    super(ProblemType.DATASET_POOL_CHANGED, message);
  }
}
