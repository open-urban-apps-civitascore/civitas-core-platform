package de.civitascore.portal.service;

import static de.civitascore.portal.service.PreparedMember.ALTERNATIVE_STYLE_REFS;
import static de.civitascore.portal.service.PreparedMember.API_CALLS;
import static de.civitascore.portal.service.PreparedMember.CONNECTION_TYPE;
import static de.civitascore.portal.service.PreparedMember.DEFAULT_STYLE_REF;
import static de.civitascore.portal.service.PreparedMember.DEFS;
import static de.civitascore.portal.service.PreparedMember.DESCRIPTION;
import static de.civitascore.portal.service.PreparedMember.ELEMENT;
import static de.civitascore.portal.service.PreparedMember.ID;
import static de.civitascore.portal.service.PreparedMember.LAYER_NAME;
import static de.civitascore.portal.service.PreparedMember.NAME;
import static de.civitascore.portal.service.PreparedMember.NAMED_BY_DOCUMENT;
import static de.civitascore.portal.service.PreparedMember.NODES;
import static de.civitascore.portal.service.PreparedMember.NODE_REFERENCES;
import static de.civitascore.portal.service.PreparedMember.SINK_KEYS;
import static de.civitascore.portal.service.PreparedMember.SINK_REF;
import static de.civitascore.portal.service.PreparedMember.SOURCE;
import static de.civitascore.portal.service.PreparedMember.STAMPED_ID;
import static de.civitascore.portal.service.PreparedMember.TABLES;
import static de.civitascore.portal.service.PreparedMember.TABLE_ID;
import static de.civitascore.portal.service.PreparedMember.TARGET;
import static de.civitascore.portal.service.PreparedMember.TITLE;
import static de.civitascore.portal.service.PreparedMember.apiCalls;
import static de.civitascore.portal.service.PreparedMember.dataSetInput;
import static de.civitascore.portal.service.PreparedMember.dataSinkInput;
import static de.civitascore.portal.service.PreparedMember.dataSinkType;
import static de.civitascore.portal.service.PreparedMember.hasModel;
import static de.civitascore.portal.service.PreparedMember.layerInput;
import static de.civitascore.portal.service.PreparedMember.mappingInput;
import static de.civitascore.portal.service.PreparedMember.namedApiInput;
import static de.civitascore.portal.service.PreparedMember.optionalString;
import static de.civitascore.portal.service.PreparedMember.requireNodes;
import static de.civitascore.portal.service.PreparedMember.requireString;
import static de.civitascore.portal.service.PreparedMember.sinkTables;
import static de.civitascore.portal.service.PreparedMember.stringList;
import static de.civitascore.portal.service.PreparedMember.styleInput;

import de.civitascore.portal.model.connector.ConnectorConfiguration;
import de.civitascore.portal.model.connector.ConnectorJson;
import de.civitascore.portal.model.connector.HttpConnectorConfiguration;
import de.civitascore.portal.model.connector.MalformedDataSourceRequestException;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.UseCaseArtifact;
import de.civitascore.portal.model.input.LayerInputDTO;
import de.civitascore.portal.model.input.MappingInputDTO;
import de.civitascore.portal.model.input.PackageManifestInputDTO;
import de.civitascore.portal.model.input.PackageMemberInputDTO;
import de.civitascore.portal.model.input.PackageMemberKind;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataPoolRepository;
import de.civitascore.portal.service.PreparedMember.NodeReference;
import de.civitascore.portal.service.PreparedMember.SinkTable;
import de.civitascore.portal.service.PreparedMember.SourceApiCall;
import de.civitascore.portal.service.connector.ConnectorValidator;
import de.civitascore.portal.util.InvalidInputException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Checks a package before an install changes anything, and returns its members as {@link
 * PreparedMember} instances in the order of the install.
 *
 * <p>The checks run before the first change to the database or the registry, so that a bad package
 * fails early and the message names the member and the field. The install creates the Inputs of the
 * Dataset, the Mappings, the named APIs, the styles and the layers itself, so no controller
 * validates them; this component applies the same constraints with {@link Validator} and {@link
 * ConnectorValidator}.
 */
