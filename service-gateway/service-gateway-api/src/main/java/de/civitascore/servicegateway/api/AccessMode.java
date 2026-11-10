package de.civitascore.servicegateway.api;

/**
 * Who can call a route. APISIX authenticates the caller and checks the route with OPA; the gateway
 * checks only that a caller is present.
 */
public enum AccessMode {
  /** Default. The request must carry the caller that APISIX sets ({@code X-Userinfo}). */
  AUTHENTICATED,
  /** No caller. The core ignores {@code X-Userinfo}. A module must declare this explicitly. */
  PUBLIC
}
