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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Compiles a mapping into a JSLT expression for NiFi's {@code JSLTTransformJSON}. The expression
 * reads one source record and returns its target records as an array: one record, or one per
 * element of the source array the mapping fans out over.
 *
 * <p>Tenant text (Literals, field names, separators and date patterns) reaches the expression only
 * as JSON string literals, and tenant numbers (numeric Literals, array indexes) only after the
 * compiler has parsed them, so tenant input can add neither JSLT syntax nor an {@code import}. A
 * value that does not convert, a date text that its pattern does not read exactly, and a fan-out
 * over an empty or missing array at any level raise a JSLT error, which routes the record to the
 * processor's {@code failure} relationship.
 *
 * <p>With a source Data structure, the expression first reduces the record to the declared fields,
 * and a source path that reads an undeclared field is rejected.
 */
public final class JsltMappingCompiler {

  private static final String ARRAY_SELECTOR = "[]";
  private static final String ISO_DATE_TIME = "yyyy-MM-dd'T'HH:mm:ssXXX";
  private static final int MAX_LITERAL_DIGITS = 100;

  // parse-time is a lenient SimpleDateFormat: it rolls 32.13. over into the next year and ignores
  // trailing text, so parse-strict formats the parsed time back and requires the same text.
  // format-date writes the local time that a date-time text states, without offset and fraction.
  private static final String FUNCTIONS =
      """
      def text-or-null(value) if ($value == null) null else string($value)
      def to-int(value) let n = number($value) \
      if (is-integer($n)) $n else if (round($n) == $n) round($n) \
      else error("toInt: the value is not a whole number")
      def to-uuid(value) if ($value == null or test($value, \
      "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")) $value \
      else error("toUuid: the value is not a UUID")
      def parse-strict(value, pattern, local, offset) \
      let text = format-time(parse-time($value, $local), $local) \
      if ($value == null) null \
      else if (starts-with($value, $text) and test($value[size($text) : ], $offset)) \
      parse-time($value, $pattern) \
      else error("the value does not match the date pattern")
      def to-date(value, pattern, local, offset) \
      format-time(parse-strict($value, $pattern, $local, $offset), "yyyy-MM-dd")
      def to-date-time(value, pattern, local, offset) \
      format-time(parse-strict($value, $pattern, $local, $offset), "yyyy-MM-dd'T'HH:mm:ss.SSSXXX")
      def epoch-to-date-time(value, divisor, pattern, local, offset) let n = number($value, null) \
      if ($value == null) null \
      else if ($n != null) format-time($n / $divisor, "yyyy-MM-dd'T'HH:mm:ss.SSSXXX") \
      else to-date-time(replace($value, "\\\\.[0-9]+", ""), $pattern, $local, $offset)
      def format-date(value, pattern) if (is-number($value)) format-time($value / 1000, $pattern) \
      else if (test($value, "^[0-9]{4}-[0-9]{2}-[0-9]{2}$")) \
      format-time(parse-strict($value, "yyyy-MM-dd", "yyyy-MM-dd", "^$"), $pattern) \
      else format-time(parse-strict($value, "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", \
      "^([.][0-9]+)?(Z|[+-][0-9]{2}:[0-9]{2})?$"), $pattern)
      def fan-out-elements(array) if (is-array($array) and $array) $array \
      else error("the fan-out source array is empty or missing")
      def concat-present(parts, separator) let present = [for ($parts) string(.) if (. != null)] \
      if ($present) join($present, $separator) else null
      def wkt-point(lon, lat) if ($lon == null or $lat == null) null \
      else "POINT(" + string($lon) + " " + string($lat) + ")"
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
   * @throws FatalAdapterException {@code NIFI_MAPPING_ERROR} if a path is invalid, reads an
   *     undeclared field or an array outside its element, or if the fan-out cannot be derived
   */
  public JsltMapping compile(MappingConfig mapping, GeometryEncoding geometry, boolean tableRows)
      throws FatalAdapterException {
    ForkPlan fork = ForkPlan.forMapping(mapping);
    return new JsltMapping(new Program(geometry).render(mapping, fork, tableRows));
  }

  /** An array of the source bound to a JSLT variable that holds its current element. */
  private record Scope(List<String> context, String variable, Map<?, ?> elementSchema) {}

  /** A JSLT expression that reads a source value, and the declared schema of that value. */
  private record Access(String expression, Map<?, ?> schema) {}

  /** One field of the target record tree. */
  private static final class TargetNode {
    private ValueNode value;
    private final Map<String, TargetNode> children = new LinkedHashMap<>();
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
      String root = project(sourceSchema, ".");
      String rows =
          fork.required()
              ? "flatten(" + fanOut(target, fork.forkedArray(), List.of()) + ")"
              : "[" + object(target, List.of(), null) + "]";
      return FUNCTIONS
          + String.join("\n", definitions)
          + "\nlet r = "
          + root
          + "\nlet rows = "
          + rows
          + "\n"
          + (tableRows ? "([for ($rows) table-row(.)])" : "$rows");
    }

    /** One record per element of the innermost forked array, with every outer level bound. */
    private String fanOut(TargetNode target, List<String> forkedArray, List<Scope> scopes)
        throws FatalAdapterException {
      if (scopes.size() == forkedArray.size()) {
        return object(target, scopes, null);
      }
      List<String> context = forkedArray.subList(0, scopes.size() + 1);
      Access array = arrayField(context, scopes);
      Scope scope = scope(context, array);
      return loop(
          call("fan-out-elements", array.expression()),
          scope,
          fanOut(target, forkedArray, with(scopes, scope)));
    }

    /**
     * The value of a target field. A rule on the field itself is the base, and rules on its
     * children override the base's fields; without its own rule the field inherits the matching
     * field of its parent's base.
     */
    private String object(TargetNode node, List<Scope> scopes, String inherited)
        throws FatalAdapterException {
      String base = node.value == null ? inherited : value(node.value, scopes);
      if (node.children.isEmpty()) {
        return base == null ? "null" : base;
      }
      List<String> fields = new ArrayList<>();
      for (Map.Entry<String, TargetNode> child : node.children.entrySet()) {
        String name = child.getKey();
        if (name.endsWith(ARRAY_SELECTOR)) {
          fields.add(quote(withoutSelector(name)) + ": " + array(child.getValue(), scopes));
        } else {
          String childBase = base == null ? null : "get-key(" + base + ", " + quote(name) + ")";
          fields.add(quote(name) + ": " + object(child.getValue(), scopes, childBase));
        }
      }
      String fieldObject = "{" + String.join(", ", fields) + "}";
      return base == null ? fieldObject : fieldObject + " + (" + base + ")";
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
      return loop(array.expression(), scope, object(node, with(scopes, scope), null));
    }

    private Scope scope(List<String> context, Access array) {
      String variable = "e" + nextVariable;
      nextVariable++;
      return new Scope(List.copyOf(context), variable, child(array.schema(), "items"));
    }

    /** The outermost array below the bound scopes that each source path of the subtree reads. */
    private void collectUnboundArrays(TargetNode node, List<Scope> scopes, Set<List<String>> found)
        throws FatalAdapterException {
      if (node.value != null) {
        for (String path : sourcePaths(node.value, new ArrayList<>())) {
          firstUnboundArray(parse(path).segments(), scopes).ifPresent(found::add);
        }
      }
      for (TargetNode child : node.children.values()) {
        collectUnboundArrays(child, scopes, found);
      }
    }

    private String value(ValueNode node, List<Scope> scopes) throws FatalAdapterException {
      return switch (node) {
        case CopyNode copy -> read(copy.sourcePath(), scopes);
        case ConstNode constant -> literal(constant);
        case ConcatNode concat -> {
          List<String> inputs = new ArrayList<>();
          for (ValueNode input : concat.inputs()) {
            inputs.add(value(input, scopes));
          }
          String separator = concat.separator() == null ? "" : concat.separator();
          yield call("concat-present", "[" + String.join(", ", inputs) + "]", quote(separator));
        }
        case ConvertNode convert -> convert(convert, value(convert.input(), scopes));
        case GeoPointNode point -> geoPoint(value(point.lon(), scopes), value(point.lat(), scopes));
      };
    }

    private String geoPoint(String lon, String lat) {
      return switch (geometry) {
        case WKT -> call("wkt-point", lon, lat);
        case GEOJSON ->
            call("to-json", "{\"type\": \"Point\", \"coordinates\": [" + lon + ", " + lat + "]}");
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
        expression = "get-key(" + expression + ", " + quote(name) + ")" + selector;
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
    private String project(Map<?, ?> schema, String input) {
      String known = projections.get(schema);
      if (known != null) {
        return known + "(" + input + ")";
      }
      Map<?, ?> properties = child(schema, "properties");
      Map<?, ?> items = child(schema, "items");
      if (properties.isEmpty() && items.isEmpty()) {
        return input;
      }
      String body;
      if (properties.isEmpty()) {
        String element = project(items, ".");
        if (".".equals(element)) {
          return input;
        }
        body =
            "if (is-array($x)) [for ($x) "
                + element
                + "] else error(\"the value is not an array\")";
      } else {
        List<String> fields = new ArrayList<>();
        for (Object name : properties.keySet()) {
          String key = quote(name.toString());
          fields.add(key + ": " + project(child(properties, name), "get-key($x, " + key + ")"));
        }
        body = "{" + String.join(", ", fields) + "}";
      }
      String function = "project" + projections.size();
      projections.put(schema, function);
      definitions.add("def " + function + "(x) if ($x == null) null else " + body);
      return function + "(" + input + ")";
    }
  }

  private static TargetNode targetTree(MappingConfig mapping) throws FatalAdapterException {
    TargetNode root = new TargetNode();
    for (Map.Entry<String, ValueNode> rule : mapping.fields().entrySet()) {
      TargetNode node = root;
      for (String segment : parse(rule.getKey()).segments()) {
        String selector = selectorOf(segment);
        if (!selector.isEmpty() && !ARRAY_SELECTOR.equals(selector)) {
          throw reject("target '" + rule.getKey() + "' selects a fixed array element");
        }
        String other = selector.isEmpty() ? segment + ARRAY_SELECTOR : withoutSelector(segment);
        if (node.children.containsKey(other)) {
          throw reject(
              "target '" + rule.getKey() + "' writes a field both as an array and as a value");
        }
        node = node.children.computeIfAbsent(segment, ignored -> new TargetNode());
      }
      node.value = rule.getValue();
    }
    return root;
  }

  private static String convert(ConvertNode convert, String input) throws FatalAdapterException {
    return switch (convert.op()) {
      case TO_STRING -> call("text-or-null", input);
      case TO_INT -> call("to-int", input);
      case TO_FLOAT -> call("number", input);
      case TO_UUID -> call("to-uuid", input);
      case TO_DATE -> call("to-date", input, parsing(convert.pattern()));
      case TO_DATE_TIME ->
          convert.unit() == null
              ? call("to-date-time", input, parsing(convert.pattern()))
              : call(
                  "epoch-to-date-time",
                  input,
                  "seconds".equals(convert.unit()) ? "1" : "1000",
                  parsing(ISO_DATE_TIME));
      case FORMAT ->
          call("format-date", input, quote(JsltDatePattern.parse(convert.pattern()).pattern()));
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

  private static List<String> sourcePaths(ValueNode node, List<String> paths) {
    switch (node) {
      case CopyNode copy -> paths.add(copy.sourcePath());
      case ConstNode ignored -> {}
      case ConcatNode concat -> concat.inputs().forEach(input -> sourcePaths(input, paths));
      case ConvertNode convert -> sourcePaths(convert.input(), paths);
      case GeoPointNode point -> {
        sourcePaths(point.lon(), paths);
        sourcePaths(point.lat(), paths);
      }
    }
    return paths;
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
