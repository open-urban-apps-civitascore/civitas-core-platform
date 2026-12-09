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

import java.util.Arrays;
import java.util.Optional;

/**
 * The JSON type that a copy into a target with more than one type declares for its value. The sink
 * reads every source value as text, so without it a number or a boolean reaches the target as a
 * string.
 */
public enum CopyValueType {
  /** The source value is an integer. */
  INTEGER("Integer"),
  /** The source value is a number. */
  NUMBER("Number"),
  /** The source value is a boolean. */
  BOOLEAN("Boolean"),
  /**
   * The source value can be text, a number or a boolean ("Multiple data types"). Its type is
   * decided for each value: a number or a boolean literal is written as such, any other value as a
   * string. A text that looks like a number or a boolean also becomes one.
   */
  ANY("Any");

  private final String jsonName;

  CopyValueType(String jsonName) {
    this.jsonName = jsonName;
  }

  /** The name in a mapping document ({@code valueType} of a copy). */
  public String jsonName() {
    return jsonName;
  }

  /** The value type with this name in a mapping document, if there is one. */
  public static Optional<CopyValueType> fromJsonName(String name) {
    return Arrays.stream(values()).filter(type -> type.jsonName.equals(name)).findFirst();
  }
}
