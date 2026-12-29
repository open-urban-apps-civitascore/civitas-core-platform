package de.civitascore.portal.service;

import de.civitascore.portal.model.connector.ConnectorConfiguration;
import de.civitascore.portal.model.connector.HttpConnectorConfiguration;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DatapoolScopeType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.input.DataSetInputDTO;
import de.civitascore.portal.model.input.DataSinkConfigurationInputDTO;
import de.civitascore.portal.model.input.DataSinkInputDTO;
import de.civitascore.portal.model.input.DataSinkTableInputDTO;
import de.civitascore.portal.model.input.DataSourceInputDTO;
import de.civitascore.portal.model.input.DataStructureInputDTO;
import de.civitascore.portal.model.input.DataStructureVersionInputDTO;
import de.civitascore.portal.model.input.DatapoolScopeInputDTO;
import de.civitascore.portal.model.input.LayerInputDTO;
import de.civitascore.portal.model.input.MappingInputDTO;
import de.civitascore.portal.model.input.NamedApiInputDTO;
import de.civitascore.portal.model.input.PackageMemberInputDTO;
import de.civitascore.portal.model.input.PackageMemberKind;
import de.civitascore.portal.model.input.PipelineInputDTO;
import de.civitascore.portal.model.input.StyleInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.util.InvalidInputException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import tools.jackson.databind.ObjectMapper;

/**
 * A member of a package that passed the checks of {@link PackagePreparer}, with the name and the
 * description that its copy gets. Builds the input of the platform service that creates the copy,
 * and binds each reference in the document of the member to the copy of the member that it names.
 * Only a Data source member has a connector.
 */
