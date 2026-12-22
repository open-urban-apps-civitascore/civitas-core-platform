package de.civitascore.servicegateway.core;

import de.civitascore.servicegateway.api.AccessMode;
import de.civitascore.servicegateway.api.ErrorRenderer;
import de.civitascore.servicegateway.api.Operation;
import java.util.Map;
import java.util.Set;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.util.pattern.PathPattern;

/**
 * A route of the route table: what the core enforces for one path pattern.
 *
 * @param module name of the module
 * @param pattern parsed path pattern
 * @param methods allowed methods
 * @param operationByMethod Operation of each method
 * @param accessMode who can call the route
 * @param bodyLimitBytes body size limit
 * @param cors CORS configuration, or {@code null} when CORS is off
 * @param errorRenderer format of the error answers, or {@code null} for RFC 9457
 * @param disabled true when the module is switched off
 */
record ResolvedRoute(
    String module,
    PathPattern pattern,
    Set<String> methods,
    Map<String, Operation> operationByMethod,
    AccessMode accessMode,
    long bodyLimitBytes,
    CorsConfiguration cors,
    ErrorRenderer errorRenderer,
    boolean disabled) {

  /**
   * Operation of a method on this route.
   *
   * @param method HTTP method
   * @return the Operation
   */
  Operation operation(String method) {
    return operationByMethod.getOrDefault(method, Operation.ofMethod(method));
  }

  /**
   * Tells if the route allows a method. {@code HEAD} is allowed where {@code GET} is.
   *
   * @param method HTTP method
   * @return true when allowed
   */
  boolean allows(String method) {
    return methods.contains(method) || ("HEAD".equals(method) && methods.contains("GET"));
  }
}