@Component
@RequiredArgsConstructor
public class PackagePreparer {

  static final String DATAPOOL_ID = "datapoolId";
  private static final String URN = "urn";
  private static final String DATA_SET_REF = "dataSetRef";
  private static final String CONTENT = "content";

  /**
   * Stands in for the id of a copy that the install has not created yet. The checks need a value
   * where the input of the platform requires an id.
   */
  private static final UUID NOT_CREATED_YET = new UUID(0, 0);

  /** The kinds whose copies belong to a Dataset. Their members name it in {@code dataSetRef}. */
  private static final Set<PackageMemberKind> PART_OF_DATASET =
      EnumSet.of(
          PackageMemberKind.API,
          PackageMemberKind.MAPPING,
          PackageMemberKind.DATASINK,
          PackageMemberKind.PIPELINE,
          PackageMemberKind.STYLE,
          PackageMemberKind.LAYER);

  /**
   * The fields that can name a Data structure of the package, by the kind of the member. The
   * install binds each of them to the copy. The field of a Data structure is its own identity.
   */
  private static final Map<PackageMemberKind, Set<String>> STRUCTURE_FIELDS =
      Map.of(
          PackageMemberKind.DATASTRUCTURE, Set.of(STAMPED_ID),
          PackageMemberKind.DATASOURCE, Set.of(ELEMENT, API_CALLS + "[]." + ELEMENT),
          PackageMemberKind.MAPPING, Set.of(SOURCE, TARGET),
          PackageMemberKind.DATASINK, Set.of(TABLES + "[]." + ELEMENT),
          PackageMemberKind.PIPELINE, Set.of(NODES + "[]." + ELEMENT));

  private final DataPoolRepository dataPoolRepository;
  private final ModelRegistryGateway modelRegistryGateway;
  private final ConnectorValidator connectorValidator;
  private final Validator validator;

  /** Reads the document of a Mapping member as the install reads it. */
  private final ObjectMapper objectMapper;

  /**
   * Checks the package before the install changes something, and returns its members in the order
   * of the install. The kinds come in the order of {@link PackageMemberKind}. The members of one
   * kind keep the order of the request.
   */
  List<PreparedMember> prepare(PackageManifestInputDTO manifest, UUID datapoolId) {
    List<PackageMemberInputDTO> members =
        manifest.getMembers().stream()
            .sorted(Comparator.comparing(PackageMemberInputDTO::getKind))
            .toList();
    Map<String, PackageMemberKind> kinds = kindsByIdentity(members);
    requireDataSetRefs(members, kinds);
    requireDatapoolWhereNecessary(members, datapoolId, manifest.getId());
    List<PreparedMember> prepared =
        members.stream().map(member -> prepare(member, kinds, datapoolId)).toList();
    // After the checks of each member, so that a reference to a member of the wrong kind gets the
    // message about the kind.
    requireSameDataSet(members);
    requireOneSinkOfEachType(members);
    requireKnownParts(members);
    requireNoOtherStructureReferences(members);
    return prepared;
  }

  /**
   * Whether the package has a member that exists only in a Data pool: a Data source or a Dataset.
   */
  static boolean needsDatapool(List<PackageMemberInputDTO> members) {
    return members.stream()
        .anyMatch(member ->
            member.getKind() == PackageMemberKind.DATASOURCE
                || member.getKind() == PackageMemberKind.DATASET);
  }

  /**
   * Returns the identities of a member in the package, without a version. A Data structure also has
   * the root {@code $id} of its document as an identity, because the other documents of a package
   * can reference the Data structure by it.
   */
  Set<String> identitiesOf(PackageMemberInputDTO member) {
    Set<String> identities = new LinkedHashSet<>();
    identities.add(key(member.getUrn()));
    if (member.getKind() == PackageMemberKind.DATASTRUCTURE
        && member.getContent().get(ID) instanceof String rootId
        && !rootId.isBlank()) {
      identities.add(key(rootId));
    }
    return identities;
  }

