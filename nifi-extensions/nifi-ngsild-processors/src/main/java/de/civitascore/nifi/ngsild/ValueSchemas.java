/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.nifi.ngsild;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Checks the attribute values of an entity against the value schemas of its Data structure and
 * checks that the required attributes are present.
 *
 * <p>The schemas are the same as the {@code value_schemas} of the NGSI-LD guard plugin. Only the
 * draft-07 keywords type, enum, minimum, maximum, minLength, maxLength, pattern, format, items,
 * properties, required and additionalProperties are checked; other keywords are ignored. Of the
 * formats, date-time, date and time are checked; other formats are ignored.
 *
 * <p>The pattern checks of one record must end within the pattern timeout. The Data structure
 * author writes the pattern, but the data source writes the value, so a value could otherwise make
 * a pattern backtrack for a very long time and block a thread that all Pipelines share.
 */
final class ValueSchemas {

  private static final String PATTERN = "pattern";

  private static final Pattern DATE =
      Pattern.compile("([0-9]{4})-([0-9]{2})-([0-9]{2})", Pattern.DOTALL);
  private static final Pattern DATE_TIME =
      Pattern.compile("([0-9]{4})-([0-9]{2})-([0-9]{2})[Tt](.*)", Pattern.DOTALL);
  private static final Pattern TIME =
      Pattern.compile("([0-9]{2}):([0-9]{2})(?::([0-9]{2})(?:\\.([0-9]+))?)?(.*)", Pattern.DOTALL);
  private static final Pattern OFFSET =
      Pattern.compile("[+-]([0-9]{2}):([0-9]{2})(?::([0-9]{2}))?", Pattern.DOTALL);
  private static final int MONTHS = 12;
  private static final int MAX_HOUR = 23;
  private static final int MAX_MINUTE = 59;
  private static final int MAX_FRACTION_DIGITS = 9;
  private static final int SECONDS_PER_MINUTE = 60;
  private static final int SECONDS_PER_HOUR = 3600;
  private static final int MAX_OFFSET_SECONDS = 18 * SECONDS_PER_HOUR;

  private final Map<String, JsonNode> schemas;
  private final List<String> required;
  private final Map<String, Pattern> patterns;

  private ValueSchemas(
      Map<String, JsonNode> schemas, List<String> required, Map<String, Pattern> patterns) {
    this.schemas = schemas;
    this.required = required;
    this.patterns = patterns;
  }

  /**
   * Parses the Value Schemas and the Required Attributes properties. A null text means none.
   *
   * @throws IllegalArgumentException when a text is not valid
   */
  static ValueSchemas parse(ObjectMapper mapper, String schemasJson, String requiredJson) {
    Map<String, JsonNode> schemas = new LinkedHashMap<>();
    Map<String, Pattern> patterns = new HashMap<>();
    if (schemasJson != null) {
      JsonNode parsed = readTree(mapper, schemasJson);
      if (!parsed.isObject()) {
        throw new IllegalArgumentException("the value schemas are not a JSON object");
      }
      for (Map.Entry<String, JsonNode> entry : parsed.properties()) {
        if (!entry.getValue().isObject() && !entry.getValue().isBoolean()) {
          throw new IllegalArgumentException(
              "the value schema of '" + entry.getKey() + "' is not a JSON object");
        }
        compilePatterns(entry.getValue(), patterns);
        schemas.put(entry.getKey(), entry.getValue());
      }
    }
    return new ValueSchemas(
        Collections.unmodifiableMap(schemas),
        parseRequired(mapper, requiredJson),
        Collections.unmodifiableMap(patterns));
  }

  private static List<String> parseRequired(ObjectMapper mapper, String requiredJson) {
    List<String> required = new ArrayList<>();
    if (requiredJson == null) {
      return required;
    }
    JsonNode parsed = readTree(mapper, requiredJson);
    if (!parsed.isArray()) {
      throw new IllegalArgumentException("the required attributes are not a JSON array");
    }
    for (JsonNode name : parsed) {
      if (!name.isTextual()) {
        throw new IllegalArgumentException("a required attribute is not a string");
      }
      required.add(name.asText());
    }
    return Collections.unmodifiableList(required);
  }

