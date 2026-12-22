package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.AccessMode;
import de.civitascore.servicegateway.api.AllowedScopes;
import de.civitascore.servicegateway.api.ScopesMissingException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * {@link AllowedScopes} from the headers that OPA sets through APISIX, as {@code
 * AllowedScopesFilter} of the portal backend. Fail closed: an invalid value, or a missing scope
 * header for a caller, gives {@link ScopesMissingException} (403), never an unfiltered result. An
 * anonymous request without a scope header gets empty scopes: OPA allowed the route for {@code
 * anonymous} and, as for the open-data payload, set no scope header (spec 2649, contract 3). The
 * gateway trusts the headers only because only APISIX reaches it, and APISIX removes them from
 * outside (spec 2649, contract 3).
 *
 * <p>On a route with access mode {@link AccessMode#OPTIONAL}, a missing scope header of a caller
 * also gives empty scopes, with the Data pools of {@code X-Allowed-Pool-Ids} (#2806): OPA returns
 * an empty header for a caller without scopes, and APISIX does not forward an empty header. The
 * route is open to {@code anonymous}, so empty scopes never show more than OPA allowed. On a route
 * with access mode {@link AccessMode#AUTHENTICATED}, a missing scope header of a caller stays 403.
 */
final class HeaderAllowedScopes implements AllowedScopes {

  private static final String WILDCARD = "*";

  @Override
  public Scopes get() {
    RequestState state = RequestState.current();
    HttpServletRequest request = currentRequest();
    if (state == null || request == null) {
      throw new IllegalStateException("The scopes need a request of a module route");
    }
    if (state.scopes() != null) {
      return state.scopes();
    }
    try {
      Scopes scopes =
          parse(
              request.getHeaders(SCOPE_HEADER),
              request.getHeaders(POOL_HEADER),
              state.caller().isAnonymous(),
              state.route().accessMode() == AccessMode.OPTIONAL);
      state.recordScopes(scopes);
      return scopes;
    } catch (ScopesMissingException e) {
      state.recordScopesRejected();
      throw e;
    }
  }

  /**
   * Reads the two headers. More than one value of a header is invalid, because APISIX sets one.
   *
   * @param anonymous true when the request has no caller
   * @param optional true when the route has access mode {@code optional}
   */
  static Scopes parse(
      Enumeration<String> scopeValues,
      Enumeration<String> poolValues,
      boolean anonymous,
      boolean optional) {
    String scopeHeader = single(scopeValues, SCOPE_HEADER);
    String poolHeader = single(poolValues, POOL_HEADER);
    Set<UUID> pools = poolHeader == null ? Set.of() : ids(poolHeader, POOL_HEADER);
    if (scopeHeader == null) {
      if ((anonymous && poolHeader == null) || (!anonymous && optional)) {
        return new Scopes(false, Set.of(), pools);
      }
      throw new ScopesMissingException("Header " + SCOPE_HEADER + " is missing");
    }
    if (WILDCARD.equals(scopeHeader.strip())) {
      return new Scopes(true, Set.of(), Set.of());
    }
    return new Scopes(false, ids(scopeHeader, SCOPE_HEADER), pools);
  }

  private static String single(Enumeration<String> values, String name) {
    if (values == null || !values.hasMoreElements()) {
      return null;
    }
    String value = values.nextElement();
    if (values.hasMoreElements()) {
      throw new ScopesMissingException("Header " + name + " is sent more than once");
    }
    return value;
  }

  private static Set<UUID> ids(String header, String name) {
    Set<UUID> ids = new HashSet<>();
    for (String part : header.split(",", -1)) {
      String value = part.strip();
      if (value.isEmpty()) {
        if (header.isBlank()) {
          continue;
        }
        throw new ScopesMissingException("Header " + name + " has an empty value");
      }
      try {
        // UUID.fromString accepts short forms such as "1-1-1-1-1"; only the canonical form counts.
        UUID id = UUID.fromString(value);
        if (!id.toString().equalsIgnoreCase(value)) {
          throw new IllegalArgumentException("not canonical");
        }
        ids.add(id);
      } catch (IllegalArgumentException e) {
        throw new ScopesMissingException("Header " + name + " has a value that is not a UUID");
      }
    }
    return ids;
  }

  private static HttpServletRequest currentRequest() {
    return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
        ? servlet.getRequest()
        : null;
  }
}
