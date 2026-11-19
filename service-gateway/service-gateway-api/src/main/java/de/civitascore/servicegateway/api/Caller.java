package de.civitascore.servicegateway.api;

import java.util.Map;
import java.util.Objects;

/**
 * The caller of a request, as APISIX gives it after its token check.
 *
 * @param id the {@code sub} claim, or {@code anonymous}
 * @param claims the claims of the token; empty for an anonymous caller
 */
public record Caller(String id, Map<String, Object> claims) {

  /** Id of a request without a caller. */
  public static final String ANONYMOUS_ID = "anonymous";

  /** Makes the claims unmodifiable. */
  public Caller {
    Objects.requireNonNull(id, "id");
    claims = claims == null ? Map.of() : Map.copyOf(claims);
  }

  /**
   * The caller of a request without a caller from APISIX.
   *
   * @return an anonymous caller
   */
  public static Caller anonymous() {
    return new Caller(ANONYMOUS_ID, Map.of());
  }

  /**
   * Tells if the caller is anonymous.
   *
   * @return true for a request without a caller
   */
  public boolean isAnonymous() {
    return ANONYMOUS_ID.equals(id) && claims.isEmpty();
  }
}
