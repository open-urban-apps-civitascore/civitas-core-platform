package de.civitascore.servicegateway.api;

/**
 * OPA gave no usable answer. The core answers 503 and never an unfiltered result. The message goes
 * to the log only, not to the caller.
 */
public class OpaUnavailableException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message reason, for the log
   */
  public OpaUnavailableException(String message) {
    super(message);
  }

  /**
   * Creates the exception.
   *
   * @param message reason, for the log
   * @param cause cause
   */
  public OpaUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
