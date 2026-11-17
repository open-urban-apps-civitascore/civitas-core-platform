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

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * A single target-field rule in a CORE Mapping. A value is either a copy of a source path, a
 * constant, a concatenation, or a type conversion. The sealed hierarchy lets the RecordPath
 * compiler exhaustively pattern-match over the rule kinds.
 */
public sealed interface ValueNode
    permits ValueNode.CopyNode,
        ValueNode.ConstNode,
        ValueNode.ConcatNode,
        ValueNode.ConvertNode,
        ValueNode.GeoPointNode {

  /** The source paths that this rule reads, in rule order; empty for a Literal. */
  default List<String> sourcePaths() {
    return switch (this) {
      case CopyNode copy -> List.of(copy.sourcePath());
      case ConstNode ignored -> List.of();
      case ConcatNode concat ->
          concat.inputs().stream().flatMap(input -> input.sourcePaths().stream()).toList();
      case ConvertNode convert -> convert.input().sourcePaths();
      case GeoPointNode point ->
          Stream.concat(point.lon().sourcePaths().stream(), point.lat().sourcePaths().stream())
              .toList();
    };
  }

  /**
   * Copies the value at {@code sourcePath} (a source JSONPath) into the target field. This is also
   * the parsed form of the shorthand {@code "$.target": "$.source"}.
   *
   * @param sourcePath the source JSONPath
   * @param valueType the JSON type of the copied value for a target that allows more than one type,
   *     otherwise null
   */
  record CopyNode(String sourcePath, CopyValueType valueType) implements ValueNode {
    public CopyNode {
      Objects.requireNonNull(sourcePath, "sourcePath");
    }

    /** A copy without a declared value type. */
    public CopyNode(String sourcePath) {
      this(sourcePath, null);
    }
  }

  /**
   * A constant literal value for the target field.
   *
   * @param value the literal value (String, Number, Boolean, or null)
   * @param valueType the optional declared value type (may be null)
   */
  record ConstNode(Object value, String valueType) implements ValueNode {}

  /**
   * Concatenates the rendered inputs, optionally joined by a separator.
   *
   * @param separator the separator inserted between inputs (may be null)
   * @param inputs the ordered inputs
   */
  record ConcatNode(String separator, List<ValueNode> inputs) implements ValueNode {
    public ConcatNode {
      inputs = List.copyOf(inputs);
    }
  }

  /**
   * Applies a type conversion to a nested input value. {@code toDate}/{@code format} require a
   * non-blank pattern, which this constructor enforces. The converse half — a non-date op must not
   * carry a pattern — is enforced upstream by {@code MappingConfigParser}, which rejects a stray
   * pattern (with a user-facing error) before this node is constructed; together they keep an
   * illegal combination from reaching the RecordPath compiler.
   *
   * @param op the conversion operation
   * @param input the value to convert
   * @param pattern the format/parse pattern (required for date parsing except epoch input)
   * @param unit epoch unit for {@code toDateTime}, otherwise null
   */
  record ConvertNode(ConversionOp op, ValueNode input, String pattern, String unit)
      implements ValueNode {
    public ConvertNode(ConversionOp op, ValueNode input, String pattern) {
      this(op, input, pattern, null);
    }

    public ConvertNode {
      Objects.requireNonNull(op, "op");
      Objects.requireNonNull(input, "input");
      if (op.requiresPattern() && unit == null && (pattern == null || pattern.isBlank())) {
        throw new IllegalArgumentException(op.rawOp() + " requires a non-blank pattern");
      }
      if (unit != null && (op != ConversionOp.TO_DATE_TIME || pattern != null)) {
        throw new IllegalArgumentException(
            "epoch unit is only valid for toDateTime without pattern");
      }
      if (unit != null && !"seconds".equals(unit) && !"milliseconds".equals(unit)) {
        throw new IllegalArgumentException("unsupported epoch unit: " + unit);
      }
    }
  }

  /**
   * Builds a geometry point from two named scalar operands ({@code lon}/{@code lat}) — named rather
   * than positional, so it is its own node kind, not a {@link ConvertNode} (single input) or {@link
   * ConcatNode} (ordered list). Rendered sink-dependently by the compiler (see {@link
   * GeometryEncoding}).
   *
   * @param lon the longitude value (X)
   * @param lat the latitude value (Y)
   */
  record GeoPointNode(ValueNode lon, ValueNode lat) implements ValueNode {
    public GeoPointNode {
      Objects.requireNonNull(lon, "lon");
      Objects.requireNonNull(lat, "lat");
    }
  }
}
