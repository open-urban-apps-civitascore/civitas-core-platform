/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.mapping;

import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;

/**
 * A date pattern of a Mapping, checked for JSLT's {@code parse-time} and {@code format-time}. These
 * use {@link java.text.SimpleDateFormat}, but the Mapping states {@link
 * java.time.format.DateTimeFormatter} patterns, so only a pattern that means the same in both is
 * accepted.
 *
 * @param pattern the pattern as the Mapping states it
 * @param local the pattern without its trailing offset letters
 * @param offset a regular expression for the text that the offset letters read; it matches only the
 *     empty text when the pattern has no offset
 */
record JsltDatePattern(String pattern, String local, String offset) {

  private static final String LETTERS = "GyMdEaHhkKmsSX";
  private static final String RESERVED = "[]{}#";
  private static final String HOURS = "[+-](0[0-9]|1[0-8])";
  private static final String MINUTES = "[0-5][0-9]";
  private static final String OFFSET_RULE = "an offset must be 'X', 'XX' or 'XXX' at the end";

  /**
   * Checks the pattern and splits off its offset.
   *
   * @throws FatalAdapterException {@code NIFI_MAPPING_ERROR} if the pattern uses a letter whose
   *     meaning or count differs between the two formatters or that is not supported, a fraction
   *     other than {@code SSS}, a two-digit year, an offset that does not end the pattern, or an
   *     unclosed quote
   */
  static JsltDatePattern parse(String pattern) throws FatalAdapterException {
    String unquoted = unquoted(pattern);
    int offsetStart = pattern.length();
    int start = 0;
    while (start < unquoted.length()) {
      char c = unquoted.charAt(start);
      int end = start;
      while (end < unquoted.length() && unquoted.charAt(end) == c) {
        end++;
      }
      requireSupported(pattern, c, end - start);
      if (c == 'X') {
        if (end != pattern.length()) {
          throw reject(pattern, OFFSET_RULE);
        }
        offsetStart = start;
      }
      start = end;
    }
    return new JsltDatePattern(
        pattern, pattern.substring(0, offsetStart), offsetRegex(pattern.length() - offsetStart));
  }

  /** The pattern with each quote and each quoted character replaced by a space. */
  private static String unquoted(String pattern) throws FatalAdapterException {
    StringBuilder unquoted = new StringBuilder(pattern.length());
    boolean quoted = false;
    for (char c : pattern.toCharArray()) {
      if (c == '\'') {
        quoted = !quoted;
      }
      unquoted.append(quoted || c == '\'' ? ' ' : c);
    }
    if (quoted) {
      throw reject(pattern, "a quote is not closed");
    }
    return unquoted.toString();
  }

  private static void requireSupported(String pattern, char c, int count)
      throws FatalAdapterException {
    boolean letter = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    if (RESERVED.indexOf(c) >= 0 || (letter && LETTERS.indexOf(c) < 0)) {
      throw reject(pattern, "'" + c + "' is not supported");
    }
    String unsupportedCount = unsupportedCount(c, count);
    if (unsupportedCount != null) {
      throw reject(pattern, unsupportedCount);
    }
  }

  /** Why the number of repetitions of a letter is not supported, or null when it is. */
  private static String unsupportedCount(char c, int count) {
    return switch (c) {
      case 'S' -> count == 3 ? null : "a fraction of a second must be 'SSS'";
      case 'y' -> count == 2 ? "a two-digit year 'yy' is not supported" : null;
      case 'X' -> count > 3 ? OFFSET_RULE : null;
      case 'G' -> count >= 4 ? "'GGGG' or longer is not supported" : null;
      case 'M', 'E' -> count >= 5 ? "five or more '" + c + "' are not supported" : null;
      default -> null;
    };
  }

  private static String offsetRegex(int letters) {
    String offset =
        switch (letters) {
          case 0 -> "";
          case 1 -> "Z|" + HOURS;
          case 2 -> "Z|" + HOURS + MINUTES;
          default -> "Z|" + HOURS + ":" + MINUTES;
        };
    return "^(" + offset + ")\\z";
  }

  private static FatalAdapterException reject(String pattern, String reason) {
    return new FatalAdapterException(
        AdapterErrorCode.NIFI_MAPPING_ERROR, "date pattern '" + pattern + "': " + reason);
  }
}
