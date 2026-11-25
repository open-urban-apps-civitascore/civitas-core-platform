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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns one record into one NGSI-LD entity in normalized form.
 *
 * <p>A record can be a flat record (one field for each attribute) or a ready NGSI-LD entity in
 * normalized or concise form (AC-58). The form is found for each attribute with the rules of the
 * NGSI-LD guard plugin ({@code normalize_attribute} in rules.lua), so a record gets the same checks
 * as a write through the API (R-39):
 *
 * <ul>
 *   <li>Only the attributes the Attribute Types property names are allowed (closed world). Any
 *       other field rejects the record, because the broker would store it under a name no Data
 *       structure knows. An attribute in normalized or concise form has no other members than its
 *       value, {@code observedAt}, {@code unitCode}, {@code datasetId} and {@code lang}, and a
 *       Relationship also {@code objectType}.
 *   <li>The members {@code type} and {@code @context} are allowed (R-10). The type must be the
 *       Entity Type. The {@code @context} must be the own context: the Context URL, the core
 *       context, or the public URL of the own context below a named API of the Dataset. The entity
 *       always gets the Context URL.
 *   <li>Keys must be compact terms: no {@code :} or {@code /} and no JSON-LD keyword, as in the
 *       plugin.
 *   <li>A ready entity keeps its own {@code observedAt}; it must be a UTC date-time (D4).
 * </ul>
 *
 * <p>Entity ids and Relationship objects are URNs: any other value becomes {@code
 * urn:ngsi-ld:<type>:<value>}. A value with whitespace or one of {@code / ? # % [ ]} is rejected.
 * The Dataset is the broker tenant, not a part of the id.
 *
 * <p>A Relationship {@code ref<Type>} gets {@code objectType <Type>} when {@code <Type>} is the own
 * type or a linked type (an entity type with a Data storage in the Dataset), so that a query with
 * {@code join} embeds the linked entity. The entity then names the context of each linked type it
 * links before the own context: that context defines the type name, and the own context comes last
 * so that the own attributes keep their own IRIs.
 */
final class EntityMapper {

  /** The NGSI-LD core context that the platform accepts, the same as the guard plugin. */
  static final String CORE_CONTEXT =
      "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld";

  private static final String URN_SCHEME = "urn:";
  private static final String URN_PREFIX = URN_SCHEME + "ngsi-ld:";

  private static final String RELATIONSHIP_NAME_PREFIX = "ref";
  private static final String TYPE = "type";
  private static final String CONTEXT = "@context";
  private static final String SCOPE = "scope";
  private static final String OBSERVED_AT = "observedAt";

  private static final Pattern NGSI_LD_DATE_TIME =
      Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,6})?Z");
  private static final Instant START_OF_YEAR_ONE = Instant.parse("0001-01-01T00:00:00Z");
  private static final Instant END_OF_FOUR_DIGIT_YEARS = Instant.parse("+10000-01-01T00:00:00Z");

  private static final String LANGUAGE_MAP = "languageMap";
  private static final String OBJECT_TYPE = "objectType";

  /** An entity type name, the same rule as the entity type of a Data storage. */
  private static final Pattern ENTITY_TYPE = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,62}");

  /** Unreserved, reserved and percent characters of RFC 3986, besides letters and digits. */
  private static final String URI_SYMBOLS = "-._~:/?#[]@!$&'()*+,;=%";

  /**
   * Characters that a client must encode in a path. An ID with one of them is risky for clients
   * that put the ID into a path without encoding (R-26).
   */
  private static final String PATH_SYMBOLS = "/?#%[]";

  /** The GeoJSON geometry types, the same list as in the NGSI-LD guard plugin. */
  private static final List<String> GEOJSON_TYPES =
      List.of(
          "Point",
          "MultiPoint",
          "LineString",
          "MultiLineString",
          "Polygon",
          "MultiPolygon",
          "GeometryCollection");

  /** The NGSI-LD attribute types and the member that holds their value, as in the plugin. */
  private static final Map<String, String> NGSI_VALUE_KEYS =
      Map.of(
          "Property", "value",
          "GeoProperty", "value",
          "Relationship", "object",
          "LanguageProperty", LANGUAGE_MAP,
          "JsonProperty", "json",
          "ListProperty", "valueList",
          "ListRelationship", "objectList",
          "VocabProperty", "vocab");

  /** The members of an attribute besides its type and its value that a writer can set. */
  private static final Set<String> ATTRIBUTE_METADATA =
      Set.of(OBSERVED_AT, "unitCode", "datasetId", "lang");

  /** The members of the entity that are no attributes. */
  private static final Set<String> ENTITY_MEMBERS = Set.of(TYPE, CONTEXT, SCOPE);

  /** The shape of the slug of a named API, the same as {@code valid_slug} in the plugin. */
  private static final String SLUG = "(?:[a-z0-9]|[a-z0-9][a-z0-9-]{0,30}[a-z0-9])";

  private final ObjectMapper mapper;
  private final String entityType;
  private final String idField;
  private final String contextUrl;
  private final Pattern publicContextUrl;
  private final Map<String, AttributeType> types;
  private final String observedAtField;

  /** The objectType of each Relationship whose target type is the own or a linked type. */
  private final Map<String, String> objectTypes;

  /** The @context of every entity: the contexts of the types it links, then the Context URL. */
  private final JsonNode entityContext;

  /**
   * @param linkedContexts the context URL of each other entity type with a Data storage in the
   *     Dataset
   */
  EntityMapper(
      ObjectMapper mapper,
      String datasetId,
      String entityType,
      String idField,
      String contextUrl,
      Map<String, AttributeType> types,
      String observedAtField,
      Map<String, String> linkedContexts) {
    this.mapper = mapper;
    this.entityType = entityType;
    this.idField = idField;
    this.contextUrl = contextUrl;
    this.publicContextUrl = publicContextUrl(datasetId, contextUrl);
    this.types = types;
    this.observedAtField = observedAtField;
    this.objectTypes = objectTypes(entityType, types, linkedContexts);
    this.entityContext = entityContext(linkedContexts);
  }

  /**
   * Parses the Linked Contexts property: a JSON object from entity type to context URL.
   *
   * @throws IllegalArgumentException when the value has another shape
   */
  static Map<String, String> linkedContexts(ObjectMapper mapper, String json) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    JsonNode node;
    try {
      node = mapper.readTree(json);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException(
          "the linked contexts are not JSON: " + e.getOriginalMessage(), e);
    }
    if (!node.isObject()) {
      throw new IllegalArgumentException("the linked contexts must be a JSON object");
    }
    Map<String, String> contexts = new LinkedHashMap<>();
    for (Map.Entry<String, JsonNode> entry : node.properties()) {
      String url = entry.getValue().asText();
      if (!ENTITY_TYPE.matcher(entry.getKey()).matches()
          || !entry.getValue().isTextual()
          || !isHttpUrl(url)) {
        throw new IllegalArgumentException(
            "the linked context '" + entry.getKey() + "' must map an entity type to a URL");
      }
      contexts.put(entry.getKey(), url);
    }
    return contexts;
  }

  /** An absolute http(s) URL with a host. */
  private static boolean isHttpUrl(String url) {
    try {
      URI uri = new URI(url);
      return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
          && uri.getHost() != null;
    } catch (URISyntaxException e) {
      return false;
    }
  }

  private static Map<String, String> objectTypes(
      String entityType, Map<String, AttributeType> types, Map<String, String> linkedContexts) {
    Map<String, String> objectTypes = new LinkedHashMap<>();
    types.forEach((name, type) -> {
      String target = targetType(name);
      if (type == AttributeType.RELATIONSHIP
          && (target.equals(entityType) || linkedContexts.containsKey(target))) {
        objectTypes.put(name, target);
      }
    });
    return objectTypes;
  }

  private JsonNode entityContext(Map<String, String> linkedContexts) {
    ArrayNode contexts = mapper.createArrayNode();
    linkedContexts.forEach((type, url) -> {
      if (!type.equals(entityType) && objectTypes.containsValue(type)) {
        contexts.add(url);
      }
    });
    if (contexts.isEmpty()) {
      return mapper.getNodeFactory().textNode(contextUrl);
    }
    return contexts.add(contextUrl);
  }

  /**
   * The public URL of the own context: {@code <API base>/v1/datasets/<Dataset>/<slug>/ngsi-ld/v1/
   * jsonldContexts/<context ID>} (contract C3, D8). The context ID is the last path segment of the
   * Context URL. The sink does not know the API base, so any http(s) origin is accepted. The sink
   * never loads the URL; the entity always gets the Context URL.
   */
  private static Pattern publicContextUrl(String datasetId, String contextUrl) {
    String contextId = contextUrl.substring(contextUrl.lastIndexOf('/') + 1);
    return Pattern.compile(
        "https?://[^/?#\\s]+(?:/[^?#\\s]*)?/v1/datasets/"
            + Pattern.quote(datasetId)
            + "/"
            + SLUG
            + "/ngsi-ld/v1/jsonldContexts/"
            + Pattern.quote(contextId));
  }

  /**
   * Maps the record.
   *
   * @throws IllegalArgumentException with the reason, when the record cannot become an entity
   */
  ObjectNode toEntity(JsonNode record) {
    if (record == null || !record.isObject()) {
      throw new IllegalArgumentException("the content is not a JSON object");
    }
    checkKeys(record, true, false);
    JsonNode id = record.get(idField);
    if (id == null || !id.isValueNode() || id.isNull() || id.asText().isBlank()) {
      throw new IllegalArgumentException("the field '" + idField + "' holds no entity id");
    }
    checkEntityType(record.get(TYPE));
    checkContext(record.get(CONTEXT));
    String observedAt = observedAt(record);

    ObjectNode entity = mapper.createObjectNode();
    entity.put("id", entityId(idField, entityType, id.asText()));
    entity.put(TYPE, entityType);
    JsonNode scope = record.get(SCOPE);
    if (scope != null && !scope.isNull() && !SCOPE.equals(idField)) {
      checkScope(scope);
      entity.set(SCOPE, scope);
    }
    for (Map.Entry<String, JsonNode> field : record.properties()) {
      String name = field.getKey();
      if (name.equals(idField) || ENTITY_MEMBERS.contains(name)) {
        continue;
      }
      AttributeType type = types.get(name);
      if (type == null) {
        throw new IllegalArgumentException("the field '" + name + "' is not an attribute");
      }
      if (field.getValue().isNull()) {
        continue;
      }
      entity.set(name, attribute(name, type, field.getValue(), observedAt));
    }
    entity.set(CONTEXT, entityContext.deepCopy());
    return entity;
  }

  /** The type of a record is the Entity Type, or a list with only the Entity Type. */
  private void checkEntityType(JsonNode type) {
    if (type == null || type.isNull()) {
      return;
    }
    if (type.isTextual()) {
      requireOwnType(type.asText());
      return;
    }
    if (type.isArray() && !type.isEmpty()) {
      for (JsonNode one : type) {
        if (!one.isTextual()) {
          throw new IllegalArgumentException(
              "the entity type must be a string or a list of strings");
        }
        requireOwnType(one.asText());
      }
      return;
    }
    throw new IllegalArgumentException("the entity type must be a string or a list of strings");
  }

  private void requireOwnType(String type) {
    if (!entityType.equals(type)) {
      throw new IllegalArgumentException(
          "the entity type '"
              + type
              + "' is not the entity type '"
              + entityType
              + "' of this Data storage");
    }
  }

  /** The same rule as {@code check_context_value} of the plugin: one or more accepted URLs. */
  private void checkContext(JsonNode context) {
    if (context == null || context.isNull()) {
      return;
    }
    if (context.isTextual()) {
      requireOwnContext(context.asText());
      return;
    }
    if (context.isArray() && !context.isEmpty()) {
      for (JsonNode item : context) {
        if (!item.isTextual()) {
          throw new IllegalArgumentException("the @context must be a URL or a list of URLs");
        }
        requireOwnContext(item.asText());
      }
      return;
    }
    throw new IllegalArgumentException("the @context must be a URL or a list of URLs");
  }

  private void requireOwnContext(String url) {
    if (url.equals(contextUrl)
        || CORE_CONTEXT.equals(url)
        || publicContextUrl.matcher(url).matches()) {
      return;
    }
    throw new IllegalArgumentException("the @context is not a context of this Data storage");
  }

  private static void checkScope(JsonNode scope) {
    if (scope.isTextual()) {
      return;
    }
    if (scope.isArray()) {
      for (JsonNode item : scope) {
        if (!item.isTextual()) {
          throw new IllegalArgumentException("scope must be a string or a list of strings");
        }
      }
      return;
    }
    throw new IllegalArgumentException("scope must be a string or a list of strings");
  }

  /**
   * The same rule as {@code check_keys} of the plugin: every key of the record and of its values is
   * a compact term. A key with {@code :} or {@code /} is a prefixed name or an IRI, and a key that
   * starts with {@code @} is a JSON-LD keyword. Exceptions: {@code @context} at the top, and
   * {@code @none} as a language in a languageMap.
   */
  private static void checkKeys(JsonNode node, boolean top, boolean inLanguageMap) {
    if (node.isArray()) {
      for (JsonNode item : node) {
        checkKeys(item, false, false);
      }
      return;
    }
    if (!node.isObject()) {
      return;
    }
    for (Map.Entry<String, JsonNode> member : node.properties()) {
      String key = member.getKey();
      if (top && CONTEXT.equals(key)) {
        continue;
      }
      boolean allowed =
          "@none".equals(key) && inLanguageMap
              || !key.isEmpty()
                  && key.indexOf(':') < 0
                  && key.indexOf('/') < 0
                  && key.charAt(0) != '@';
      if (!allowed) {
        throw new IllegalArgumentException(
            "the key '" + key + "' is not allowed (only compact terms)");
      }
      checkKeys(member.getValue(), false, LANGUAGE_MAP.equals(key));
    }
  }

  /**
   * The time of observation of the flat attributes: the value of the Observed At Field in UTC, also
   * when the field is a ready attribute. A missing value or a list of instances gives none.
   */
  private String observedAt(JsonNode record) {
    if (observedAtField == null) {
      return null;
    }
    JsonNode value = record.get(observedAtField);
    if (value != null && isReadyAttribute(value)) {
      value = value.get("value");
    }
    if (value == null || value.isNull() || isInstanceList(value)) {
      return null;
    }
    if (!value.isTextual() || !ValueSchemas.hasFormat(value.asText(), "date-time")) {
      throw new IllegalArgumentException("the field '" + observedAtField + "' is not a date-time");
    }
    // The shared format rules allow a lower-case T and Z, which the ISO parser does not.
    Instant utc = OffsetDateTime.parse(value.asText().toUpperCase(Locale.ROOT)).toInstant();
    // NGSI-LD has a four-digit year, the history of the broker has no year 0000, and the offset can
    // move the year out of that range.
    if (utc.isBefore(START_OF_YEAR_ONE) || !utc.isBefore(END_OF_FOUR_DIGIT_YEARS)) {
      throw new IllegalArgumentException(
          "the field '" + observedAtField + "' is outside the years 0001 to 9999 in UTC");
    }
    // NGSI-LD allows at most six fraction digits.
    return utc.truncatedTo(ChronoUnit.MICROS).toString();
  }

  /**
   * One attribute in normalized form. A list of instances (multi-attribute) gives a list. A value
   * in normalized or concise form is a ready attribute; any other value is a flat value of the
   * declared type.
   */
  private JsonNode attribute(String name, AttributeType type, JsonNode raw, String observedAt) {
    if (isInstanceList(raw)) {
      ArrayNode instances = mapper.createArrayNode();
      for (JsonNode instance : raw) {
        instances.add(readyAttribute(name, type, instance));
      }
      return instances;
    }
    if (isReadyAttribute(raw)) {
      return readyAttribute(name, type, raw);
    }
    if (type != AttributeType.GEO_PROPERTY && isGeoJson(raw)) {
      // The plugin reads a GeoJSON geometry as a GeoProperty in concise form.
      throw new IllegalArgumentException("the attribute '" + name + "' must be a " + type.label());
    }
    ObjectNode attribute = mapper.createObjectNode();
    attribute.put(TYPE, type.label());
    attribute.set(type.valueKey(), value(name, type, raw));
    putObjectType(name, attribute);
    if (observedAt != null) {
      attribute.put(OBSERVED_AT, observedAt);
    }
    return attribute;
  }

  /** An attribute in normalized form, or in concise form with value, object or languageMap. */
  private static boolean isReadyAttribute(JsonNode raw) {
    if (!raw.isObject()) {
      return false;
    }
    JsonNode type = raw.get(TYPE);
    return type != null && type.isTextual() && NGSI_VALUE_KEYS.containsKey(type.asText())
        || raw.has("value")
        || raw.has("object")
        || raw.has(LANGUAGE_MAP);
  }

  /** A non-empty list of ready attribute instances, as {@code is_instance_list} of the plugin. */
  private static boolean isInstanceList(JsonNode raw) {
    if (!raw.isArray() || raw.isEmpty()) {
      return false;
    }
    for (JsonNode item : raw) {
      if (!isReadyAttribute(item)) {
        return false;
      }
    }
    return true;
  }

  /**
   * A ready attribute: its NGSI-LD type must be the declared type, it must have a value, and it has
   * no members besides its type, its value, the metadata that a writer can set and, for a link, its
   * objectType. Its own observedAt stays as it is (D4).
   */
  private ObjectNode readyAttribute(String name, AttributeType type, JsonNode raw) {
    String ngsiType = readyType(type, raw);
    if (!type.label().equals(ngsiType)) {
      throw new IllegalArgumentException("the attribute '" + name + "' must be a " + type.label());
    }
    JsonNode value = raw.get(NGSI_VALUE_KEYS.get(ngsiType));
    if (value == null || value.isNull()) {
      throw new IllegalArgumentException("the attribute '" + name + "' has no value");
    }
    ObjectNode attribute = mapper.createObjectNode();
    attribute.put(TYPE, type.label());
    attribute.set(type.valueKey(), value(name, type, value));
    putObjectType(name, attribute);
    for (Map.Entry<String, JsonNode> member : raw.properties()) {
      String key = member.getKey();
      if (OBJECT_TYPE.equals(key) && type == AttributeType.RELATIONSHIP) {
        requireObjectType(name, member.getValue());
      } else if (!TYPE.equals(key) && !type.valueKey().equals(key)) {
        attribute.set(key, metadata(name, key, member.getValue()));
      }
    }
    return attribute;
  }

  private void putObjectType(String name, ObjectNode attribute) {
    String objectType = objectTypes.get(name);
    if (objectType != null) {
      attribute.put(OBJECT_TYPE, objectType);
    }
  }

  /** A record may name only the objectType that the link gets anyway. */
  private void requireObjectType(String name, JsonNode value) {
    String objectType = objectTypes.get(name);
    if (objectType == null) {
      throw new IllegalArgumentException(
          "the attribute '"
              + name
              + "' cannot have an objectType: a Pipeline sets the objectType only of a link"
              + " ref<Type> to an entity type with a Data storage in this Dataset");
    }
    if (!value.isTextual() || !objectType.equals(value.asText())) {
      throw new IllegalArgumentException(
          "the objectType of the attribute '" + name + "' must be '" + objectType + "'");
    }
  }

  /**
   * The NGSI-LD type of a ready attribute, as {@code normalize_attribute} of the plugin: its {@code
   * type} member, else the type that its value member gives.
   */
  private static String readyType(AttributeType declared, JsonNode raw) {
    JsonNode explicitType = raw.get(TYPE);
    if (explicitType != null
        && explicitType.isTextual()
        && NGSI_VALUE_KEYS.containsKey(explicitType.asText())) {
      return explicitType.asText();
    }
    if (raw.has("value")) {
      return declared == AttributeType.GEO_PROPERTY && isGeoJson(raw.get("value"))
          ? AttributeType.GEO_PROPERTY.label()
          : AttributeType.PROPERTY.label();
    }
    if (raw.has("object")) {
      return AttributeType.RELATIONSHIP.label();
    }
    return AttributeType.LANGUAGE_PROPERTY.label();
  }

  /**
   * A member of a ready attribute besides its type and value. Only the metadata that a writer can
   * set is allowed; a sub-attribute or a system member is not part of the Data structure (closed
   * world). observedAt is a UTC date-time; the others are texts.
   */
  private static JsonNode metadata(String name, String key, JsonNode value) {
    if (!ATTRIBUTE_METADATA.contains(key)) {
      throw new IllegalArgumentException(
          "the attribute '"
              + name
              + "' has the member '"
              + key
              + "', which the Data structure does not define");
    }
    if (OBSERVED_AT.equals(key)) {
      if (!value.isTextual() || !isNgsiLdDateTime(value.asText())) {
        throw new IllegalArgumentException(
            "the observedAt of the attribute '"
                + name
                + "' is not a UTC date-time (YYYY-MM-DDThh:mm:ss[.ssssss]Z)");
      }
      return value;
    }
    if (!value.isTextual() || value.asText().isBlank()) {
      throw new IllegalArgumentException(
          "the " + key + " of the attribute '" + name + "' is not a text");
    }
    return value;
  }

  /**
   * An NGSI-LD DateTime: UTC with Z, seconds, at most six fraction digits, and no year 0000, which
   * the history of the broker cannot store. The same rule as in the plugin.
   */
  private static boolean isNgsiLdDateTime(String text) {
    return NGSI_LD_DATE_TIME.matcher(text).matches()
        && !text.startsWith("0000")
        && ValueSchemas.hasFormat(text, "date-time");
  }

  private JsonNode value(String name, AttributeType type, JsonNode value) {
    if (type == AttributeType.RELATIONSHIP) {
      if (!value.isValueNode() || value.asText().isBlank()) {
        throw new IllegalArgumentException("the field '" + name + "' holds no entity id");
      }
      return mapper.getNodeFactory().textNode(entityId(name, targetType(name), value.asText()));
    }
    if (type != AttributeType.GEO_PROPERTY) {
      return value;
    }
    JsonNode geometry = value;
    if (value.isTextual()) {
      try {
        geometry = mapper.readTree(value.asText());
      } catch (JsonProcessingException e) {
        throw new IllegalArgumentException("the field '" + name + "' is not GeoJSON", e);
      }
    }
    if (!isGeoJson(geometry)) {
      throw new IllegalArgumentException(
          "the field '"
              + name
              + "' is not GeoJSON: it must be an object whose type is one of "
              + String.join(", ", GEOJSON_TYPES));
    }
    return geometry;
  }

  /** Same rule as the plugin: an object with a GeoJSON geometry type. */
  private static boolean isGeoJson(JsonNode value) {
    if (value == null || !value.isObject()) {
      return false;
    }
    JsonNode type = value.get(TYPE);
    return type != null && type.isTextual() && GEOJSON_TYPES.contains(type.asText());
  }

  /**
   * Builds an entity id: a URN stays, any other value becomes {@code urn:ngsi-ld:<type>:<value>}. A
   * local ID such as {@code de:08111:6115} thus gives a separate entity for each type.
   *
   * @param field the record field the value comes from, for the error message
   * @throws IllegalArgumentException when the value has whitespace, a character not allowed in a
   *     URI or one of {@code / ? # % [ ]} (R-26)
   */
  private static String entityId(String field, String type, String value) {
    requireIdCharacters(field, value);
    if (value.regionMatches(true, 0, URN_SCHEME, 0, URN_SCHEME.length())) {
      return value;
    }
    return URN_PREFIX + type + ":" + value;
  }

  /**
   * Rejects whitespace and every character that RFC 3986 does not allow in a URI, and the
   * characters that a path needs encoded (R-26).
   */
  private static void requireIdCharacters(String field, String value) {
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (PATH_SYMBOLS.indexOf(c) >= 0) {
        throw new IllegalArgumentException(
            "the field '"
                + field
                + "' is not a valid entity id: it has one of the characters / ? # % [ ], which"
                + " are not allowed");
      }
      if (!isUriCharacter(c)) {
        throw new IllegalArgumentException(
            "the field '"
                + field
                + "' is not a valid entity id: it has whitespace or a character not allowed in a"
                + " URI");
      }
    }
  }

  private static boolean isUriCharacter(char c) {
    return c >= 'a' && c <= 'z'
        || c >= 'A' && c <= 'Z'
        || c >= '0' && c <= '9'
        || URI_SYMBOLS.indexOf(c) >= 0;
  }

  /** The entity type a Relationship points to: the attribute name without "ref". */
  private static String targetType(String name) {
    return name.startsWith(RELATIONSHIP_NAME_PREFIX)
            && name.length() > RELATIONSHIP_NAME_PREFIX.length()
        ? name.substring(RELATIONSHIP_NAME_PREFIX.length())
        : name;
  }
}
