package de.civitascore.servicegateway.api;

/**
 * The scope header of the request is missing or invalid: the request did not come through APISIX
 * and OPA, or OPA gave no scopes. The core answers 403; the module must not catch it and must not
 * serve data.
 */
public class ScopesMissingException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message what is wrong, without the value of the header
   */
  public ScopesMissingException(String message) {
    super(message);
  }
}
