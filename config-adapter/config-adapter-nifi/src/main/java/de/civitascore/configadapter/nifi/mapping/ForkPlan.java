/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2012-2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.mapping;

import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConcatNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConstNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConvertNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.CopyNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.GeoPointNode;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The array fan-out a mapping requires: one record per element of the innermost source array, so
 * that each element becomes its own row or entity.
 *
 * <p>How many records a payload carries is a question only the <em>source</em> side can answer, and
 * only the mapping as a whole — never a single rule. A target array selector multiplies nothing:
 * for FROST it merely marks an entity tier, and for PostGIS it selects into an array the record
 * already carries.
 *
 * <p>The target side contributes no fan-out of its own. A rule whose target keeps its array level
 * builds that array from its own source array; under a fan-out, a forked level of that source array
 * stands for the current element.
 *
 * <p>Several source paths sharing one hierarchical line (for example {@code stations[].name} and
 * {@code stations[].measurements[].value}) are a single fan-out over the innermost array. Sources
 * on independent lines are rejected.
 *
 * @param forkedArray the path from the root through the forked array, in CORE notation; empty
 *     without a fan-out
 */
public record ForkPlan(List<String> forkedArray) {

  /** The plan for a mapping that reads no array and therefore needs no fan-out. */
  public static final ForkPlan NONE = new ForkPlan(List.of());

  public ForkPlan {
    forkedArray = List.copyOf(forkedArray);
  }

  /** Whether the mapping needs a fan-out at all. */
  public boolean required() {
    return !forkedArray.isEmpty();
  }

  /** The forked array in CORE notation, for messages. */
  public String describe() {
    return describe(forkedArray);
  }

  /** Whether a source reads a field of the forked array's elements. */
  private static boolean isBelow(JsonPaths.ParsedPath source, List<String> forkedArray) {
    return source.hasArrayContext() && source.arrayContext().equals(forkedArray);
  }

  /**
   * Derives the fan-out from every source path a mapping reads.
   *
   * @param mapping the parsed mapping
   * @return the plan, or a plan with {@link #required()} {@code false} if no source selects an
   *     array
   * @throws FatalAdapterException if the sources span independent arrays, whose elements pair in no
   *     defined order
   */
  public static ForkPlan forMapping(MappingConfig mapping) throws FatalAdapterException {
    Map<List<String>, String> contexts = new LinkedHashMap<>();
    for (Map.Entry<String, ValueNode> field : mapping.fields().entrySet()) {
      if (!keepsItsArrayLevel(field.getKey())) {
        collectArrayContexts(field.getKey(), field.getValue(), contexts);
      }
    }
    if (contexts.isEmpty()) {
      return NONE;
    }
    return new ForkPlan(innermostSharedContext(contexts));
  }

  /**
   * The innermost of several array contexts, which must all lie on one hierarchical line — the
   * outer levels then ride along as parent fields.
   *
   * @param contexts each array context mapped to the target field of the rule that introduced it
   */
  private static List<String> innermostSharedContext(Map<List<String>, String> contexts)
      throws FatalAdapterException {
    List<String> innermost =
        contexts.keySet().stream().max(Comparator.comparingInt(List::size)).orElseThrow();
    for (Map.Entry<List<String>, String> context : contexts.entrySet()) {
      if (!isPrefixOf(context.getKey(), innermost)) {
        throw new FatalAdapterException(
            AdapterErrorCode.NIFI_MAPPING_ERROR,
            "cannot map independent source arrays '"
                + describe(context.getKey())
                + "' (rule '"
                + context.getValue()
                + "') and '"
                + describe(innermost)
                + "' (rule '"
                + contexts.get(innermost)
                + "') onto one target: their elements pair in no defined order; map them in"
                + " separate mapping nodes");
      }
    }
    return innermost;
  }

  /**
   * Whether a rule reads at least one source from below the forked array — a value that varies per
   * record the fan-out produces. A source below an outer array is shared by every record forked
   * from the same outer element.
   *
   * @param rule the rule's value node; a rule with no source at all (a literal) reads no element
   */
  public boolean readsAnElement(ValueNode rule) {
    return switch (rule) {
      case CopyNode copy -> {
        try {
          yield isBelow(JsonPaths.parse(copy.sourcePath()), forkedArray);
        } catch (IllegalArgumentException malformed) {
          // Left for the compiler to reject with its own message rather than second-guessed here.
          yield false;
        }
      }
      case ConstNode ignored -> false;
      case ConcatNode concat -> concat.inputs().stream().anyMatch(this::readsAnElement);
      case ConvertNode convert -> readsAnElement(convert.input());
      case GeoPointNode geoPoint ->
          readsAnElement(geoPoint.lon()) || readsAnElement(geoPoint.lat());
    };
  }

  private static void collectArrayContexts(
      String targetPath, ValueNode node, Map<List<String>, String> contexts)
      throws FatalAdapterException {
    switch (node) {
      case CopyNode copy -> {
        JsonPaths.ParsedPath path = parse(copy.sourcePath());
        if (path.hasArrayContext()) {
          contexts.putIfAbsent(path.arrayContext(), targetPath);
        }
      }
      case ConstNode ignored -> {}
      case ConcatNode concat -> {
        for (ValueNode input : concat.inputs()) {
          collectArrayContexts(targetPath, input, contexts);
        }
      }
      case ConvertNode convert -> collectArrayContexts(targetPath, convert.input(), contexts);
      case GeoPointNode geoPoint -> {
        collectArrayContexts(targetPath, geoPoint.lon(), contexts);
        collectArrayContexts(targetPath, geoPoint.lat(), contexts);
      }
    }
  }

  private static JsonPaths.ParsedPath parse(String path) throws FatalAdapterException {
    try {
      return JsonPaths.parse(path);
    } catch (IllegalArgumentException e) {
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_MAPPING_ERROR,
          e,
          "invalid source CORE path '" + path + "': " + e.getMessage());
    }
  }

  private static boolean isPrefixOf(List<String> candidate, List<String> path) {
    return candidate.size() <= path.size() && path.subList(0, candidate.size()).equals(candidate);
  }

  /**
   * Whether a target path selects into an array of its own, which the rule builds from its own
   * source array. A malformed path is left for the compiler to reject with its own message.
   */
  private static boolean keepsItsArrayLevel(String targetPath) {
    try {
      return JsonPaths.parse(targetPath).hasArrayContext();
    } catch (IllegalArgumentException malformed) {
      return false;
    }
  }

  private static String describe(List<String> context) {
    return "$." + String.join(".", context);
  }
}