  /**
   * Returns an identity of the package without a version. A reference can name a version, but the
   * copy gets a version of this instance.
   */
  String key(String identity) {
    return modelRegistryGateway.logicalUrn(identity);
  }

  /**
   * Checks one member before the install changes something, and returns it with the name and the
   * description that its copy gets.
   */
  private PreparedMember prepare(
      PackageMemberInputDTO member, Map<String, PackageMemberKind> kinds, UUID datapoolId) {
    String name = requireName(member);
    return switch (member.getKind()) {
      case DATASTRUCTURE -> {
        String description = requireDescription(member);
        requireModel(member);
        yield new PreparedMember(member, name, description, null);
      }
      case DATASOURCE -> {
        String description = requireDescription(member);
        requireReference(member, ELEMENT, PackageMemberKind.DATASTRUCTURE, kinds);
        ConnectorConfiguration connector = requireValidConnector(member);
        checkApiCalls(member, kinds);
        yield new PreparedMember(member, name, description, connector);
      }
      case DATASET -> {
        String description = requireDescription(member);
        requireValid(dataSetInput(name, description, datapoolId, List.of()), member);
        yield new PreparedMember(member, name, description, null);
      }
      case API -> {
        requireValid(namedApiInput(member, name), member);
        yield new PreparedMember(member, name, null, null);
      }
      case MAPPING -> {
        checkOptionalReference(member, SOURCE, PackageMemberKind.DATASTRUCTURE, kinds);
        checkOptionalReference(member, TARGET, PackageMemberKind.DATASTRUCTURE, kinds);
        requireValid(readMapping(member, name), member);
        yield new PreparedMember(member, name, null, null);
      }
      case DATASINK -> {
        String description = optionalDescription(member);
        requireKnownSinkKeys(member);
        checkTables(member, kinds);
        requireValid(dataSinkInput(member, name, description, element -> element), member);
        yield new PreparedMember(member, name, description, null);
      }
      case PIPELINE -> {
        checkNodeReferences(member, kinds);
        yield new PreparedMember(member, name, optionalDescription(member), null);
      }
      case STYLE -> {
        requireValid(styleInput(member, name), member);
        yield new PreparedMember(member, name, null, null);
      }
      case LAYER -> {
        requireReference(member, SINK_REF, PackageMemberKind.DATASINK, kinds);
        checkOptionalReference(member, DEFAULT_STYLE_REF, PackageMemberKind.STYLE, kinds);
        List<String> alternativeStyles = stringList(member, ALTERNATIVE_STYLE_REFS);
        if (alternativeStyles != null) {
          alternativeStyles.forEach(reference ->
              checkReference(
                  member, ALTERNATIVE_STYLE_REFS, reference, PackageMemberKind.STYLE, kinds));
        }
        LayerInputDTO layer = layerInput(member, name);
        layer.setTableId(NOT_CREATED_YET);
        requireValid(layer, member);
        yield new PreparedMember(member, name, null, null);
      }
    };
  }

  /**
   * Returns the kind of each member by its identity in the package. The members reference each
   * other by these identities, so two members must not have the same identity.
   */
  private Map<String, PackageMemberKind> kindsByIdentity(List<PackageMemberInputDTO> members) {
    Map<String, PackageMemberKind> kinds = new HashMap<>();
    for (PackageMemberInputDTO member : members) {
      for (String identity : identitiesOf(member)) {
        if (kinds.putIfAbsent(identity, member.getKind()) != null) {
          throw new InvalidInputException(
              URN,
              member.getUrn(),
              "Two members of the package have the identity '%s'.".formatted(identity));
        }
      }
    }
    return kinds;
  }

