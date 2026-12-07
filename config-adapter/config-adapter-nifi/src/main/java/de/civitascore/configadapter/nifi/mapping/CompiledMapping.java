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

import de.civitascore.configadapter.nifi.mapping.RecordPathCompiler.ReplacementStrategy;
import de.civitascore.configadapter.nifi.mapping.RecordPathCompiler.UpdateRecordProperty;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The compiled output of one mapping node — the unit the flow builder turns into that node's own
 * {@code UpdateRecord} processor chain. A pipeline may chain several mapping nodes; each keeps its
 * compiled properties separate so the processors materialize per node, in flow order.
 *
 * @param properties the node's {@code UpdateRecord} properties, in mapping order
 * @param fork the array fan-out this node needs ahead of its own properties; the properties are
 *     already compiled against the post-fork record shape
 */
public record CompiledMapping(List<UpdateRecordProperty> properties, ForkPlan fork)
    implements CompiledTransform {
  public CompiledMapping {
    properties = List.copyOf(properties);
    Objects.requireNonNull(fork, "fork");
  }

  /**
   * The projection that ends this node: a root replacement that rebuilds every record from the
   * top-level fields the mapping writes, so the output holds the fields of the target and nothing
   * of the source. {@code UpdateRecord} only adds and overwrites fields; without the projection
   * every unmapped source field reaches the sink (H-12).
   *
   * <p>{@code recordOf} keeps the value and the type of each field, a null value included, and a
   * field the mapping wrote below a top-level field (e.g. {@code /a/b}, {@code /items[*]/x}) keeps
   * its whole top-level field. The field names are compared case-sensitively.
   *
   * @return the root property, or empty when the node writes no field or replaces the root itself
   */
  public Optional<UpdateRecordProperty> projection() {
    Set<String> fields = new LinkedHashSet<>();
    for (UpdateRecordProperty property : properties) {
      String field = topLevelField(property.recordPath());
      if (field.isEmpty()) {
        // The mapping replaces the whole record; its own result is the target.
        return Optional.empty();
      }
      fields.add(field);
    }
    if (fields.isEmpty()) {
      return Optional.empty();
    }
    List<String> arguments = new ArrayList<>();
    for (String field : fields) {
      String name = RecordPathCompiler.quote(field);
      arguments.add(name + ", /" + name);
    }
    return Optional.of(
        new UpdateRecordProperty(
            "/",
            "recordOf(" + String.join(", ", arguments) + ")",
            ReplacementStrategy.RECORD_PATH_VALUE));
  }

  /**
   * The first field of a destination RecordPath: {@code /a/b} and {@code /a[*]/b} give {@code a}.
   */
  private static String topLevelField(String recordPath) {
    String path = recordPath.startsWith("/") ? recordPath.substring(1) : recordPath;
    int end = path.length();
    for (char separator : new char[] {'/', '['}) {
      int index = path.indexOf(separator);
      if (index >= 0 && index < end) {
        end = index;
      }
    }
    return path.substring(0, end);
  }
}
