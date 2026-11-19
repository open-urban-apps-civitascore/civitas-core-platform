package de.civitascore.servicegateway.api;

/**
 * Who can call a route. APISIX authenticates the caller and checks the route with OPA; the gateway
 * checks only that a caller is present.
 */
public enum AccessMode {
  /** Default. The request must carry the caller that APISIX sets ({@code X-Userinfo}). */
  AUTHENTICATED,
  /**
   * The caller from APISIX when the request had a token, else {@code anonymous}. A malformed {@code
   * X-Userinfo} gives 401. A module must declare this explicitly. OPA decides whether {@code
   * anonymous} may call the route. There is no mode that ignores a sent caller: APISIX gives the
   * scopes of the caller with its token, so the caller must stay known (spec 2649, 2026-11-11).
   */
  OPTIONAL
}
