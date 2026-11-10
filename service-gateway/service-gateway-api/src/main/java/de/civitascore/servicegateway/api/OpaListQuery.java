package de.civitascore.servicegateway.api;

import java.util.List;
import java.util.Map;

/**
 * Asks OPA for a list with which a module filters its result (ADR proposal
 * civitas-connect/civitas-core/documentation#203).
 *
 * <p>The core asks the rule {@code civitas/gateway/<module>/<rule>} with the caller, the module,
 * the route, the Operation, the path parameters and the correlation id. A module applies the list
 * outside the filters that a caller can set.
 */
public interface OpaListQuery {

  /**
   * Asks OPA for the result of a rule of the current module.
   *
   * @param rule name of the rule, lower case with digits and underscores
   * @return the result of the rule, a JSON value (a map, a list, a string, a number or a boolean)
   * @throws OpaUnavailableException when OPA does not answer in time, answers with an error, or the
   *     result is undefined. The core then answers 503; the module must not serve data.
   */
  Object query(String rule);

  /**
   * Asks OPA for a list of strings, for example the readable scope ids.
   *
   * @param rule name of the rule
   * @return the list; an empty list is a valid result
   * @throws OpaUnavailableException as {@link #query(String)}, and when the result is not a list of
   *     strings
   */
  default List<String> queryStrings(String rule) {
    Object result = query(rule);
    if (result instanceof List<?> list && list.stream().allMatch(String.class::isInstance)) {
      return list.stream().map(String.class::cast).toList();
    }
    throw new OpaUnavailableException("Result of rule " + rule + " is not a list of strings");
  }

  /**
   * Asks OPA for an object, for example several lists of scope ids.
   *
   * @param rule name of the rule
   * @return the object
   * @throws OpaUnavailableException as {@link #query(String)}, and when the result is not an object
   */
  @SuppressWarnings("unchecked")
  default Map<String, Object> queryObject(String rule) {
    Object result = query(rule);
    if (result instanceof Map<?, ?> map) {
      return (Map<String, Object>) map;
    }
    throw new OpaUnavailableException("Result of rule " + rule + " is not an object");
  }
}
