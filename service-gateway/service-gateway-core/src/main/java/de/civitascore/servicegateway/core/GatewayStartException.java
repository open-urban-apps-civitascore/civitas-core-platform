package de.civitascore.servicegateway.core;

/** The modules or the configuration are not valid. The gateway does not start. */
public class GatewayStartException extends IllegalStateException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message what is wrong, with the names of the modules or values
   */
  public GatewayStartException(String message) {
    super(message);
  }
}
