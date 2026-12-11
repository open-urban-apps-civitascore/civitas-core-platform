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

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Parses the CORE Mapping path dialect. */
final class JsonPaths {

  private static final Pattern SEGMENT = Pattern.compile("[^\\[\\]]+(\\[\\d{0,9}\\])?");

  private JsonPaths() {}

  /** A parsed CORE path and the position of its innermost array selector. */
  record ParsedPath(List<String> segments, int lastArraySegment) {
    ParsedPath {
      segments = List.copyOf(segments);
    }

    boolean hasArrayContext() {
      return lastArraySegment >= 0;
    }

    /** Path from the root through the innermost array selector, in CORE notation. */
    List<String> arrayContext() {
      return hasArrayContext() ? segments.subList(0, lastArraySegment + 1) : List.of();
    }

    /** Segments below the innermost array selector. */
    List<String> suffixWithinArray() {
      return hasArrayContext() ? segments.subList(lastArraySegment + 1, segments.size()) : segments;
    }
  }

  /**
   * Parses the deliberately small CORE path dialect emitted by the mapping editor. Property names
   * are dot-separated; a segment may end in one selector, {@code []} or a fixed index such as
   * {@code [0]}. Any other segment is rejected, so malformed tenant input never becomes a
   * different, apparently valid path or code in a generated expression.
   *
   * @throws IllegalArgumentException if a segment is empty, carries any other selector or bracket,
   *     or contains an Expression Language metacharacter
   */
  static ParsedPath parse(String jsonPath) {
    if (jsonPath == null || jsonPath.isBlank() || "$".equals(jsonPath)) {
      return new ParsedPath(List.of(), -1);
    }
    String path = jsonPath;
    if (path.startsWith("$")) {
      path = path.substring(1);
    }
    if (path.startsWith(".")) {
      path = path.substring(1);
    }
    if (path.isEmpty()) {
      return new ParsedPath(List.of(), -1);
    }

    String[] rawSegments = path.split("\\.", -1);
    List<String> segments = new ArrayList<>(rawSegments.length);
    int lastArraySegment = -1;
    for (String segment : rawSegments) {
      if (segment.isEmpty()) {
        throw new IllegalArgumentException(
            "CORE path contains an empty property segment: " + jsonPath);
      }
      rejectExpressionLanguage(segment, jsonPath);
      if (!SEGMENT.matcher(segment).matches()) {
        throw new IllegalArgumentException(
            "CORE path segment '"
                + segment
                + "' is not a property name with an optional '[]' or '[<index>]' selector: "
                + jsonPath);
      }
      segments.add(segment);
      if (segment.contains("[]")) {
        lastArraySegment = segments.size() - 1;
      }
    }
    return new ParsedPath(segments, lastArraySegment);
  }

  /**
   * Rejects the Expression Language metacharacters in a property segment. A path segment is written
   * into the EL-enabled {@code JSLT Transformation} property; no legitimate CORE property name
   * contains these, so rejecting is free and spares escaping.
   */
  private static void rejectExpressionLanguage(String segment, String jsonPath) {
    for (char metacharacter : new char[] {'$', '{', '}'}) {
      if (segment.indexOf(metacharacter) >= 0) {
        throw new IllegalArgumentException(
            "CORE path segment '"
                + segment
                + "' contains '"
                + metacharacter
                + "', which NiFi would evaluate as an Expression Language reference: "
                + jsonPath);
      }
    }
  }
}
