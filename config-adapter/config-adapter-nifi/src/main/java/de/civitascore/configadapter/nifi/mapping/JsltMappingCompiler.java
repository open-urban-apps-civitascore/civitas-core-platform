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

import com.fasterxml.jackson.core.io.JsonStringEncoder;
import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.model.AdapterErrorCode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConcatNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConstNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.ConvertNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.CopyNode;
import de.civitascore.configadapter.nifi.mapping.ValueNode.GeoPointNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Compiles a mapping into a JSLT expression for NiFi's {@code JSLTTransformJSON}. The expression
 * reads an array of source records and returns their target records as one array: per source record
 * one target record, or one per element of the source array the mapping fans out over.
 *
 * <p>Tenant text (Literals, field names, separators and date patterns) reaches the expression only
 * as JSON string literals, and tenant numbers (numeric Literals, array indexes) only after the
 * compiler has parsed them, so tenant input can add neither JSLT syntax nor an {@code import}. When
 * a value does not convert, a date text is not read exactly by its pattern, or a fan-out yields no
 * record because the arrays on its path are empty or missing, the source record yields one marker
 * record instead of its target records. The marker holds only {@link #ERROR_FIELD}: the operation,
 * the target field and the reason, never the value.
 *
 * <p>With a source Data structure, the expression first reduces the record to the declared fields
 * that the rules read, and a source path that reads an undeclared field is rejected. A field that
 * no rule reads is dropped without a check of its shape.
 */
public final class JsltMappingCompiler {

  private static final String ARRAY_SELECTOR = "[]";
  private static final int MAX_LITERAL_DIGITS = 100;

  /** The field of a marker record that carries why the Mapping failed for its source record. */
  public static final String ERROR_FIELD = "core_mapping_error";

  /** The FlowFile attribute that {@code PartitionRecord} lifts {@link #ERROR_FIELD} into. */
  public static final String FAILURE_ATTRIBUTE = "mapping.error";

  // A conversion returns a failure object instead of raising error(): JSLT has no try/catch, so an
  // error() fails the whole FlowFile and NiFi logs the value in the exception text. For the same
  // reason every lookup, index and loop checks the type first. JSLT has no value that source data
  // cannot also hold, so a failure object uses a key derived from the expression's hash.
  // parse-time is a lenient SimpleDateFormat: it rolls 32.13. over into the next year and ignores
  // trailing text, so parse-strict formats the parsed time back and requires the same text.
  // SimpleDateFormat reads SSS as a count of milliseconds, so date-time-text pads the fraction.
  private static final String FUNCTIONS =
      """
      def failure(reason) {"FAILURE_KEY": $reason}
      def fail(op, target, why) failure($op + " failed for target '" + $target + "': " + $why)
      def failed(value) is-object($value) and get-key($value, "FAILURE_KEY") != null
      def passes(value) $value == null or failed($value)
      def failures(value) if (failed($value)) [get-key($value, "FAILURE_KEY")] \
      else if (is-object($value)) flatten([for ($value) failures(.value)]) \
      else if (is-array($value)) flatten([for ($value) failures(.)]) else []
      def field(value, key, path) if (passes($value)) $value \
      else if (is-object($value)) get-key($value, $key) \
      else failure("read failed for '" + $path + "': a value on the path is not an object")
      def element(value, index, path) if (passes($value)) $value \
      else if (is-array($value)) $value[$index] \
      else failure("read failed for '" + $path + "': a value on the path is not an array")
      def elements(array, path) if ($array == null or is-array($array)) $array \
      else if (failed($array)) [$array] \
      else [failure("read failed for '" + $path + "': the value is not an array")]
      def merge(fields, base, target) if ($base == null) $fields else if (failed($base)) $base \
      else if (is-object($base)) $fields + $base \
      else fail("map", $target, "the value is not an object")
      def finite(n) is-number($n) and $n >= -1.7976931348623157E308 \
      and $n <= 1.7976931348623157E308
      def epoch-in-years(seconds) $seconds >= -12219292800 and $seconds < 253402300800
      def text-or-null(value) if (passes($value)) $value else string($value)
      def to-int(value, target) if (passes($value)) $value \
      else let n = number($value, null) \
      if (not(finite($n))) fail("toInt", $target, "the value is not a number") \
      else if (not(-9.223372036854775808E18 < $n and $n < 9.223372036854775807E18)) \
      fail("toInt", $target, "the value is outside the 64-bit integer range") \
      else if (is-integer($n)) $n else if (round($n) == $n) round($n) \
      else fail("toInt", $target, "the value is not a whole number")
      def to-float(value, target) if (passes($value)) $value \
      else let n = number($value, null) \
      if (finite($n)) $n else fail("toFloat", $target, "the value is not a number")
      def to-uuid(value, target) if (passes($value)) $value \
      else if (is-string($value) and test($value, \
      "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\\\z")) $value \
      else fail("toUuid", $target, "the value is not a UUID")
      def reads-exactly(value, local, offset) let time = parse-time($value, $local, null) \
      let text = if ($time == null) null else format-time($time, $local) \
      $text != null and starts-with($value, $text) and test($value[size($text) : ], $offset)
      def parse-strict(op, value, pattern, local, offset, target) if (passes($value)) $value \
      else let time = if (is-string($value) and reads-exactly($value, $local, $offset)) \
      parse-time($value, $pattern, null) else null \
      if ($time == null) fail($op, $target, "the value does not match the date pattern") \
      else $time
      def format-parsed(time, format) if (passes($time)) $time else format-time($time, $format)
      def to-date(value, pattern, local, offset, target) \
      format-parsed(parse-strict("toDate", $value, $pattern, $local, $offset, $target), "yyyy-MM-dd")
      def to-date-time(value, pattern, local, offset, target) \
      format-parsed(parse-strict("toDateTime", $value, $pattern, $local, $offset, $target), \
      "yyyy-MM-dd'T'HH:mm:ss.SSSXXX")
      def epoch-to-date-time(value, divisor, target) \
      if (passes($value)) $value \
      else let n = number($value, null) \
      if (is-number($n) and epoch-in-years($n / $divisor)) \
      format-time($n / $divisor, "yyyy-MM-dd'T'HH:mm:ss.SSSXXX") \
      else if (is-number($n)) fail("toDateTime", $target, "the epoch is before 1582-10-15 or after 9999") \
      else if (is-string($value)) \
      format-parsed(parse-date-time("toDateTime", $value, $target), "yyyy-MM-dd'T'HH:mm:ss.SSSXXX") \
      else fail("toDateTime", $target, "the value is neither an epoch nor a date text")
      def format-date(value, pattern, target) if (passes($value)) $value \
      else if (is-number($value) and epoch-in-years($value / 1000)) \
      format-time($value / 1000, $pattern) \
      else if (is-number($value)) fail("format", $target, "the epoch is before 1582-10-15 or after 9999") \
      else if (not(is-string($value))) fail("format", $target, "the value is not a date text") \
      else if (test($value, "^[0-9]{4}-[0-9]{2}-[0-9]{2}\\\\z")) format-parsed(parse-strict("format", \
      $value, "yyyy-MM-dd", "yyyy-MM-dd", "^\\\\z", $target), $pattern) \
      else format-parsed(parse-date-time("format", $value, $target), $pattern)
      def parse-date-time(op, value, target) parse-strict($op, date-time-text($value), \
      "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ss.SSS", \
      "^(Z|[+-](0[0-9]|1[0-8]):[0-5][0-9])\\\\z", $target)
      def date-time-text(value) let parts = capture($value, \
      "^(?<local>[0-9-]{10}T[0-9:]{8})([.](?<fraction>[0-9]+))?(?<offset>Z|[+-][0-9:]{5})?\\\\z") \
      let fraction = (if ($parts.fraction) $parts.fraction else "") + "000" \
      if ($parts.local) $parts.local + "." + $fraction[0 : 3] \
      + (if ($parts.offset) $parts.offset else "Z") else $value
      def fan-out-elements(array, source) if ($array == null) [] else elements($array, $source)
      def concat-present(parts, separator) let bad = [for ($parts) . if (failed(.))] \
      let present = [for ($parts) string(.) if (. != null)] \
      if ($bad) $bad[0] else if ($present) join($present, $separator) else null
      def coordinates(lon, lat, target) if (failed($lon)) $lon else if (failed($lat)) $lat \
      else if ($lon == null and $lat == null) null \
      else if ($lon == null or $lat == null) fail("geoPoint", $target, "a coordinate is missing") \
      else [$lon, $lat]
      def wkt-point(lon, lat, target) let point = coordinates($lon, $lat, $target) \
      if (passes($point)) $point else "POINT(" + string($point[0]) + " " + string($point[1]) + ")"
      def geojson-point(lon, lat, target) let point = coordinates($lon, $lat, $target) \
      if (passes($point)) $point else to-json({"type": "Point", "coordinates": $point})
      def target-row(row) if (is-object($row)) \
      {for ($row) .key : .value if (.key != "ERROR_FIELD")} \
      else fail("map", "$", "the value is not an object")
      def table-row(row) {for ($row) .key : if (is-array(.value)) to-json(.value) else .value}
      """;

  private final Map<?, ?> sourceSchema;

  /**
   * Creates a compiler for mappings that read records of one source Data structure.
   *
   * @param sourceSchema the inlined source Data structure, or null when the mapping declares none
   */
  public JsltMappingCompiler(Map<String, Object> sourceSchema) {
    this.sourceSchema = sourceSchema == null ? Map.of() : sourceSchema;
  }

  /**
   * Compiles the mapping.
   *
   * @param geometry how a {@code geoPoint} is written: WKT text, or GeoJSON text that the FROST
   *     sink embeds as an object
   * @param tableRows whether the records are the rows of a database table; a top-level array then
   *     becomes JSON text, which the PostGIS sink binds to a JSONB column
   * @throws FatalAdapterException {@code NIFI_MAPPING_ERROR} if the mapping has no rules, a path is
   *     invalid, reads an undeclared field or an array outside its element, or if the fan-out
   *     cannot be derived
   */
  public JsltMapping compile(MappingConfig mapping, GeometryEncoding geometry, boolean tableRows)
      throws FatalAdapterException {
    if (mapping.fields().isEmpty()) {
      throw reject("the Mapping has no rules");
    }
    ForkPlan fork = ForkPlan.forMapping(mapping);
    return new JsltMapping(new Program(geometry).render(mapping, fork, tableRows));
  }

  /** An array of the source bound to a JSLT variable that holds its current element. */
  private record Scope(List<String> context, String variable, Map<?, ?> elementSchema) {}

  /** A JSLT expression that reads a source value, and the declared schema of that value. */
  private record Access(String expression, Map<?, ?> schema) {}

  /** One field of the target record tree. */
  private static final class TargetNode {
    private final String path;
    private ValueNode value;
    private final Map<String, TargetNode> children = new LinkedHashMap<>();

    private TargetNode(String path) {
      this.path = path;
    }
  }

  /** The state of one compilation: the projection functions and the next variable number. */
  private final class Program {
    private final GeometryEncoding geometry;
    private final Map<Map<?, ?>, String> projections = new LinkedHashMap<>();
    private final List<String> definitions = new ArrayList<>();
    private int nextVariable;

    private Program(GeometryEncoding geometry) {
      this.geometry = geometry;
    }

    private String render(MappingConfig mapping, ForkPlan fork, boolean tableRows)
        throws FatalAdapterException {
      TargetNode target = targetTree(mapping);
      List<ReadPath> reads = new ArrayList<>();
      collectReadPaths(target, reads);
      String root = project(readPart(sourceSchema, reads), ".", quote("$"));
      String rows =
          fork.required()
              ? "let rows = flatten("
                  + fanOut(target, fork.forkedArray(), List.of())
                  + ") if ($rows) $rows else [failure("
                  + quote(
                      "fan-out failed over source '"
                          + fork.describe()
                          + "': no array on the path has an element")
                  + ")]"
              : "[" + object(target, List.of(), null) + "]";
      String program =
          String.join("\n", definitions)
              + "\ndef target-rows(r) "
              + rows
              + "\ndef record-rows(r) let rows = [for (target-rows($r)) target-row(.)]"
              + " let failures = failures([$r, $rows])\n"
              + "if ($failures) [{"
              + quote(ERROR_FIELD)
              + ": $failures[0]}] else "
              + (tableRows ? "[for ($rows) table-row(.)]" : "$rows")
              + "\nflatten([for (if (is-array(.)) . else [.]) record-rows("
              + root
              + ")])";
      return withFunctions(program);
    }

    /** One record per element of the innermost forked array, with every outer level bound. */
    private String fanOut(TargetNode target, List<String> forkedArray, List<Scope> scopes)
        throws FatalAdapterException {
      int next = scopes.isEmpty() ? 0 : scopes.getLast().context().size();
      while (next < forkedArray.size() && !forkedArray.get(next).endsWith(ARRAY_SELECTOR)) {
        next++;
      }
      if (next == forkedArray.size()) {
        return object(target, scopes, null);
      }
      List<String> context = forkedArray.subList(0, next + 1);
      Access array = arrayField(context, scopes);
      Scope scope = scope(context, array);
      String elements = call("fan-out-elements", array.expression(), quote(describe(context)));
      String body = fanOut(target, forkedArray, with(scopes, scope));
      return loop(
          elements,
          scope,
          "if (failed($" + scope.variable() + ")) $" + scope.variable() + " else (" + body + ")");
    }

    /**
     * The value of a target field. A rule on the field itself is the base, and rules on its
     * children override the base's fields; without its own rule the field inherits the matching
     * field of its parent's base.
     */
    private String object(TargetNode node, List<Scope> scopes, String inherited)
        throws FatalAdapterException {
      String base = node.value == null ? inherited : value(node.value, scopes, quote(node.path));
      if (node.children.isEmpty()) {
        return base == null ? "null" : base;
      }
      String variable = base == null ? null : newVariable("b");
      List<String> fields = new ArrayList<>();
      for (Map.Entry<String, TargetNode> child : node.children.entrySet()) {
        String name = child.getKey();
        if (name.endsWith(ARRAY_SELECTOR)) {
          fields.add(quote(withoutSelector(name)) + ": " + array(child.getValue(), scopes));
        } else {
          String childBase =
              base == null ? null : call("field", "$" + variable, quote(name), quote(node.path));
          fields.add(quote(name) + ": " + object(child.getValue(), scopes, childBase));
        }
      }
      String fieldObject = "{" + String.join(", ", fields) + "}";
      if (base == null) {
        return fieldObject;
      }
      // JSLT allows a let only in a branch, a loop or a function body.
      return "if (true) let "
          + variable
          + " = "
          + base
          + " ("
          + call("merge", fieldObject, "$" + variable, quote(node.path))
          + ")";
    }

    /**
     * A target array: one element per element of the source array its rules read, or a single
     * element when its rules read no source array.
     */
    private String array(TargetNode node, List<Scope> scopes) throws FatalAdapterException {
      Set<List<String>> sourceArrays = new LinkedHashSet<>();
      collectUnboundArrays(node, scopes, sourceArrays);
      if (sourceArrays.isEmpty()) {
        return "[" + object(node, scopes, null) + "]";
      }
      if (sourceArrays.size() > 1) {
        throw reject(
            "a target array reads the independent source arrays "
                + sourceArrays.stream().map(JsltMappingCompiler::describe).toList()
                + "; their elements pair in no defined order");
      }
      List<String> context = sourceArrays.iterator().next();
      Access array = arrayField(context, scopes);
      Scope scope = scope(context, array);
      String elements = call("elements", array.expression(), quote(describe(context)));
      return loop(elements, scope, object(node, with(scopes, scope), null));
    }

    private Scope scope(List<String> context, Access array) {
      return new Scope(List.copyOf(context), newVariable("e"), child(array.schema(), "items"));
    }

    private String newVariable(String prefix) {
      String variable = prefix + nextVariable;
      nextVariable++;
      return variable;
    }

    /** The outermost array below the bound scopes that each source path of the subtree reads. */
    private void collectUnboundArrays(TargetNode node, List<Scope> scopes, Set<List<String>> found)
        throws FatalAdapterException {
      if (node.value != null) {
        for (String path : node.value.sourcePaths()) {
          firstUnboundArray(parse(path).segments(), scopes).ifPresent(found::add);
        }
      }
      for (TargetNode child : node.children.values()) {
        collectUnboundArrays(child, scopes, found);
      }
    }

    /**
     * @param target the target field as a JSLT string literal, for the failure reason
     */
    private String value(ValueNode node, List<Scope> scopes, String target)
        throws FatalAdapterException {
      return switch (node) {
        case CopyNode copy -> read(copy.sourcePath(), scopes);
        case ConstNode constant -> literal(constant);
        case ConcatNode concat -> {
          List<String> inputs = new ArrayList<>();
          for (ValueNode input : concat.inputs()) {
            inputs.add(value(input, scopes, target));
          }
          String separator = concat.separator() == null ? "" : concat.separator();
          yield call("concat-present", "[" + String.join(", ", inputs) + "]", quote(separator));
        }
        case ConvertNode convert ->
            convert(convert, value(convert.input(), scopes, target), target);
        case GeoPointNode point ->
            call(
                geometry == GeometryEncoding.WKT ? "wkt-point" : "geojson-point",
                value(point.lon(), scopes, target),
                value(point.lat(), scopes, target),
                target);
      };
    }

    private String read(String path, List<Scope> scopes) throws FatalAdapterException {
      List<String> segments = parse(path).segments();
      Scope scope = innermostScope(scopes, segments);
      if (scope == null) {
        return access("$r", sourceSchema, segments, path).expression();
      }
      List<String> below = segments.subList(scope.context().size(), segments.size());
      return access("$" + scope.variable(), scope.elementSchema(), below, path).expression();
    }

    /** The array field that an array context ends in, read under the scopes bound so far. */
    private Access arrayField(List<String> context, List<Scope> scopes)
        throws FatalAdapterException {
      List<String> field = new ArrayList<>(context);
      field.set(field.size() - 1, withoutSelector(field.getLast()));
      Scope scope = innermostScope(scopes, field);
      String path = describe(context);
      if (scope == null) {
        return access("$r", sourceSchema, field, path);
      }
      return access(
          "$" + scope.variable(),
          scope.elementSchema(),
          field.subList(scope.context().size(), field.size()),
          path);
    }

    /**
     * A source value below {@code start}. A declared field name may contain dots, which the path
     * splits into several segments; the longest declared name wins.
     */
    private Access access(String start, Map<?, ?> startSchema, List<String> segments, String path)
        throws FatalAdapterException {
      String expression = start;
      Map<?, ?> schema = startSchema;
      int index = 0;
      while (index < segments.size()) {
        int span = declaredSpan(schema, segments, index, path);
        String last = segments.get(index + span - 1);
        String selector = selectorOf(last);
        if (ARRAY_SELECTOR.equals(selector)) {
          throw reject(
              "source '"
                  + path
                  + "' reads the array '"
                  + withoutSelector(last)
                  + "' outside a fan-out or a target array over it");
        }
        List<String> names = new ArrayList<>(segments.subList(index, index + span));
        names.set(span - 1, withoutSelector(last));
        String name = String.join(".", names);
        expression = call("field", expression, quote(name), quote(path));
        if (!selector.isEmpty()) {
          expression =
              call(
                  "element",
                  expression,
                  String.valueOf(Integer.parseInt(selector.substring(1, selector.length() - 1))),
                  quote(path));
        }
        Map<?, ?> field = child(child(schema, "properties"), name);
        schema = selector.isEmpty() ? field : child(field, "items");
        index += span;
      }
      return new Access(expression, schema);
    }

    /**
     * Reduces a value to its declared fields: a function per object or array schema, the value
     * itself where the schema declares no fields.
     */
    private String project(Map<?, ?> schema, String input, String path) {
      String known = projections.get(schema);
      if (known != null) {
        return known + "(" + input + ", " + path + ")";
      }
      Map<?, ?> properties = child(schema, "properties");
      Map<?, ?> items = child(schema, "items");
      if (properties.isEmpty() && items.isEmpty()) {
        return input;
      }
      String body;
      if (properties.isEmpty()) {
        String element = project(items, ".", "$path + " + quote(ARRAY_SELECTOR));
        if (".".equals(element)) {
          return input;
        }
        body =
            "if (is-array($x)) [for ($x) "
                + element
                + "] else if (is-object($x)) failure(\"the source value at '\" + $path + \"' is not an array\")"
                + " else $x";
      } else {
        List<String> fields = new ArrayList<>();
        for (Object name : properties.keySet()) {
          String key = quote(name.toString());
          fields.add(
              key
                  + ": "
                  + project(
                      child(properties, name),
                      "get-key($x, " + key + ")",
                      "$path + " + quote("." + name)));
        }
        body =
            "if (is-object($x)) {"
                + String.join(", ", fields)
                + "} else if (is-array($x)) failure(\"the source value at '\" + $path + \"' is not an object\")"
                + " else $x";
      }
      String function = "project" + projections.size();
      projections.put(schema, function);
      definitions.add("def " + function + "(x, path) if ($x == null) null else " + body);
      return function + "(" + input + ", " + path + ")";
    }
  }

  private static TargetNode targetTree(MappingConfig mapping) throws FatalAdapterException {
    TargetNode root = new TargetNode("$");
    for (Map.Entry<String, ValueNode> rule : mapping.fields().entrySet()) {
      List<String> segments = parse(rule.getKey()).segments();
      rejectReservedField(rule.getKey(), segments);
      TargetNode node = root;
      for (String segment : segments) {
        String selector = selectorOf(segment);
        if (!selector.isEmpty() && !ARRAY_SELECTOR.equals(selector)) {
          throw reject("target '" + rule.getKey() + "' selects a fixed array element");
        }
        String other = selector.isEmpty() ? segment + ARRAY_SELECTOR : withoutSelector(segment);
        if (node.children.containsKey(other)) {
          throw reject(
              "target '" + rule.getKey() + "' writes a field both as an array and as a value");
        }
        String path = node.path + "." + segment;
        node = node.children.computeIfAbsent(segment, ignored -> new TargetNode(path));
      }
      node.value = rule.getValue();
    }
    return root;
  }

  private static void rejectReservedField(String target, List<String> segments)
      throws FatalAdapterException {
    if (!segments.isEmpty() && ERROR_FIELD.equals(withoutSelector(segments.getFirst()))) {
      throw reject("target '" + target + "' writes the reserved field " + ERROR_FIELD);
    }
  }

  private static String convert(ConvertNode convert, String input, String target)
      throws FatalAdapterException {
    return switch (convert.op()) {
      case TO_STRING -> call("text-or-null", input);
      case TO_INT -> call("to-int", input, target);
      case TO_FLOAT -> call("to-float", input, target);
      case TO_UUID -> call("to-uuid", input, target);
      case TO_DATE -> call("to-date", input, parsing(convert.pattern()), target);
      case TO_DATE_TIME ->
          convert.unit() == null
              ? call("to-date-time", input, parsing(convert.pattern()), target)
              : call(
                  "epoch-to-date-time",
                  input,
                  "seconds".equals(convert.unit()) ? "1" : "1000",
                  target);
      case FORMAT ->
          call(
              "format-date",
              input,
              quote(JsltDatePattern.parse(convert.pattern()).pattern()),
              target);
    };
  }

  /** The pattern arguments of the helpers that parse a text with {@code parse-strict}. */
  private static String parsing(String pattern) throws FatalAdapterException {
    JsltDatePattern checked = JsltDatePattern.parse(pattern);
    return String.join(
        ", ", quote(checked.pattern()), quote(checked.local()), quote(checked.offset()));
  }

  private static String literal(ConstNode constant) throws FatalAdapterException {
    Object value = constant.value();
    if (value == null) {
      return "null";
    }
    String type = constant.valueType() == null ? "" : constant.valueType();
    return switch (type) {
      case "Integer", "Number" -> numberLiteral(value);
      case "String" -> quote(value.toString());
      case "Boolean" -> booleanLiteral(value.toString());
      default ->
          switch (value) {
            case String text -> quote(text);
            case Number number -> numberLiteral(number);
            default -> value.toString();
          };
    };
  }

  private static String booleanLiteral(String text) throws FatalAdapterException {
    if (!"true".equalsIgnoreCase(text) && !"false".equalsIgnoreCase(text)) {
      throw reject("a Boolean Literal is neither 'true' nor 'false'");
    }
    return text.toLowerCase(Locale.ROOT);
  }

  private static String numberLiteral(Object value) throws FatalAdapterException {
    BigDecimal number;
    try {
      number = new BigDecimal(value.toString().trim());
    } catch (NumberFormatException e) {
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_MAPPING_ERROR, e, "a numeric Literal is not a number");
    }
    if (number.precision() > MAX_LITERAL_DIGITS
        || number.scale() > MAX_LITERAL_DIGITS
        || number.scale() < -MAX_LITERAL_DIGITS) {
      throw reject(
          "a numeric Literal has more than "
              + MAX_LITERAL_DIGITS
              + " digits or an exponent beyond "
              + MAX_LITERAL_DIGITS);
    }
    // JSLT reads a whole-number literal with Long.parseLong, so NiFi could not parse a longer one.
    if (number.scale() <= 0 && number.toBigInteger().bitLength() >= Long.SIZE) {
      throw reject("a whole-number Literal exceeds 64 bits");
    }
    return number.toPlainString();
  }

  /** A source path that a rule reads, with its segments. */
  private record ReadPath(String path, List<String> segments) {}

  private static void collectReadPaths(TargetNode node, List<ReadPath> found)
      throws FatalAdapterException {
    if (node.value != null) {
      for (String path : node.value.sourcePaths()) {
        found.add(new ReadPath(path, parse(path).segments()));
      }
    }
    for (TargetNode child : node.children.values()) {
      collectReadPaths(child, found);
    }
  }

  /**
   * The part of a schema that the paths read: the whole schema where a path ends, else only the
   * declared fields that the paths go through.
   */
  private static Map<?, ?> readPart(Map<?, ?> schema, List<ReadPath> paths)
      throws FatalAdapterException {
    Map<?, ?> properties = child(schema, "properties");
    if (properties.isEmpty() || paths.stream().anyMatch(read -> read.segments().isEmpty())) {
      return schema;
    }
    Map<String, List<ReadPath>> fieldPaths = new LinkedHashMap<>();
    Map<String, List<ReadPath>> itemPaths = new LinkedHashMap<>();
    for (ReadPath read : paths) {
      List<String> segments = read.segments();
      int span = declaredSpan(schema, segments, 0, read.path());
      List<String> names = new ArrayList<>(segments.subList(0, span));
      names.set(span - 1, withoutSelector(names.getLast()));
      String name = String.join(".", names);
      ReadPath rest = new ReadPath(read.path(), segments.subList(span, segments.size()));
      boolean selectsAnElement = !selectorOf(segments.get(span - 1)).isEmpty();
      fieldPaths.computeIfAbsent(name, ignored -> new ArrayList<>());
      (selectsAnElement ? itemPaths : fieldPaths)
          .computeIfAbsent(name, ignored -> new ArrayList<>())
          .add(rest);
    }
    Map<String, Object> fields = new LinkedHashMap<>();
    for (Map.Entry<String, List<ReadPath>> field : fieldPaths.entrySet()) {
      Map<?, ?> declared = child(properties, field.getKey());
      List<ReadPath> below = field.getValue();
      List<ReadPath> elements = itemPaths.getOrDefault(field.getKey(), List.of());
      if (below.stream().anyMatch(read -> read.segments().isEmpty())) {
        fields.put(field.getKey(), declared);
        continue;
      }
      Map<Object, Object> part =
          new LinkedHashMap<>(below.isEmpty() ? declared : readPart(declared, below));
      if (!elements.isEmpty()) {
        part.put("items", readPart(child(declared, "items"), elements));
      }
      fields.put(field.getKey(), part);
    }
    Map<Object, Object> part = new LinkedHashMap<>(schema);
    part.put("properties", fields);
    return part;
  }

  /** The number of path segments that form one declared field name, starting at {@code index}. */
  private static int declaredSpan(Map<?, ?> schema, List<String> segments, int index, String path)
      throws FatalAdapterException {
    Map<?, ?> properties = child(schema, "properties");
    if (properties.isEmpty()) {
      return 1;
    }
    for (int end = segments.size(); end > index; end--) {
      List<String> names = new ArrayList<>(segments.subList(index, end));
      if (names.subList(0, names.size() - 1).stream().noneMatch(name -> name.contains("["))) {
        names.set(names.size() - 1, withoutSelector(names.getLast()));
        if (properties.containsKey(String.join(".", names))) {
          return end - index;
        }
      }
    }
    throw reject("source '" + path + "' reads a field that the source Data structure omits");
  }

  /**
   * The body is parenthesized: JSLT reads a {@code [} right after {@code let e = .} as an index.
   */
  private static String loop(String array, Scope scope, String body) {
    return "[for (" + array + ") let " + scope.variable() + " = . (" + body + ")]";
  }

  private static Optional<List<String>> firstUnboundArray(
      List<String> segments, List<Scope> scopes) {
    Scope scope = innermostScope(scopes, segments);
    for (int i = scope == null ? 0 : scope.context().size(); i < segments.size(); i++) {
      if (segments.get(i).endsWith(ARRAY_SELECTOR)) {
        return Optional.of(List.copyOf(segments.subList(0, i + 1)));
      }
    }
    return Optional.empty();
  }

  private static Scope innermostScope(List<Scope> scopes, List<String> segments) {
    Scope innermost = null;
    for (Scope scope : scopes) {
      List<String> context = scope.context();
      if (context.size() <= segments.size()
          && segments.subList(0, context.size()).equals(context)
          && (innermost == null || context.size() > innermost.context().size())) {
        innermost = scope;
      }
    }
    return innermost;
  }

  private static List<Scope> with(List<Scope> scopes, Scope scope) {
    List<Scope> result = new ArrayList<>(scopes);
    result.add(scope);
    return List.copyOf(result);
  }

  private static Map<?, ?> child(Map<?, ?> schema, Object key) {
    return schema.get(key) instanceof Map<?, ?> child ? child : Map.of();
  }

  private static String selectorOf(String segment) {
    int bracket = segment.indexOf('[');
    return bracket < 0 ? "" : segment.substring(bracket);
  }

  private static String withoutSelector(String segment) {
    int bracket = segment.indexOf('[');
    return bracket < 0 ? segment : segment.substring(0, bracket);
  }

  /** In the outer class, so that the compiler inlines the function library in no other class. */
  private static String withFunctions(String program) {
    return FUNCTIONS
            .replace("ERROR_FIELD", ERROR_FIELD)
            .replace(
                "FAILURE_KEY",
                "core_mapping_failure_"
                    + UUID.nameUUIDFromBytes(program.getBytes(StandardCharsets.UTF_8)))
        + program;
  }

  private static String call(String function, String... arguments) {
    return function + "(" + String.join(", ", arguments) + ")";
  }

  private static String quote(String text) {
    return "\"" + new String(JsonStringEncoder.getInstance().quoteAsString(text)) + "\"";
  }

  private static String describe(List<String> context) {
    return "$." + String.join(".", context);
  }

  private static JsonPaths.ParsedPath parse(String path) throws FatalAdapterException {
    try {
      return JsonPaths.parse(path);
    } catch (IllegalArgumentException e) {
      throw new FatalAdapterException(
          AdapterErrorCode.NIFI_MAPPING_ERROR, e, "invalid mapping path: " + e.getMessage());
    }
  }

  private static FatalAdapterException reject(String detail) {
    return new FatalAdapterException(AdapterErrorCode.NIFI_MAPPING_ERROR, detail);
  }
}