  /**
   * Checks the entity in normalized form. All pattern checks of the entity together may take at
   * most the pattern timeout.
   *
   * @throws IllegalArgumentException that names the attribute and the cause
   */
  void check(JsonNode entity, Map<String, AttributeType> types, Duration patternTimeout) {
    Deadline deadline = new Deadline(System.nanoTime() + patternTimeout.toNanos(), patternTimeout);
    for (String name : required) {
      if (!entity.has(name)) {
        throw new IllegalArgumentException("the required attribute '" + name + "' is missing");
      }
    }
    for (Map.Entry<String, JsonNode> entry : schemas.entrySet()) {
      String name = entry.getKey();
      AttributeType type = types.get(name);
      JsonNode attribute = entity.get(name);
      if (type == null || attribute == null) {
        continue;
      }
      checkInstances(name, entry.getValue(), type, attribute, deadline);
    }
  }

  /** A multi-attribute is a list of instances; each instance has its own value. */
  private void checkInstances(
      String name, JsonNode schema, AttributeType type, JsonNode attribute, Deadline deadline) {
    List<JsonNode> instances = new ArrayList<>();
    if (attribute.isArray()) {
      attribute.forEach(instances::add);
    } else {
      instances.add(attribute);
    }
    for (JsonNode instance : instances) {
      String cause = violation(schema, instance.get(type.valueKey()), "", deadline);
      if (cause != null) {
        throw new IllegalArgumentException(
            "the value of the attribute '" + name + "' is not valid: " + cause);
      }
    }
  }

  /** Returns why the value does not match the schema, or null when it matches. */
  private String violation(JsonNode schema, JsonNode value, String path, Deadline deadline) {
    if (schema.isBoolean()) {
      return schema.asBoolean() ? null : at(path) + "no value is allowed";
    }
    if (!schema.isObject() || value == null) {
      return null;
    }
    String cause = typeViolation(schema.get("type"), value);
    if (cause == null) {
      cause = enumViolation(schema.get("enum"), value);
    }
    if (cause == null && value.isNumber()) {
      cause = numberViolation(schema, value);
    }
    if (cause == null && value.isTextual()) {
      cause = textViolation(schema, value.asText(), deadline);
    }
    if (cause != null) {
      return at(path) + cause;
    }
    if (value.isArray()) {
      return arrayViolation(schema.get("items"), value, path, deadline);
    }
    if (value.isObject()) {
      return objectViolation(schema, value, path, deadline);
    }
    return null;
  }

  private static String typeViolation(JsonNode type, JsonNode value) {
    if (type == null) {
      return null;
    }
    if (type.isTextual()) {
      return hasType(value, type.asText()) ? null : "the value is not of type " + type.asText();
    }
    if (type.isArray()) {
      for (JsonNode one : type) {
        if (hasType(value, one.asText())) {
          return null;
        }
      }
      return "the value is not of type " + type;
    }
    return null;
  }

  private static boolean hasType(JsonNode value, String type) {
    return switch (type) {
      case "string" -> value.isTextual();
      case "number" -> value.isNumber();
      case "integer" ->
          value.isIntegralNumber()
              || value.isNumber() && value.decimalValue().stripTrailingZeros().scale() <= 0;
      case "boolean" -> value.isBoolean();
      case "object" -> value.isObject();
      case "array" -> value.isArray();
      case "null" -> value.isNull();
      default -> false;
    };
  }

  private static String enumViolation(JsonNode allowed, JsonNode value) {
    if (allowed == null || !allowed.isArray()) {
      return null;
    }
    for (JsonNode one : allowed) {
      if (sameValue(one, value)) {
        return null;
      }
    }
    return "the value is not one of " + allowed;
  }

  private static boolean sameValue(JsonNode one, JsonNode other) {
    if (one.isNumber() && other.isNumber()) {
      return one.decimalValue().compareTo(other.decimalValue()) == 0;
    }
    return one.equals(other);
  }

  private static String numberViolation(JsonNode schema, JsonNode value) {
    JsonNode minimum = schema.get("minimum");
    if (minimum != null
        && minimum.isNumber()
        && value.decimalValue().compareTo(minimum.decimalValue()) < 0) {
      return "the value is less than the minimum " + minimum;
    }
    JsonNode maximum = schema.get("maximum");
    if (maximum != null
        && maximum.isNumber()
        && value.decimalValue().compareTo(maximum.decimalValue()) > 0) {
      return "the value is greater than the maximum " + maximum;
    }
    return null;
  }