  /**
   * A member whose copy belongs to a Dataset names that Dataset in {@code dataSetRef}, also when
   * the package has only one Dataset. The other members belong to no Dataset and name none.
   */
  private void requireDataSetRefs(
      List<PackageMemberInputDTO> members, Map<String, PackageMemberKind> kinds) {
    for (PackageMemberInputDTO member : members) {
      String dataSetRef = member.getDataSetRef();
      boolean namesDataSet = dataSetRef != null && !dataSetRef.isBlank();
      if (PART_OF_DATASET.contains(member.getKind())) {
        if (!namesDataSet) {
          throw new InvalidInputException(
              DATA_SET_REF,
              member.getUrn(),
              "Member '%s' belongs to a Dataset, so it must name the Dataset in '%s'."
                  .formatted(member.getUrn(), DATA_SET_REF));
        }
        checkReference(member, DATA_SET_REF, dataSetRef, PackageMemberKind.DATASET, kinds);
      } else if (namesDataSet) {
        throw new InvalidInputException(
            DATA_SET_REF,
            member.getUrn(),
            ("Member '%s' is of the kind %s, which belongs to no Dataset, so it must not name one"
                    + " in '%s'.")
                .formatted(member.getUrn(), kindName(member.getKind()), DATA_SET_REF));
      }
    }
  }

  /**
   * A Pipeline and a layer use only the Mappings, Data sinks and styles of their own Dataset. Data
   * sources serve all Datasets of the package, so a reference to a Data source is free.
   */
  private void requireSameDataSet(List<PackageMemberInputDTO> members) {
    Map<String, String> dataSetOf = new HashMap<>();
    for (PackageMemberInputDTO member : members) {
      if (PART_OF_DATASET.contains(member.getKind())) {
        dataSetOf.put(key(member.getUrn()), key(member.getDataSetRef()));
      }
    }
    for (PackageMemberInputDTO member : members) {
      if (member.getKind() == PackageMemberKind.PIPELINE) {
        List<?> nodes = requireNodes(member);
        for (int index = 0; index < nodes.size(); index++) {
          if (!(nodes.get(index) instanceof Map<?, ?> node)) {
            continue;
          }
          for (NodeReference reference : NODE_REFERENCES) {
            if (reference.kind() != PackageMemberKind.DATASOURCE
                && node.get(reference.field()) instanceof String value
                && !value.isBlank()) {
              String field = "%s[%d].%s".formatted(NODES, index, reference.field());
              requireSameDataSet(member, field, value, dataSetOf);
            }
          }
        }
      } else if (member.getKind() == PackageMemberKind.LAYER) {
        requireSameDataSet(member, SINK_REF, requireString(member, SINK_REF), dataSetOf);
        String defaultStyle = optionalString(member, DEFAULT_STYLE_REF);
        if (defaultStyle != null) {
          requireSameDataSet(member, DEFAULT_STYLE_REF, defaultStyle, dataSetOf);
        }
        List<String> alternativeStyles = stringList(member, ALTERNATIVE_STYLE_REFS);
        if (alternativeStyles != null) {
          alternativeStyles.forEach(
              style -> requireSameDataSet(member, ALTERNATIVE_STYLE_REFS, style, dataSetOf));
        }
      }
    }
  }

  private void requireSameDataSet(
      PackageMemberInputDTO member, String field, String reference, Map<String, String> dataSetOf) {
    String other = dataSetOf.get(key(reference));
    if (other != null && !other.equals(key(member.getDataSetRef()))) {
      throw new InvalidInputException(
          field,
          member.getUrn(),
          "Member '%s' references '%s' in '%s', but that member belongs to another Dataset."
              .formatted(member.getUrn(), reference, field));
    }
  }

  /** A Dataset has at most one Data sink of each type. A POSTGIS Data sink has all its tables. */
  private void requireOneSinkOfEachType(List<PackageMemberInputDTO> members) {
    Map<String, Set<DataSinkType>> typesOfDataSet = new HashMap<>();
    for (PackageMemberInputDTO member : members) {
      if (member.getKind() != PackageMemberKind.DATASINK) {
        continue;
      }
      DataSinkType type = dataSinkType(member);
      if (!typesOfDataSet
          .computeIfAbsent(
              key(member.getDataSetRef()), dataSet -> EnumSet.noneOf(DataSinkType.class))
          .add(type)) {
        throw new InvalidInputException(
            CONNECTION_TYPE,
            member.getUrn(),
            "Member '%s' is a second Data sink of the type %s, but a Dataset can have only one."
                .formatted(member.getUrn(), type));
      }
    }
  }

