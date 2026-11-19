package de.civitascore.servicegateway.api;

/** The XML of a request is not well-formed or has a DTD. The core answers 400. */
public class XmlRejectedException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message reason, for the log
   * @param cause cause
   */
  public XmlRejectedException(String message, Throwable cause) {
    super(message, cause);
  }
}
