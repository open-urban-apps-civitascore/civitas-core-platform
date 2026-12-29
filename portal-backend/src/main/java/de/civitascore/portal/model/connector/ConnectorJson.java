package de.civitascore.portal.model.connector;

import de.civitascore.portal.model.embedded.ConnectorType;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.exc.InvalidTypeIdException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.TypeDeserializer;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.type.LogicalType;

/**
 * Converts a {@link ConnectorConfiguration} between its JSON forms:
 *
 * <ul>
 *   <li>the request form, read strictly: an unknown key at any level is an error;
 *   <li>the response form, with every secret as {@value Secret#PLACEHOLDER};
 *   <li>the registry document, which follows {@code datasource.schema.json}: {@code connectionType}
 *       in lower case instead of {@code connectorType}, every secret encrypted;
 *   <li>the document in a package, which has the form of the registry document with every secret in
 *       clear text, read as strictly as the request form.
 * </ul>
 */
public final class ConnectorJson {

  static final String TYPE_PROPERTY = "connectorType";
  static final String DOCUMENT_TYPE_PROPERTY = "connectionType";

  /** The request member that holds the connector, and the first key of every key path in it. */
  public static final String ROOT = "connector";

  /** The registry document member that names the Data structure version of the Data source. */
  public static final String ELEMENT = "element";

  public static final String STORED_SECRET_FOR_STORED_DESTINATION =
      "The stored secret is kept only for the stored destination; enter it again for another one";

  /**
   * Keys of a registry document that the registry and the shared schema own. A stored connector is
   * read without them.
   */
  private static final Set<String> DOCUMENT_KEYS =
      Set.of("$schema", "$id", "id", "title", "description", ELEMENT, DOCUMENT_TYPE_PROPERTY);

  private static final String API_CALLS = "apiCalls";

  /**
   * Keys of an API call in a document that are not part of the connector: the registry gives the
   * API call its {@code id}, and {@code element} names its Data structure version.
   */
  private static final Set<String> API_CALL_DOCUMENT_KEYS = Set.of("id", ELEMENT);