  /**
   * A node names an API call by its id in the Data source that it references. A node and a layer
   * name a table by its id in the Data sink that they reference. A node can name neither, because
   * the platform accepts an unfinished Pipeline, but a layer needs a table.
   */
  private void requireKnownParts(List<PackageMemberInputDTO> members) {
    Map<String, Set<String>> partsOf = new HashMap<>();
    for (PackageMemberInputDTO member : members) {
      if (member.getKind() == PackageMemberKind.DATASOURCE) {
        partsOf.put(
            key(member.getUrn()),
            apiCalls(member).stream()
                .map(SourceApiCall::id)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
      } else if (member.getKind() == PackageMemberKind.DATASINK) {
        partsOf.put(
            key(member.getUrn()),
            sinkTables(member).stream().map(SinkTable::id).collect(Collectors.toSet()));
      }
    }
    for (PackageMemberInputDTO member : members) {
      if (member.getKind() == PackageMemberKind.PIPELINE) {
        List<?> nodes = requireNodes(member);
        for (int index = 0; index < nodes.size(); index++) {
          if (!(nodes.get(index) instanceof Map<?, ?> node)) {
            continue;
          }
          for (NodeReference reference : NODE_REFERENCES) {
            String part = reference.partOf(node);
            if (part != null) {
              String field = "%s[%d].%s".formatted(NODES, index, reference.partField());
              requireKnownPart(
                  member, field, part, node.get(reference.field()), reference.kind(), partsOf);
            }
          }
        }
      } else if (member.getKind() == PackageMemberKind.LAYER) {
        requireKnownPart(
            member,
            TABLE_ID,
            requireString(member, TABLE_ID),
            requireString(member, SINK_REF),
            PackageMemberKind.DATASINK,
            partsOf);
      }
    }
  }

  private void requireKnownPart(
      PackageMemberInputDTO member,
      String field,
      String part,
      Object owner,
      PackageMemberKind kindOfOwner,
      Map<String, Set<String>> partsOf) {
    boolean known =
        owner instanceof String urn
            && !urn.isBlank()
            && partsOf.getOrDefault(key(urn), Set.of()).contains(part);
    if (!known) {
      String message =
          kindOfOwner == PackageMemberKind.DATASOURCE
              ? "Member '%s' references the API call '%s' in '%s', but its Data source has no such"
                  + " API call."
              : "Member '%s' references the table '%s' in '%s', but its Data sink has no such"
                  + " table.";
      throw new InvalidInputException(
          field, member.getUrn(), message.formatted(member.getUrn(), part, field));
    }
  }

  /**
   * The install binds only the fields that it knows. In another field, a reference to a Data
   * structure of the package stays as it is: another instance does not know its URN, and the
   * instance of the original uses the original and not the copy. So the package can have no such
   * reference, for example a {@code $ref} from one Data structure to another. A reference to a Data
   * structure outside the package is not a matter of this check.
   */
  private void requireNoOtherStructureReferences(List<PackageMemberInputDTO> members) {
    Set<String> structures = new HashSet<>();
    for (PackageMemberInputDTO member : members) {
      if (member.getKind() == PackageMemberKind.DATASTRUCTURE) {
        for (String identity : identitiesOf(member)) {
          structures.add(identity);
          structures.addAll(modelRegistryGateway.hostModelUrnsOf(identity));
        }
        if (member.getContent().get(DEFS) instanceof Map<?, ?> elements) {
          for (Object element : elements.values()) {
            if (element instanceof Map<?, ?> schema && schema.get(ID) instanceof String id) {
              structures.add(key(id));
            }
          }
        }
      }
    }
    for (PackageMemberInputDTO member : members) {
      requireNoOtherStructureReference(member, "", member.getContent(), structures);
    }
  }

  private void requireNoOtherStructureReference(
      PackageMemberInputDTO member, String field, Object value, Set<String> structures) {
    switch (value) {
      case Map<?, ?> map ->
          map.forEach((name, entry) -> {
            // An $id gives an identity and references nothing. The styles only place the diagram.
            if (!(ID.equals(name) && entry instanceof String)
                && !ModelRegistryGateway.X_UI_STYLES.equals(name)) {
              requireNoOtherStructureReference(
                  member, field.isEmpty() ? "" + name : field + "." + name, entry, structures);
            }
          });
      case List<?> list -> {
        for (int index = 0; index < list.size(); index++) {
          requireNoOtherStructureReference(
              member, "%s[%d]".formatted(field, index), list.get(index), structures);
        }
      }
      case String text when namesOneOf(structures, text) && !isStructureField(member, field) ->
          throw invalidField(
              member,
              field,
              ("references '%s', but the install binds no reference to a Data structure of the"
                      + " package in this field")
                  .formatted(text));
      case null, default -> {
        // No reference.
      }
    }
  }

  /** Whether the text is one of the identities. A reference can also name a part of the schema. */
  private boolean namesOneOf(Set<String> identities, String text) {
    return text.startsWith("urn:") && identities.contains(key(text.split("#", 2)[0]));
  }

  private static boolean isStructureField(PackageMemberInputDTO member, String field) {
    return STRUCTURE_FIELDS
        .getOrDefault(member.getKind(), Set.of())
        .contains(field.replaceAll("\\[\\d+]", "[]"));
  }

  /**
   * Data sources and Datasets exist only in a Data pool. A package cannot know the Data pools of
   * this instance, so the request names the Data pool.
   */
  private void requireDatapoolWhereNecessary(
      List<PackageMemberInputDTO> members, UUID datapoolId, String packageId) {
    if (!needsDatapool(members)) {
      return;
    }
    if (datapoolId == null) {
      throw new InvalidInputException(
          DATAPOOL_ID,
          packageId,
          ("Package '%s' has Data sources or a Dataset, so the request must name their Data pool"
                  + " in 'datapoolId'.")
              .formatted(packageId));
    }
    if (!dataPoolRepository.existsById(datapoolId)) {
      throw new InvalidInputException(
          DATAPOOL_ID, datapoolId, "The Data pool '%s' does not exist.".formatted(datapoolId));
    }
  }

  /**
   * Returns the name of the copy. The member gives it, or its document gives it: as {@code name}
   * for a named API and a style, as {@code layerName} for a layer, as {@code title} for the other
   * kinds. For a style and a layer, the name in the document comes first, because the platform
   * knows them by it. The record keeps the name, so the name must fit into a line of the record.
   */
  private static String requireName(PackageMemberInputDTO member) {
    String documentField =
        switch (member.getKind()) {
          case API, STYLE -> NAME;
          case LAYER -> LAYER_NAME;
          default -> TITLE;
        };
    String documentName = optionalString(member, documentField);
    String name =
        NAMED_BY_DOCUMENT.contains(member.getKind())
            ? firstWithText(documentName, member.getName())
            : firstWithText(member.getName(), documentName);
    if (name == null) {
      throw new InvalidInputException(
          NAME,
          member.getUrn(),
          "Member '%s' needs a name or a document %s.".formatted(member.getUrn(), documentField));
    }
    if (name.length() > UseCaseArtifact.NAME_LENGTH) {
      throw new InvalidInputException(
          NAME,
          member.getUrn(),
          "The name of member '%s' must not exceed %d characters."
              .formatted(member.getUrn(), UseCaseArtifact.NAME_LENGTH));
    }
    return name;
  }

  /**
   * Returns the description of the copy. The platform requires a description for each Data
   * structure, Data source and Dataset. The member gives it, or its document gives it as {@code
   * description}.
   */
  private static String requireDescription(PackageMemberInputDTO member) {
    String description = optionalDescription(member);
    if (description == null) {
      throw new InvalidInputException(
          DESCRIPTION,
          member.getUrn(),
          "Member '%s' needs a description or a document description.".formatted(member.getUrn()));
    }
    return description;
  }

  /**
   * A Data structure member brings its model in {@code content}. A document that has only an {@code
   * $id}, a title or a description would give a Data structure without a model.
   */
  private static void requireModel(PackageMemberInputDTO member) {
    if (!hasModel(member.getContent())) {
      throw new InvalidInputException(
          CONTENT,
          member.getUrn(),
          "Member '%s' needs a model in '%s': a schema with a shape or with '%s'."
              .formatted(member.getUrn(), CONTENT, DEFS));
    }
  }

  /** Returns the description of the member or of its document, or null if neither has one. */
  private static String optionalDescription(PackageMemberInputDTO member) {
    return firstWithText(member.getDescription(), optionalString(member, DESCRIPTION));
  }

  /** Returns the first value that has text, or null if no value has text. */
  private static String firstWithText(String value, String fallback) {
    if (value != null && !value.isBlank()) {
      return value;
    }
    return fallback == null || fallback.isBlank() ? null : fallback;
  }

  /** Checks a document field that must name a member of the package of the expected kind. */
  private void requireReference(
      PackageMemberInputDTO member,
      String field,
      PackageMemberKind expected,
      Map<String, PackageMemberKind> kinds) {
    checkReference(member, field, requireString(member, field), expected, kinds);
  }

  /**
   * Checks a document field that can be empty. If it has a value, the value must name a member of
   * the package of the expected kind.
   */
  private void checkOptionalReference(
      PackageMemberInputDTO member,
      String field,
      PackageMemberKind expected,
      Map<String, PackageMemberKind> kinds) {
    String reference = optionalString(member, field);
    if (reference != null) {
      checkReference(member, field, reference, expected, kinds);
    }
  }

  /**
   * Checks that a reference names a member of the package of the expected kind. The order of the
   * kinds makes sure that the copy of that member exists when the install binds the reference.
   */
  private void checkReference(
      PackageMemberInputDTO member,
      String field,
      String reference,
      PackageMemberKind expected,
      Map<String, PackageMemberKind> kinds) {
    PackageMemberKind kind = kinds.get(key(reference));
    if (kind == null) {
      throw new InvalidInputException(
          field,
          member.getUrn(),
          "Member '%s' references '%s' in '%s', but the package has no member with this identity."
              .formatted(member.getUrn(), reference, field));
    }
    if (kind != expected) {
      throw new InvalidInputException(
          field,
          member.getUrn(),
          "Member '%s' references '%s' in '%s', but this member is not of the kind %s."
              .formatted(member.getUrn(), reference, field, kindName(expected)));
    }
  }

  private static void requireKnownSinkKeys(PackageMemberInputDTO member) {
    member.getContent().keySet().stream()
        .filter(key -> !SINK_KEYS.contains(key))
        .sorted()
        .findFirst()
        .ifPresent(key -> {
          throw invalidField(member, key, "a Data sink of a package cannot have this field");
        });
  }

  /**
   * Checks that no two API calls have the same id, and that an API call with a Data structure of
   * its own references one of the package.
   */
  private void checkApiCalls(PackageMemberInputDTO member, Map<String, PackageMemberKind> kinds) {
    Set<String> ids = new HashSet<>();
    List<SourceApiCall> apiCalls = apiCalls(member);
    for (int index = 0; index < apiCalls.size(); index++) {
      SourceApiCall apiCall = apiCalls.get(index);
      if (apiCall.id() != null && !ids.add(apiCall.id())) {
        throw invalidField(
            member,
            "%s[%d].%s".formatted(API_CALLS, index, STAMPED_ID),
            "two API calls have the id '%s'".formatted(apiCall.id()));
      }
      if (apiCall.element() != null) {
        checkReference(
            member,
            "%s[%d].%s".formatted(API_CALLS, index, ELEMENT),
            apiCall.element(),
            PackageMemberKind.DATASTRUCTURE,
            kinds);
      }
    }
  }

  /** Checks that each table has an id of its own and references a Data structure of the package. */
  private void checkTables(PackageMemberInputDTO member, Map<String, PackageMemberKind> kinds) {
    Set<String> ids = new HashSet<>();
    List<SinkTable> tables = sinkTables(member);
    for (int index = 0; index < tables.size(); index++) {
      SinkTable table = tables.get(index);
      if (!ids.add(table.id())) {
        throw invalidField(
            member,
            "%s[%d].%s".formatted(TABLES, index, STAMPED_ID),
            "two tables have the id '%s'".formatted(table.id()));
      }
      checkReference(
          member,
          "%s[%d].%s".formatted(TABLES, index, ELEMENT),
          table.element(),
          PackageMemberKind.DATASTRUCTURE,
          kinds);
    }
  }

  /** Checks each reference in the nodes of a Pipeline. */
  private void checkNodeReferences(
      PackageMemberInputDTO member, Map<String, PackageMemberKind> kinds) {
    List<?> nodes = requireNodes(member);
    for (int index = 0; index < nodes.size(); index++) {
      if (!(nodes.get(index) instanceof Map<?, ?> node)) {
        continue;
      }
      for (NodeReference reference : NODE_REFERENCES) {
        if (node.get(reference.field()) instanceof String value && !value.isBlank()) {
          String field = "%s[%d].%s".formatted(NODES, index, reference.field());
          checkReference(member, field, value, reference.kind(), kinds);
        }
      }
    }
  }

  /** Returns the name of a kind in a request. */
  private static String kindName(PackageMemberKind kind) {
    return kind.name().toLowerCase(Locale.ROOT);
  }

  /**
   * Reads the connector from the document of a Data source member, and checks it as the platform
   * checks the connector of a new Data source.
   */
  private ConnectorConfiguration requireValidConnector(PackageMemberInputDTO member) {
    ConnectorConfiguration connector;
    try {
      connector = ConnectorJson.readDocument(member.getContent());
    } catch (MalformedDataSourceRequestException e) {
      throw new InvalidInputException(
          ConnectorJson.ROOT,
          member.getUrn(),
          "Member '%s': %s".formatted(member.getUrn(), e.getMessage()));
    }
    connectorValidator.validate(connector, ConnectorValidator.Stage.DRAFT).stream()
        .findFirst()
        .ifPresent(violation -> {
          throw invalidField(member, violation.path(), violation.message());
        });
    if (connector instanceof HttpConnectorConfiguration http && http.apiCalls() != null) {
      requireNoVersionInApiCalls(member, http);
    }
    return connector;
  }

  /**
   * An API call can name a Data structure version by its id. The id belongs to one instance, so a
   * package cannot know it and names a Data structure of the package in {@code element} instead.
   * The install must also not use the id: for this route, OPA checks only the Data pool, so nobody
   * checked that the caller can read the version.
   */
  private static void requireNoVersionInApiCalls(
      PackageMemberInputDTO member, HttpConnectorConfiguration connector) {
    List<HttpConnectorConfiguration.ApiCall> apiCalls = connector.apiCalls();
    for (int index = 0; index < apiCalls.size(); index++) {
      if (apiCalls.get(index).dataStructureVersionId() != null) {
        throw invalidField(
            member,
            "connector.apiCalls[%d].dataStructureVersionId".formatted(index),
            "a package cannot name a Data structure version of an instance");
      }
    }
  }

  /**
   * Applies the constraints that the endpoint of the input applies. Reports the first violation by
   * field, so that the same package always fails with the same message.
   */
  private <T> void requireValid(T input, PackageMemberInputDTO member) {
    validator.validate(input).stream()
        .min(
            Comparator.comparing(
                (ConstraintViolation<T> violation) -> violation.getPropertyPath().toString()))
        .ifPresent(violation -> {
          throw invalidField(
              member, violation.getPropertyPath().toString(), violation.getMessage());
        });
  }

  /**
   * Reads the document of a Mapping member into the input of the Mapping API, as the install reads
   * it later. A value that does not fit the input fails here, before the first change, and the
   * message names the member and the field.
   */
  private MappingInputDTO readMapping(PackageMemberInputDTO member, String name) {
    try {
      return mappingInput(member, name, objectMapper);
    } catch (JacksonException | IllegalArgumentException e) {
      throw invalidField(member, CONTENT, "a value has the wrong type for a Mapping");
    }
  }

  private static InvalidInputException invalidField(
      PackageMemberInputDTO member, String field, String problem) {
    return new InvalidInputException(
        field,
        member.getUrn(),
        "Member '%s', field '%s': %s".formatted(member.getUrn(), field, problem));
  }
}
