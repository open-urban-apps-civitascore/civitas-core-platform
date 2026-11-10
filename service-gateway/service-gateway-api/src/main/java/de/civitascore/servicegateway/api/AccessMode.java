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
   * X-Userinfo} gives 401. A module must declare this explicitly.
   */
  OPTIONAL,
  /**
   * Always {@code anonymous}: APISIX checks no token, and the core ignores {@code X-Userinfo}. Says
   * nothing about the reach from outside. A module must declare this explicitly.
   */
  PUBLIC
}