  private String textViolation(JsonNode schema, String text, Deadline deadline) {
    int length = text.codePointCount(0, text.length());
    JsonNode minLength = schema.get("minLength");
    if (minLength != null && minLength.canConvertToInt() && length < minLength.asInt()) {
      return "the value is shorter than " + minLength.asInt() + " characters";
    }
    JsonNode maxLength = schema.get("maxLength");
    if (maxLength != null && maxLength.canConvertToInt() && length > maxLength.asInt()) {
      return "the value is longer than " + maxLength.asInt() + " characters";
    }
    JsonNode pattern = schema.get(PATTERN);
    if (pattern != null && pattern.isTextual()) {
      String cause = patternViolation(pattern.asText(), text, deadline);
      if (cause != null) {
        return cause;
      }
    }
    JsonNode format = schema.get("format");
    if (format != null && format.isTextual() && !hasFormat(text, format.asText())) {
      return "the value is not a " + format.asText();
    }
    return null;
  }

  private String patternViolation(String pattern, String text, Deadline deadline) {
    try {
      if (patterns.get(pattern).matcher(new DeadlineText(text, deadline)).find()) {
        return null;
      }
      return "the value does not match the pattern " + pattern;
    } catch (PatternTimeoutException e) {
      return "the check against the pattern "
          + pattern
          + " took longer than the pattern timeout of "
          + deadline.timeout().toMillis()
          + " ms";
    }
  }

  /**
   * Whether the text has the format. The rules are those of the NGSI-LD guard plugin ({@code
   * FORMATS} in rules.lua), which is the reference (H-5): the forms of ISO_OFFSET_DATE_TIME,
   * ISO_LOCAL_DATE and ISO_OFFSET_TIME with seconds optional, a fraction of 1 to 9 digits, the
   * offset Z or +-HH:MM[:SS] up to 18 hours, and real calendar days. Other formats are annotations
   * only, as in the plugin. The test reads the shared vectors of the plugin.
   */
  static boolean hasFormat(String text, String format) {
    return switch (format) {
      case "date-time" -> isDateTime(text);
      case "date" -> isDate(text);
      case "time" -> isOffsetTime(text);
      default -> true;
    };
  }

  private static boolean isDateTime(String text) {
    Matcher matcher = DATE_TIME.matcher(text);
    return matcher.matches()
        && isCalendarDay(matcher.group(1), matcher.group(2), matcher.group(3))
        && isOffsetTime(matcher.group(4));
  }

  private static boolean isDate(String text) {
    Matcher matcher = DATE.matcher(text);
    return matcher.matches() && isCalendarDay(matcher.group(1), matcher.group(2), matcher.group(3));
  }

  private static boolean isCalendarDay(String year, String month, String day) {
    int y = Integer.parseInt(year);
    int m = Integer.parseInt(month);
    int d = Integer.parseInt(day);
    if (m < 1 || m > MONTHS || d < 1) {
      return false;
    }
    return d <= YearMonth.of(y, m).lengthOfMonth();
  }

  /** HH:MM[:SS[.fraction]] followed by an offset. */
  private static boolean isOffsetTime(String text) {
    Matcher time = TIME.matcher(text);
    if (!time.matches()
        || Integer.parseInt(time.group(1)) > MAX_HOUR
        || Integer.parseInt(time.group(2)) > MAX_MINUTE
        || time.group(3) != null && Integer.parseInt(time.group(3)) > MAX_MINUTE
        || time.group(4) != null && time.group(4).length() > MAX_FRACTION_DIGITS) {
      return false;
    }
    String offset = time.group(5);
    if ("Z".equals(offset) || "z".equals(offset)) {
      return true;
    }
    Matcher zone = OFFSET.matcher(offset);
    if (!zone.matches()) {
      return false;
    }
    int hours = Integer.parseInt(zone.group(1));
    int minutes = Integer.parseInt(zone.group(2));
    int seconds = zone.group(3) == null ? 0 : Integer.parseInt(zone.group(3));
    return minutes <= MAX_MINUTE
        && seconds <= MAX_MINUTE
        && hours * SECONDS_PER_HOUR + minutes * SECONDS_PER_MINUTE + seconds <= MAX_OFFSET_SECONDS;
  }

