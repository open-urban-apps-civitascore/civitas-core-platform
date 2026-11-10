package de.civitascore.servicegateway.api;

/** Operation of a route: what the route does with data. Goes to the access log and to OPA. */
public enum Operation {
  READ,
  WRITE;

  /**
   * Default Operation of an HTTP method: {@code GET}, {@code HEAD} and {@code OPTIONS} read, all
   * other methods write.
   *
   * @param method HTTP method in upper case
   * @return the default Operation
   */
  public static Operation ofMethod(String method) {
    return switch (method) {
      case "GET", "HEAD", "OPTIONS" -> READ;
      default -> WRITE;
    };
  }
}