  private static final JsonMapper STRICT =
      JsonMapper.builder()
          .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
          .enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
          .withCoercionConfig(
              LogicalType.Integer,
              config -> {
                config.setCoercion(CoercionInputShape.String, CoercionAction.Fail);
                config.setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);
              })
          .build();
  private static final JsonMapper LENIENT =
      JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  private ConnectorJson() {}

  /**
   * Reads the connector of a request.
   *
   * @throws MalformedDataSourceRequestException for an unknown key, an unknown or missing type at
   *     any level, or a value of the wrong form
   */
  public static ConnectorConfiguration read(JsonNode connector) {
    if (!connector.isObject()) {
      throw new MalformedDataSourceRequestException("Invalid value: " + ROOT);
    }
    try {
      return STRICT.treeToValue(connector, ConnectorConfiguration.class);
    } catch (JacksonException e) {
      throw toMalformedRequest(e);
    }
  }

  /**
   * Reads a connector from its registry document. Keys that the registry adds, and keys that an
   * earlier release wrote and this one no longer knows, are ignored.
   *
   * @param document the stored document, or an empty map for a connector type without a stored
   *     document
   * @throws IllegalStateException if the document does not fit the connector type
   */
  public static ConnectorConfiguration readStored(
      ConnectorType type, Map<String, Object> document) {
    ObjectNode tree = LENIENT.valueToTree(document);
    tree.remove(DOCUMENT_KEYS);
    tree.put(TYPE_PROPERTY, type.name());
    try {
      return LENIENT
          .readerFor(ConnectorConfiguration.class)
          .withAttribute(Secret.StorageRead.class, new Secret.StorageRead())
          .readValue(tree);
    } catch (JacksonException | IllegalArgumentException e) {
      throw new IllegalStateException("Stored " + type + " connector cannot be read", e);
    }
  }

  /**
   * Reads the connector of a Data source document whose secrets are in clear text, for example a
   * document in a package. The keys that the registry and the shared schema own are not part of the
   * connector, also in an API call. The other keys are read as strictly as a request.
   *
   * @param document a document that follows {@code datasource.schema.json}
   * @throws MalformedDataSourceRequestException for an unknown key at any level, an unknown or
   *     missing {@code connectionType}, or a value of the wrong form
   */
  public static ConnectorConfiguration readDocument(Map<String, Object> document) {
    ObjectNode tree = LENIENT.valueToTree(document);
    tree.remove(DOCUMENT_KEYS);
    for (JsonNode apiCall : tree.path(API_CALLS)) {
      if (apiCall instanceof ObjectNode call) {
        call.remove(API_CALL_DOCUMENT_KEYS);
      }
    }
    if (document.get(DOCUMENT_TYPE_PROPERTY) instanceof String type) {
      tree.put(TYPE_PROPERTY, type.toUpperCase(Locale.ROOT));
    }
    return read(tree);
  }

  /** The response form, with every secret as {@value Secret#PLACEHOLDER}. */
  public static ObjectNode toMaskedTree(ConnectorConfiguration connector) {
    return STRICT.valueToTree(connector);
  }

  /**
   * The registry document of {@code connector}. A clear-text secret is encrypted, and a secret read
   * from the registry keeps its ciphertext. A {@value Secret#PLACEHOLDER} takes the stored secret
   * at the same place, as {@link IdentifiedElement} defines it for list elements, and is no secret
   * if {@code storedDocument} has none there or belongs to another connector type.
   *
   * @param storedDocument the current registry document, or null if none is stored
   * @throws StoredSecretRefusedException if a placeholder would take a stored secret to another
   *     destination
   */
  public static Map<String, Object> toDocument(
      ConnectorConfiguration connector,
      Map<String, Object> storedDocument,
      UnaryOperator<String> encrypt) {
    ConnectorConfiguration stored = readStoredDocument(storedDocument);
    if (stored != null
        && stored.connectorType() == connector.connectorType()
        && hasPlaceholder(connector)
        && !ConnectorUris.staysAtDestinationsOf(connector, stored)) {
      throw new StoredSecretRefusedException(STORED_SECRET_FOR_STORED_DESTINATION);
    }
    return writeDocument(connector, stored, encrypt);
  }

  /**
   * Requires a stored secret for every {@value Secret#PLACEHOLDER}, which {@link #toDocument} would
   * otherwise turn into no secret.
   *
   * @param storedDocument the current registry document, or null if none is stored
   * @throws MalformedDataSourceRequestException naming the key path of each placeholder without a
   *     stored secret
   */
  public static void requireStoredSecrets(
      ConnectorConfiguration connector, Map<String, Object> storedDocument) {
    List<String> unresolved =
        PlaceholderResolver.unresolvedPlaceholders(connector, readStoredDocument(storedDocument));
    if (!unresolved.isEmpty()) {
      throw new MalformedDataSourceRequestException(
          "No stored secret for " + Secret.PLACEHOLDER + " at " + String.join(", ", unresolved));
    }
  }

  public static boolean hasPlaceholder(ConnectorConfiguration connector) {
    return !PlaceholderResolver.unresolvedPlaceholders(connector, null).isEmpty();
  }

  static Map<String, Object> writeDocument(
      ConnectorConfiguration connector,
      ConnectorConfiguration stored,
      UnaryOperator<String> encrypt) {
    ConnectorConfiguration resolved = PlaceholderResolver.resolve(connector, stored);
    ObjectNode document =
        (ObjectNode)
            STRICT.readTree(
                STRICT
                    .writer()
                    .withAttribute(Secret.StorageWrite.class, new Secret.StorageWrite(encrypt))
                    .writeValueAsString(resolved));
    document.remove(TYPE_PROPERTY);
    document.put(DOCUMENT_TYPE_PROPERTY, connector.connectorType().name().toLowerCase(Locale.ROOT));
    return LENIENT.convertValue(document, new TypeReference<Map<String, Object>>() {});
  }

  /** The connector of a registry document, of the type that the document names. */
  private static ConnectorConfiguration readStoredDocument(Map<String, Object> document) {
    if (document == null
        || !(document.get(DOCUMENT_TYPE_PROPERTY) instanceof String documentType)) {
      return null;
    }
    return Arrays.stream(ConnectorType.values())
        .filter(type -> type.name().toLowerCase(Locale.ROOT).equals(documentType))
        .findFirst()
        .map(type -> readStored(type, document))
        .orElse(null);
  }

  /**
   * Applies a JSON merge patch (RFC 7396) to the response form of {@code current}. At every depth,
   * an object whose type the patch changes is replaced instead of merged, as {@code JsonMergePatch}
   * defines it.
   *
   * @param current the connector before the patch, or null if there is none
   * @param patch the {@code connector} member of the request; a missing node keeps {@code current}
   * @return the patched connector, or null if the patch removes it or there is none
   * @throws MalformedDataSourceRequestException if the patched connector cannot be read
   */
  public static ConnectorConfiguration patch(ConnectorConfiguration current, JsonNode patch) {
    if (patch.isNull() || (patch.isMissingNode() && current == null)) {
      return null;
    }
    if (!patch.isMissingNode() && !patch.isObject()) {
      throw new MalformedDataSourceRequestException("Invalid value: " + ROOT);
    }
    return read(
        JsonMergePatch.apply(
            current == null ? JsonNodeFactory.instance.objectNode() : toMaskedTree(current),
            patch));
  }

  /**
   * Reads the {@code connector} member of a request body strictly, as {@link #read(JsonNode)} does.
   * The member type carries type information, which this deserializer resolves itself.
   */
  public static final class RequestDeserializer extends ValueDeserializer<ConnectorConfiguration> {
    @Override
    public ConnectorConfiguration deserialize(JsonParser parser, DeserializationContext context) {
      return read(context.readTree(parser));
    }

    @Override
    public Object deserializeWithType(
        JsonParser parser, DeserializationContext context, TypeDeserializer typeDeserializer) {
      return deserialize(parser, context);
    }
  }

  private static MalformedDataSourceRequestException toMalformedRequest(JacksonException e) {
    if (e instanceof UnrecognizedPropertyException) {
      return new MalformedDataSourceRequestException("Unknown key: " + keyPath(e));
    }
    if (e instanceof InvalidTypeIdException typeId) {
      return new MalformedDataSourceRequestException(typeIdMessage(typeId));
    }
    for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
      if (cause instanceof InvalidConnectorValueException value) {
        return new MalformedDataSourceRequestException(
            "Invalid value: " + keyPath(e) + "." + value.key());
      }
    }
    return new MalformedDataSourceRequestException("Invalid value: " + keyPath(e));
  }

  private static String typeIdMessage(InvalidTypeIdException e) {
    if (e.getPath().isEmpty()) {
      return e.getTypeId() == null
          ? "Missing " + ROOT + "." + TYPE_PROPERTY
          : "Unknown " + TYPE_PROPERTY + ": " + e.getTypeId();
    }
    String typeKey = keyPath(e) + "." + JsonMergePatch.NESTED_TYPE_PROPERTY;
    return e.getTypeId() == null
        ? "Missing " + typeKey
        : "Unknown " + typeKey + ": " + e.getTypeId();
  }

  private static String keyPath(JacksonException e) {
    StringBuilder path = new StringBuilder(ROOT);
    for (JacksonException.Reference reference : e.getPath()) {
      if (reference.getPropertyName() != null) {
        path.append('.').append(reference.getPropertyName());
      } else if (reference.getIndex() >= 0) {
        path.append('[').append(reference.getIndex()).append(']');
      }
    }
    return path.toString();
  }
}