record PreparedMember(
    PackageMemberInputDTO member,
    String name,
    String description,
    ConnectorConfiguration connector) {

  static final String ID = "$id";
  static final String SCHEMA = "$schema";
  static final String STAMPED_ID = "id";
  static final String TITLE = "title";
  static final String DESCRIPTION = "description";
  static final String NAME = "name";
  static final String ELEMENT = "element";
  static final String SLUG = "slug";
  static final String STANDARD = "standard";
  static final String VERSION = "version";
  static final String CONNECTION_TYPE = "connectionType";
  static final String TABLES = "tables";
  static final String TABLE_ID = "tableId";
  static final String API_CALLS = "apiCalls";
  static final String API_CALL_ID = "apiCallId";
  static final String SOURCE = "source";
  static final String TARGET = "target";
  static final String NODES = "nodes";
  static final String SLD_CONTENT = "sldContent";
  static final String LAYER_NAME = "layerName";
  static final String SINK_REF = "sinkRef";
  static final String DEFAULT_STYLE_REF = "defaultStyleRef";
  static final String ALTERNATIVE_STYLE_REFS = "alternativeStyleRefs";
  static final String ATTRIBUTE = "attribute";
  static final String GEOMETRY_COLUMN_REF = "geometryColumnRef";
  static final String CQL_FILTER = "cqlFilter";
  static final String CRS = "crs";
  static final String NATIVE_BOUNDING_BOX = "nativeBoundingBox";
  static final String LAT_LON_BOUNDING_BOX = "latLonBoundingBox";

  static final String DEFS = "$defs";
  static final String REF = "$ref";
  private static final String LOCAL_DEFS = "#/$defs/";
  private static final String URN_PREFIX = "urn:";
  private static final String ROOT_KEY = "Root";

  /** The top-level keys that a model keeps when the install makes it a {@code $defs} library. */
  private static final List<String> LIBRARY_KEYS =
      List.of(SCHEMA, TITLE, ModelRegistryGateway.X_UI_STYLES);

  /**
   * The keywords that give a model a shape of its own. Model Forge uses the same list to tell a
   * model with a shape from a {@code $defs} library. For the top-level keys of a library, it has a
   * second, shorter list.
   */
  private static final List<String> SHAPE_KEYWORDS =
      List.of(
          "type",
          "properties",
          "required",
          REF,
          "allOf",
          "oneOf",
          "anyOf",
          "enum",
          "const",
          "items",
          "additionalProperties",
          "patternProperties",
          "not");

  /**
   * The keys that the document of a Data sink can have. The install reads the document key by key,
   * so another key would get lost without a message.
   */
  static final Set<String> SINK_KEYS =
      Set.of(CONNECTION_TYPE, TABLES, SCHEMA, STAMPED_ID, TITLE, DESCRIPTION);

  /**
   * The version token of a reference to the newest version. A Pipeline references its Data sources
   * and Data sinks in this form, as the editor does, and its Mappings by a fixed version.
   */
  private static final String LATEST = ":latest";

  /**
   * The kinds whose name on the platform comes from the document. GeoServer knows a style and a
   * layer by this name.
   */
  static final Set<PackageMemberKind> NAMED_BY_DOCUMENT =
      EnumSet.of(PackageMemberKind.STYLE, PackageMemberKind.LAYER);

  /**
   * A field of a Pipeline node that references another member, and the kind of that member.
   *
   * @param partField the field beside it that names a part of the member by its id: an API call of
   *     a Data source or a table of a Data sink; null if the node names no part
   */
  record NodeReference(String field, PackageMemberKind kind, String partField) {

    NodeReference(String field, PackageMemberKind kind) {
      this(field, kind, null);
    }

    /** Returns the id of the part that the node names, or null if it names none. */
    String partOf(Map<?, ?> node) {
      return partField != null && node.get(partField) instanceof String part && !part.isBlank()
          ? part
          : null;
    }
  }

  /** The fields of a Pipeline node that reference other members. No other field changes. */
  static final List<NodeReference> NODE_REFERENCES =
      List.of(
          new NodeReference("sourceRef", PackageMemberKind.DATASOURCE, API_CALL_ID),
          new NodeReference("lookupSourceRef", PackageMemberKind.DATASOURCE),
          new NodeReference("mappingRef", PackageMemberKind.MAPPING),
          new NodeReference(SINK_REF, PackageMemberKind.DATASINK, TABLE_ID),
          new NodeReference(ELEMENT, PackageMemberKind.DATASTRUCTURE));

  /**
   * A table in the document of a POSTGIS Data sink. The nodes and the layers of the package name
   * the table by the id. The platform gives the table of the copy a new id.
   */
  record SinkTable(String id, String name, String element) {}

  /**
   * An API call in the document of an HTTP Data source. The nodes of the package name the API call
   * by the id. The platform gives the API call of the copy a new id.
   *
   * @param id null if no node can name the API call
   * @param element the Data structure of the API call; null if it reads the one of the Data source
   */
  record SourceApiCall(String id, String element) {}

  /**
   * What a member became on this instance. The install keeps the copy in each form that a reference
   * of a later member needs: a Data source references its Data structure by the id of the version,
   * a Mapping and a table by the versioned URN, a Pipeline its Data sources and Data sinks by the
   * logical URN and the id, a node its API call and its table by the id, and a layer its table and
   * its styles by the id.
   *
   * @param partIds the ids of the new tables of a Data sink or of the new API calls of a Data
   *     source by the ids of the package; empty for each other member
   */
  record Copy(
      String logicalUrn,
      String versionedUrn,
      UUID shellId,
      UUID versionId,
      Map<String, UUID> partIds) {

    Copy(String logicalUrn, String versionedUrn, UUID shellId, UUID versionId) {
      this(logicalUrn, versionedUrn, shellId, versionId, Map.of());
    }
  }

  PackageMemberKind kind() {
    return member.getKind();
  }

  DataStructureInputDTO dataStructureInput() {
    DataStructureInputDTO input = new DataStructureInputDTO();
    input.setName(name);
    input.setDescription(description);
    return input;
  }

  /**
   * Returns the input for the first version of a Data structure copy, without the root {@code $id}.
   * The root {@code $id} is the identity of the member in the package, and the record keeps it as
   * the origin. The platform refuses a root {@code $id} that names another Data structure. The
   * backend replaces the {@code $id} of each {@code $defs} member itself, so these stay.
   */
  DataStructureVersionInputDTO dataStructureVersionInput() {
    DataStructureVersionInputDTO input = new DataStructureVersionInputDTO();
    input.setDescription(description);
    input.setModelName(name);
    input.setModel(asDefsLibrary(withoutKeys(member.getContent(), ID), name));
    return input;
  }

  /**
   * Returns the model as a {@code $defs} library, because only a library replaces the empty version
   * 1.0.0 of the copy. The shape of the model becomes a member of {@code $defs}, beside the members
   * that the model has, and the top-level {@code $ref} points at it.
   *
   * <p>A model that is a library already loses only its top-level {@code description}. Model Forge
   * refuses a library with this key, and the copy has a description of its own. All other keys
   * stay. Model Forge refuses a key that it cannot store, so no content gets lost silently.
   */
  static Map<String, Object> asDefsLibrary(Map<String, Object> model, String name) {
    if (!hasOwnShape(model)) {
      return withoutKeys(model, DESCRIPTION);
    }
    Map<String, Object> shape = new LinkedHashMap<>(model);
    Map<String, Object> library = new LinkedHashMap<>();
    for (String key : LIBRARY_KEYS) {
      if (shape.containsKey(key)) {
        library.put(key, shape.remove(key));
      }
    }
    Map<String, Object> members = new LinkedHashMap<>();
    if (shape.remove(DEFS) instanceof Map<?, ?> defs) {
      defs.forEach((key, member) -> members.put(String.valueOf(key), member));
    }
    String rootKey = freeKey(members, name);
    members.put(rootKey, shape);
    library.put(DEFS, members);
    library.put(REF, LOCAL_DEFS + rootKey);
    return library;
  }

  /** Whether the document has a model: a shape, a {@code $ref} to one, or {@code $defs} members. */
  static boolean hasModel(Map<String, Object> document) {
    return document.containsKey(DEFS) || SHAPE_KEYWORDS.stream().anyMatch(document::containsKey);
  }

  /**
   * Whether the model has a shape of its own. A top-level {@code $ref} to a member of {@code $defs}
   * or to a URN only names the root member, as in a library.
   */
  private static boolean hasOwnShape(Map<String, Object> model) {
    Map<String, Object> rest = model;
    if (model.get(REF) instanceof String ref
        && (ref.startsWith(LOCAL_DEFS) || ref.startsWith(URN_PREFIX))) {
      rest = withoutKeys(model, REF);
    }
    return SHAPE_KEYWORDS.stream().anyMatch(rest::containsKey);
  }

  /**
   * Returns the key of the root member: the name as one word, with a number if a member of the
   * model has this key already.
   */
  private static String freeKey(Map<String, Object> members, String name) {
    StringBuilder word = new StringBuilder();
    for (String part : name.split("[^\\p{L}\\p{N}]+")) {
      if (!part.isEmpty()) {
        word.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
      }
    }
    String base = word.isEmpty() ? ROOT_KEY : word.toString();
    String key = base;
    for (int number = 1; members.containsKey(key); number++) {
      key = base + "_" + number;
    }
    return key;
  }

  /**
   * Returns the input for a Data source copy with the connector of its document. The Data source
   * reads the version of its Data structure copy, as does each API call that names a Data structure
   * of its own. Only the Data pool of the request can use the Data source.
   */
  DataSourceInputDTO dataSourceInput(UUID datapoolId, Function<String, Copy> copies) {
    DatapoolScopeInputDTO scope = new DatapoolScopeInputDTO();
    scope.setType(DatapoolScopeType.SPECIFIC);
    scope.setDatapoolIds(List.of(datapoolId));

    DataSourceInputDTO input = new DataSourceInputDTO();
    input.setName(name);
    input.setDescription(description);
    input.setConnector(withBoundApiCalls(copies));
    input.setDataStructureVersionId(copyOf(member, ELEMENT, copies).versionId());
    input.setDatapoolScope(scope);
    return input;
  }

  private ConnectorConfiguration withBoundApiCalls(Function<String, Copy> copies) {
    if (!(connector instanceof HttpConnectorConfiguration http) || http.apiCalls() == null) {
      return connector;
    }
    List<SourceApiCall> documented = apiCalls(member);
    List<HttpConnectorConfiguration.ApiCall> bound = new ArrayList<>();
    for (int index = 0; index < documented.size(); index++) {
      String element = documented.get(index).element();
      bound.add(
          http.apiCalls()
              .get(index)
              .withDataStructureVersionId(
                  element == null ? null : copies.apply(element).versionId()));
    }
    return http.withApiCalls(bound);
  }

  /**
   * Returns the API calls in the document of a Data source, or an empty list if it has none. The
   * strict reader of the connector checks all their other fields.
   */
  static List<SourceApiCall> apiCalls(PackageMemberInputDTO member) {
    if (!(member.getContent().get(API_CALLS) instanceof List<?> entries)) {
      return List.of();
    }
    List<SourceApiCall> apiCalls = new ArrayList<>();
    for (int index = 0; index < entries.size(); index++) {
      Map<?, ?> apiCall = entries.get(index) instanceof Map<?, ?> entry ? entry : Map.of();
      String path = "%s[%d].".formatted(API_CALLS, index);
      apiCalls.add(
          new SourceApiCall(
              optionalString(member, path + STAMPED_ID, apiCall.get(STAMPED_ID)),
              optionalString(member, path + ELEMENT, apiCall.get(ELEMENT))));
    }
    return apiCalls;
  }

  /**
   * Returns the ids of the new API calls by the ids of the package. The position connects the two:
   * the platform keeps the order of the API calls, and an API call can have no name.
   *
   * @param created the connector of the copy as the platform stores it
   */
  Map<String, UUID> apiCallIds(ConnectorConfiguration created) {
    if (!(created instanceof HttpConnectorConfiguration http) || http.apiCalls() == null) {
      return Map.of();
    }
    List<SourceApiCall> documented = apiCalls(member);
    Map<String, UUID> ids = new HashMap<>();
    for (int index = 0; index < documented.size(); index++) {
      if (documented.get(index).id() != null) {
        ids.put(documented.get(index).id(), UUID.fromString(http.apiCalls().get(index).id()));
      }
    }
    return ids;
  }

  /**
   * Returns the Dataset of this member, in the Data pool of the request. A package cannot make a
   * Dataset open data. This is the decision of the operator, so the Dataset keeps the default of
   * the platform.
   */
  DataSetInputDTO dataSetInput(UUID datapoolId, List<PreparedMember> apis) {
    return dataSetInput(name, description, datapoolId, apis);
  }

  static DataSetInputDTO dataSetInput(
      String name, String description, UUID datapoolId, List<PreparedMember> apis) {
    DataSetInputDTO input = new DataSetInputDTO();
    input.setName(name);
    input.setDescription(description);
    input.setDatapoolId(datapoolId);
    if (!apis.isEmpty()) {
      input.setNamedApis(
          apis.stream().map(api -> namedApiInput(api.member(), api.name())).toList());
    }
    return input;
  }

  /**
   * Returns the named API that the document of an API member describes: {@code slug}, {@code
   * standard} ({@code OWS}, {@code STA} or {@code CUSTOM}), and optionally {@code version} and
   * {@code description}. The route and the id belong to the platform, so a package does not give
   * them.
   */
  static NamedApiInputDTO namedApiInput(PackageMemberInputDTO member, String name) {
    NamedApiInputDTO api = new NamedApiInputDTO();
    api.setName(name);
    api.setSlug(optionalString(member, SLUG));
    api.setStandard(apiStandard(member));
    api.setVersion(optionalString(member, VERSION));
    api.setDescription(optionalString(member, DESCRIPTION));
    return api;
  }

  String slug() {
    return requireString(member, SLUG);
  }

  /** Returns the standard of a named API, or null if the document gives none. */
  private static ApiStandard apiStandard(PackageMemberInputDTO member) {
    String standard = optionalString(member, STANDARD);
    if (standard == null) {
      return null;
    }
    try {
      return ApiStandard.valueOf(standard.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new InvalidInputException(
          STANDARD,
          member.getUrn(),
          "Member '%s' has the unknown API standard '%s'. The standard must be one of %s."
              .formatted(member.getUrn(), standard, Arrays.toString(ApiStandard.values())));
    }
  }

  /**
   * Returns the input for a Mapping copy. Its {@code source} and {@code target} reference the
   * versioned URN of the Data structure copies, which is the form that the mapping compiler reads.
   * Model Forge gives the Mapping its identity, so the document keeps none.
   */
  MappingInputDTO mappingInput(Function<String, Copy> copies, ObjectMapper objectMapper) {
    Map<String, Object> document = mappingDocument(member, name);
    for (String field : List.of(SOURCE, TARGET)) {
      String reference = optionalString(member, field);
      if (reference != null) {
        document.put(field, copies.apply(reference).versionedUrn());
      }
    }
    return objectMapper.convertValue(document, MappingInputDTO.class);
  }

  /**
   * Returns the Mapping that the document of a Mapping member describes, with its {@code source}
   * and {@code target} as the package gives them. The install reads the document in the same way,
   * so the checks before the first change see the same input.
   *
   * @throws tools.jackson.core.JacksonException if a value of the document does not fit the input,
   *     for example {@code fields} that is not an object
   * @throws IllegalArgumentException if the conversion fails in another way, as for the stored
   *     connector documents in {@code ConnectorJson.readStored}
   */
  static MappingInputDTO mappingInput(
      PackageMemberInputDTO member, String name, ObjectMapper objectMapper) {
    return objectMapper.convertValue(mappingDocument(member, name), MappingInputDTO.class);
  }

  /** Returns the document of a Mapping member without the keys that the registry owns. */
  private static Map<String, Object> mappingDocument(PackageMemberInputDTO member, String name) {
    Map<String, Object> document = withoutKeys(member.getContent(), SCHEMA, STAMPED_ID);
    if (optionalString(member, TITLE) == null) {
      document.put(TITLE, name);
    }
    return document;
  }

  /**
   * Returns the input for a Data sink copy of the type that {@code connectionType} names. Each
   * table references the versioned URN of its Data structure copy, and has no id, because the
   * platform gives a new table its id.
   */
  DataSinkInputDTO dataSinkInput(UUID dataSetId, Function<String, Copy> copies) {
    DataSinkInputDTO input =
        dataSinkInput(member, name, description, element -> copies.apply(element).versionedUrn());
    input.setDataSetId(dataSetId);
    return input;
  }

  /**
   * Returns the Data sink that the document of a Data sink member describes.
   *
   * @param elementOf gives the Data structure version of a table for its {@code element}
   */
  static DataSinkInputDTO dataSinkInput(
      PackageMemberInputDTO member,
      String name,
      String description,
      UnaryOperator<String> elementOf) {
    DataSinkConfigurationInputDTO configuration = new DataSinkConfigurationInputDTO();
    for (SinkTable table : sinkTables(member)) {
      DataSinkTableInputDTO tableInput = new DataSinkTableInputDTO();
      tableInput.setName(table.name());
      tableInput.setElement(elementOf.apply(table.element()));
      configuration.getTables().add(tableInput);
    }

    DataSinkInputDTO input = new DataSinkInputDTO();
    input.setName(name);
    input.setDescription(description);
    input.setDataSinkType(dataSinkType(member));
    input.setConfiguration(configuration);
    return input;
  }

  /** Returns the tables in the document of a Data sink, or an empty list if it has none. */
  static List<SinkTable> sinkTables(PackageMemberInputDTO member) {
    Object value = member.getContent().get(TABLES);
    if (value == null) {
      return List.of();
    }
    if (!(value instanceof List<?> entries)) {
      throw new InvalidInputException(
          TABLES,
          member.getUrn(),
          "Member '%s': '%s' must be a list of tables.".formatted(member.getUrn(), TABLES));
    }
    List<SinkTable> tables = new ArrayList<>();
    for (int index = 0; index < entries.size(); index++) {
      Map<?, ?> table = entries.get(index) instanceof Map<?, ?> entry ? entry : Map.of();
      tables.add(
          new SinkTable(
              requireTableField(member, table, index, STAMPED_ID),
              requireTableField(member, table, index, NAME),
              requireTableField(member, table, index, ELEMENT)));
    }
    return tables;
  }

  private static String requireTableField(
      PackageMemberInputDTO member, Map<?, ?> table, int index, String field) {
    if (table.get(field) instanceof String value && !value.isBlank()) {
      return value;
    }
    String path = "%s[%d].%s".formatted(TABLES, index, field);
    throw new InvalidInputException(
        path, member.getUrn(), "Member '%s' needs '%s'.".formatted(member.getUrn(), path));
  }

  /**
   * Returns the ids of the new tables by the ids of the package. The name connects the two: the
   * platform keeps the name of a table, and the name is unique in the Dataset.
   */
  Map<String, UUID> tableIds(Collection<DataSinkTable> created) {
    Map<String, UUID> idsByName = new HashMap<>();
    created.forEach(table -> idsByName.put(table.getName(), table.getId()));
    Map<String, UUID> ids = new HashMap<>();
    sinkTables(member).forEach(table -> ids.put(table.id(), idsByName.get(table.name())));
    return ids;
  }

  /** Returns the type of a Data sink from the {@code connectionType} of its document. */
  static DataSinkType dataSinkType(PackageMemberInputDTO member) {
    String type = requireString(member, CONNECTION_TYPE);
    try {
      return DataSinkType.valueOf(type.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new InvalidInputException(
          CONNECTION_TYPE,
          member.getUrn(),
          "Member '%s' has the unknown sink type '%s'. The type must be one of %s."
              .formatted(member.getUrn(), type, Arrays.toString(DataSinkType.values())));
    }
  }

  /**
   * Returns the input for a Pipeline copy with the model of its document. Only the references in
   * its nodes change, because Model Forge refuses a node with a key outside the schema. The
   * Pipeline has no styles: the styles of the editor hold the ids of the instance that wrote them.
   * Each node keeps its {@code x-ui-position}.
   */
  PipelineInputDTO pipelineInput(UUID dataSetId, Function<String, Copy> copies) {
    Map<String, Object> model =
        withoutKeys(member.getContent(), SCHEMA, STAMPED_ID, ModelRegistryGateway.X_UI_STYLES);
    Set<UUID> sourceIds = new LinkedHashSet<>();
    Set<UUID> sinkIds = new LinkedHashSet<>();
    model.put(NODES, withBoundReferences(requireNodes(member), copies, sourceIds, sinkIds));

    PipelineInputDTO input = new PipelineInputDTO();
    input.setDataSetId(dataSetId);
    input.setName(name);
    input.setDescription(description);
    input.setModel(model);
    input.setDataSourceIds(sourceIds);
    input.setDataSinkIds(sinkIds);
    return input;
  }

  /**
   * Returns a copy of the nodes with each reference bound to its copy, and collects the ids of the
   * Data sources and Data sinks that the nodes reference. A Data source and a Data sink reference
   * name the newest version, a Mapping and a Data structure reference a fixed version. A node that
   * names an API call or a table gets the id of the new one.
   */
  private static List<Object> withBoundReferences(
      List<?> nodes, Function<String, Copy> copies, Set<UUID> sourceIds, Set<UUID> sinkIds) {
    List<Object> bound = new ArrayList<>(nodes.size());
    for (Object node : nodes) {
      if (!(node instanceof Map<?, ?> raw)) {
        bound.add(node);
        continue;
      }
      Map<String, Object> boundNode = new LinkedHashMap<>();
      raw.forEach((key, value) -> boundNode.put(String.valueOf(key), value));
      for (NodeReference reference : NODE_REFERENCES) {
        if (boundNode.get(reference.field()) instanceof String value && !value.isBlank()) {
          Copy copy = copies.apply(value);
          switch (reference.kind()) {
            case DATASOURCE -> {
              boundNode.put(reference.field(), copy.logicalUrn() + LATEST);
              sourceIds.add(copy.shellId());
            }
            case DATASINK -> {
              boundNode.put(reference.field(), copy.logicalUrn() + LATEST);
              sinkIds.add(copy.shellId());
            }
            default -> boundNode.put(reference.field(), copy.versionedUrn());
          }
          String part = reference.partOf(boundNode);
          if (part != null) {
            boundNode.put(reference.partField(), copy.partIds().get(part).toString());
          }
        }
      }
      bound.add(boundNode);
    }
    return bound;
  }

  StyleInputDTO styleInput(UUID dataSetId) {
    StyleInputDTO input = styleInput(member, name);
    input.setDataSetId(dataSetId);
    return input;
  }

  /** Returns the style that the document of a style member describes: its name and its SLD. */
  static StyleInputDTO styleInput(PackageMemberInputDTO member, String name) {
    StyleInputDTO input = new StyleInputDTO();
    input.setName(name);
    input.setSldContent(optionalString(member, SLD_CONTENT));
    return input;
  }

  /**
   * Returns the input for a layer copy in the Dataset, with the ids of the new table and of the
   * style copies. The layer API has no {@code keywords}, so the install ignores them.
   */
  LayerInputDTO layerInput(UUID dataSetId, Function<String, Copy> copies) {
    LayerInputDTO input = layerInput(member, name);
    input.setDataSetId(dataSetId);
    input.setTableId(
        copyOf(member, SINK_REF, copies).partIds().get(requireString(member, TABLE_ID)));
    String defaultStyle = optionalString(member, DEFAULT_STYLE_REF);
    if (defaultStyle != null) {
      input.setDefaultStyleId(copies.apply(defaultStyle).shellId());
    }
    List<String> alternativeStyles = stringList(member, ALTERNATIVE_STYLE_REFS);
    if (alternativeStyles != null) {
      input.setAlternativeStyleIds(
          alternativeStyles.stream().map(reference -> copies.apply(reference).shellId()).toList());
    }
    return input;
  }

  /** Returns the layer that the document of a layer member describes, without the ids. */
  static LayerInputDTO layerInput(PackageMemberInputDTO member, String name) {
    LayerInputDTO input = new LayerInputDTO();
    input.setLayerName(name);
    input.setTitle(optionalString(member, TITLE));
    input.setDescription(optionalString(member, DESCRIPTION));
    input.setAttribute(stringList(member, ATTRIBUTE));
    input.setGeometryColumnRef(optionalString(member, GEOMETRY_COLUMN_REF));
    input.setCqlFilter(optionalString(member, CQL_FILTER));
    input.setCrs(optionalString(member, CRS));
    input.setNativeBoundingBox(optionalMap(member, NATIVE_BOUNDING_BOX));
    input.setLatLonBoundingBox(optionalMap(member, LAT_LON_BOUNDING_BOX));
    return input;
  }

  /**
   * Returns the copy of the member that a document field names. The checks before the first change
   * make sure that the package has this member, and the order of the kinds makes sure that its copy
   * exists.
   */
  private static Copy copyOf(
      PackageMemberInputDTO member, String field, Function<String, Copy> copies) {
    return copies.apply(requireString(member, field));
  }

  /** Returns the nodes of a Pipeline document. */
  static List<?> requireNodes(PackageMemberInputDTO member) {
    if (member.getContent().get(NODES) instanceof List<?> nodes) {
      return nodes;
    }
    throw new InvalidInputException(
        NODES, member.getUrn(), "Member '%s' needs '%s'.".formatted(member.getUrn(), NODES));
  }

  /** Returns the value of a document field that must be a string with text. */
  static String requireString(PackageMemberInputDTO member, String field) {
    if (member.getContent().get(field) instanceof String value && !value.isBlank()) {
      return value;
    }
    throw new InvalidInputException(
        field, member.getUrn(), "Member '%s' needs '%s'.".formatted(member.getUrn(), field));
  }

  /**
   * Returns a document field that must be a string, or null if the field is empty. A value of
   * another type is an error and not an empty field: a layer without the filter of its package
   * would show data that the package hides.
   */
  static String optionalString(PackageMemberInputDTO member, String field) {
    return optionalString(member, field, member.getContent().get(field));
  }

  private static String optionalString(PackageMemberInputDTO member, String field, Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof String text) {
      return text.isBlank() ? null : text;
    }
    throw new InvalidInputException(
        field,
        member.getUrn(),
        "Member '%s': '%s' must be a string.".formatted(member.getUrn(), field));
  }

  /** Returns a document field that must be a list of strings, or null if the field is empty. */
  static List<String> stringList(PackageMemberInputDTO member, String field) {
    Object value = member.getContent().get(field);
    if (value == null) {
      return null;
    }
    if (value instanceof List<?> list && list.stream().allMatch(String.class::isInstance)) {
      return list.stream().map(String.class::cast).toList();
    }
    throw new InvalidInputException(
        field,
        member.getUrn(),
        "Member '%s': '%s' must be a list of strings.".formatted(member.getUrn(), field));
  }

  /** Returns a document field that must be an object, or null if the field is empty. */
  private static Map<String, Object> optionalMap(PackageMemberInputDTO member, String field) {
    Object value = member.getContent().get(field);
    if (value == null) {
      return null;
    }
    if (value instanceof Map<?, ?> map) {
      Map<String, Object> copy = new LinkedHashMap<>();
      map.forEach((key, entry) -> copy.put(String.valueOf(key), entry));
      return copy;
    }
    throw new InvalidInputException(
        field,
        member.getUrn(),
        "Member '%s': '%s' must be an object.".formatted(member.getUrn(), field));
  }

  private static Map<String, Object> withoutKeys(Map<String, Object> content, String... keys) {
    Map<String, Object> copy = new LinkedHashMap<>(content);
    for (String key : keys) {
      copy.remove(key);
    }
    return copy;
  }
}