  private String arrayViolation(JsonNode items, JsonNode value, String path, Deadline deadline) {
    if (items == null) {
      return null;
    }
    for (int index = 0; index < value.size(); index++) {
      JsonNode itemSchema = items.isArray() ? items.get(index) : items;
      if (itemSchema != null) {
        String cause = violation(itemSchema, value.get(index), path + "/" + index, deadline);
        if (cause != null) {
          return cause;
        }
      }
    }
    return null;
  }

  private String objectViolation(JsonNode schema, JsonNode value, String path, Deadline deadline) {
    JsonNode requiredMembers = schema.get("required");
    if (requiredMembers != null && requiredMembers.isArray()) {
      for (JsonNode member : requiredMembers) {
        if (!value.has(member.asText())) {
          return at(path) + "the member '" + member.asText() + "' is missing";
        }
      }
    }
    return membersViolation(schema, value, path, deadline);
  }

  private String membersViolation(JsonNode schema, JsonNode value, String path, Deadline deadline) {
    JsonNode properties = schema.get("properties");
    JsonNode additional = schema.get("additionalProperties");
    for (Map.Entry<String, JsonNode> member : value.properties()) {
      JsonNode memberSchema =
          properties == null || !properties.isObject() ? null : properties.get(member.getKey());
      if (memberSchema == null) {
        memberSchema = additional;
      }
      if (memberSchema != null) {
        String cause =
            violation(memberSchema, member.getValue(), path + "/" + member.getKey(), deadline);
        if (cause != null) {
          return cause;
        }
      }
    }
    return null;
  }

  private static String at(String path) {
    return path.isEmpty() ? "" : "at " + path + ": ";
  }

  private static JsonNode readTree(ObjectMapper mapper, String json) {
    try {
      JsonNode parsed = mapper.readTree(json);
      if (parsed == null) {
        throw new IllegalArgumentException("not valid JSON: the text is empty");
      }
      return parsed;
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("not valid JSON: " + e.getOriginalMessage(), e);
    }
  }

  /** Compiles every pattern of the schema once, so that an invalid pattern fails validation. */
  private static void compilePatterns(JsonNode schema, Map<String, Pattern> patterns) {
    if (!schema.isObject()) {
      return;
    }
    JsonNode pattern = schema.get(PATTERN);
    if (pattern != null && pattern.isTextual()) {
      try {
        patterns.computeIfAbsent(pattern.asText(), Pattern::compile);
      } catch (PatternSyntaxException e) {
        throw new IllegalArgumentException(
            "the pattern '" + pattern.asText() + "' is not valid", e);
      }
    }
    List<JsonNode> children = new ArrayList<>();
    JsonNode items = schema.get("items");
    if (items != null) {
      if (items.isArray()) {
        items.forEach(children::add);
      } else {
        children.add(items);
      }
    }
    JsonNode properties = schema.get("properties");
    if (properties != null && properties.isObject()) {
      properties.forEach(children::add);
    }
    JsonNode additional = schema.get("additionalProperties");
    if (additional != null) {
      children.add(additional);
    }
    for (JsonNode child : children) {
      compilePatterns(child, patterns);
    }
  }

  /** The point in time (System.nanoTime) at which the pattern checks of one record must end. */
  private record Deadline(long nanos, Duration timeout) {}

  /** Thrown inside a pattern match when the deadline has passed. */
  private static final class PatternTimeoutException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    PatternTimeoutException() {
      super(null, null, false, false);
    }
  }

  /**
   * A text that stops the pattern match that reads it when the deadline has passed. The matcher
   * reads every character through charAt, so a match that backtracks a long time also calls charAt
   * often. The clock is read only on every 256th call to keep the check cheap.
   */
  private static final class DeadlineText implements CharSequence {

    private static final int CHECK_INTERVAL = 0xFF;

    private final CharSequence text;
    private final Deadline deadline;
    private int reads;

    DeadlineText(CharSequence text, Deadline deadline) {
      this.text = text;
      this.deadline = deadline;
    }

    @Override
    public char charAt(int index) {
      reads++;
      if ((reads & CHECK_INTERVAL) == 0 && System.nanoTime() - deadline.nanos() > 0) {
        throw new PatternTimeoutException();
      }
      return text.charAt(index);
    }

    @Override
    public int length() {
      return text.length();
    }

    @Override
    public CharSequence subSequence(int start, int end) {
      return new DeadlineText(text.subSequence(start, end), deadline);
    }

    @Override
    public String toString() {
      return text.toString();
    }
  }
}
