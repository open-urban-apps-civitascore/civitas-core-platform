package de.civitascore.servicegateway.api;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The scopes that the caller of the current request may see. APISIX asks OPA, and OPA gives the
 * scopes in the headers {@code X-Allowed-Scope-Ids} and {@code X-Allowed-Pool-Ids}, as for the
 * portal backend (ADR 023). The core reads the headers; a module never reads them itself.
 *
 * <p>A module applies the scopes outside the filters that a caller can set, so a user filter cannot
 * widen them. Also an anonymous caller has scopes: the ones that OPA gives {@code anonymous}.
 */
public interface AllowedScopes {

  /** Header with {@code *} or the scope ids, separated by commas. */
  String SCOPE_HEADER = "X-Allowed-Scope-Ids";

  /** Header with the pool ids, separated by commas. */
  String POOL_HEADER = "X-Allowed-Pool-Ids";

  /**
   * The scopes of the current request.
   *
   * @return the scopes; an empty value is valid and means "nothing"
   * @throws ScopesMissingException when the scope header is missing or has an invalid value. The
   *     core then answers 403; the module must not serve data.
   */
  Scopes get();

  /**
   * The allowed scopes.
   *
   * @param all true for {@code *}: every scope of the Tenant
   * @param scopeIds the allowed scope ids; empty when {@code all} is true
   * @param poolIds the allowed pool ids (Data pools of pool grants)
   */
  record Scopes(boolean all, Set<UUID> scopeIds, Set<UUID> poolIds) {

    /** Makes the sets unmodifiable. */
    public Scopes {
      scopeIds = all ? Set.of() : Set.copyOf(Objects.requireNonNull(scopeIds, "scopeIds"));
      poolIds = all ? Set.of() : Set.copyOf(Objects.requireNonNull(poolIds, "poolIds"));
    }

    /**
     * Tells if an entry is visible.
     *
     * @param scopeId the scope of the entry, or {@code null}
     * @param poolId the Data pool of the entry, or {@code null}
     * @return true when the scope or the pool is allowed
     */
    public boolean allows(UUID scopeId, UUID poolId) {
      return all
          || (scopeId != null && scopeIds.contains(scopeId))
          || (poolId != null && poolIds.contains(poolId));
    }
  }
}
