package de.civitascore.portal.service;

import de.civitascore.configadapter.model.dataset.CoreUrn;
import de.civitascore.configadapter.model.dataset.DataStructureSchema;
import de.civitascore.configadapter.model.dataset.NgsiLdContextId;
import de.civitascore.configadapter.model.dataset.NgsiLdCoreTerms;
import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.output.NamedApiOutputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.owasp.encoder.Encode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The JSON-LD {@code @context} of an NGSI-LD entity type, as NGSI-LD clients and the NGSI-LD
 * storage use it to expand the short attribute and type names of an entity into IRIs.
 *
 * <p>A context belongs to one entity type of one published (AVAILABLE) data structure version. Its
 * ID is {@code <element URN>:<entity type>} ({@link NgsiLdContextId}). It never changes, so clients
 * can cache it. The IRIs of its terms use the logical URN of the data structure (the element URN
 * without its version) as namespace: {@code <logical element URN>#<term>}. Thus the IRIs do not
 * change between the versions of a data structure and do not depend on the API domain.
 *
 * <p>The entity type and each attribute of the data structure are explicit terms. The NGSI-LD core
 * context comes last and sets its own {@code @vocab}, so any other term expands into the NGSI-LD
 * default namespace. An own {@code @vocab} would have no effect. A name that the core context
 * defines (for example {@code status}, {@code description}, {@code location}) gets no own term: the
 * core context is {@code @protected} and wins, so the name keeps its NGSI-LD core IRI (W-4).
 *
 * <p>Clients load a context through the named NGSI-LD API of the dataset, at {@code <named API
 * URL>/ngsi-ld/v1/jsonldContexts/<context ID>}. The release saga carries the document of each
 * NGSI_LD sink (C13), and the NGSI-LD config adapter writes it to the context backend, which serves
 * it to the gateway, the NGSI-LD storage and NiFi.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NgsiLdContextService {

  /** The NGSI-LD core context, which comes last in every context the platform serves. */
  public static final String CORE_CONTEXT =
      "https://uri.etsi.org/ngsi-ld/v1/ngsi-ld-core-context-v1.9.jsonld";

  /** The relation of a named API link to the context of one entity type. */
  public static final String CONTEXT_LINK_REL = "ngsi-ld-context";

  /** The path of the NGSI-LD "Serve @context" endpoint, below the URL of a named NGSI-LD API. */
  static final String JSONLD_CONTEXTS_PATH = "/ngsi-ld/v1/jsonldContexts/";

  /**
   * A property name that is safe as a JSON-LD term and as an IRI fragment: no keyword ({@code @}),
   * no compact IRI ({@code :}) and no character that would need escaping in the fragment.
   */
  private static final Pattern TERM = Pattern.compile("[A-Za-z_][A-Za-z0-9_.-]*");

  /** The entity id and type are NGSI-LD core members, not attributes. */
  private static final Set<String> CORE_MEMBERS = Set.of("id", "type");

  private final ModelRegistryGateway modelRegistryGateway;
  private final DataStructureVersionRepository dataStructureVersionRepository;
  private final DataSinkRepository dataSinkRepository;

  /**
   * An entity type of a dataset and the data structure version that defines it.
   *
   * @param element the versioned CORE URN of the version's model, as an NGSI_LD sink names it
   * @param entityType the NGSI-LD entity type
   */
  public record ContextType(String element, String entityType) {}

  /**
   * The context document of an entity type.
   *
   * @param contextId {@code <element URN>:<entity type>}, see {@link NgsiLdContextId}
   * @return the document, or empty when the ID is not valid or its URN names no AVAILABLE data
   *     structure version
   */
  @Transactional(readOnly = true)
  public Optional<Map<String, Object>> context(String contextId) {
    Optional<NgsiLdContextId> id = NgsiLdContextId.parse(contextId);
    if (id.isEmpty() || !isAvailable(id.get().element())) {
      return Optional.empty();
    }
    String elementUrn = id.get().element();
    return modelRegistryGateway
        .fetchInlinedModel(elementUrn)
        .filter(model -> !model.isEmpty())
        .map(model -> buildContext(elementUrn, id.get().entityType(), model));
  }

  /**
   * The entity types of the NGSI_LD sinks of a dataset, each with the data structure version that
   * defines it. Several sinks can have the same element and entity type; such a pair occurs only
   * once.
   *
   * @param dataSet the dataset
   * @return the pairs, in the order of the sinks; empty when the dataset has no NGSI_LD sink with
   *     an element and an entity type
   */
  public List<ContextType> contextTypes(DataSet dataSet) {
    return dataSinkRepository
        .findByDataSetIdAndState(dataSet.getId(), DataSinkState.ACTIVE)
        .stream()
        .filter(sink -> sink.getDataSinkType() == DataSinkType.NGSI_LD)
        .map(this::contextType)
        .filter(Objects::nonNull)
        .distinct()
        .toList();
  }

  /**
   * The links of an NGSI_LD named API: one for each entity type, to its context below the path of
   * this named API, and titled with the entity type.
   *
   * @param namedApiUrl the public URL of the named API, {@code <dataset URL>/<slug>}
   * @param types the entity types of the dataset, from {@link #contextTypes(DataSet)}
   * @return the links, in the order of the types
   */
  public static List<NamedApiOutputDTO.Link> contextLinks(
      String namedApiUrl, List<ContextType> types) {
    // Without the URL of the named API there is no path for the contexts.
    if (namedApiUrl == null || namedApiUrl.isBlank()) {
      return List.of();
    }
    return types.stream()
        .map(
            type ->
                new NamedApiOutputDTO.Link(
                    CONTEXT_LINK_REL,
                    namedApiUrl
                        + JSONLD_CONTEXTS_PATH
                        + NgsiLdContextId.of(type.element(), type.entityType()),
                    type.entityType()))
        .toList();
  }

  private ContextType contextType(DataSink sink) {
    if (sink.getConfigurationUrn() == null) {
      return null;
    }
    Map<String, Object> configuration =
        modelRegistryGateway
            .fetchPayload(sink.getConfigurationUrn())
            .map(ModelRegistryGateway.RegistryDocument::content)
            .orElse(Map.of());
    if (!(configuration.get("element") instanceof String element)
        || !(configuration.get("entityType") instanceof String entityType)) {
      return null;
    }
    return new ContextType(element, entityType);
  }

  /**
   * Only a version record that pins exactly this URN counts. An old draft pin of a record that is
   * now AVAILABLE names a model that was never published, so it gets no context.
   */
  private boolean isAvailable(String elementUrn) {
    return dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
        elementUrn, DataStructureVersionStatus.AVAILABLE);
  }

  private Map<String, Object> buildContext(
      String elementUrn, String entityType, Map<String, Object> model) {
    String namespace = CoreUrn.logicalUrn(elementUrn) + "#";
    Map<String, Object> terms = new LinkedHashMap<>();
    if (!NgsiLdCoreTerms.isCoreTerm(entityType)) {
      terms.put(entityType, namespace + entityType);
    }
    for (String property : propertyNames(elementUrn, model)) {
      if (!CORE_MEMBERS.contains(property)
          && !NgsiLdCoreTerms.isCoreTerm(property)
          && TERM.matcher(property).matches()) {
        terms.put(property, namespace + property);
      }
    }
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("@context", List.of(terms, CORE_CONTEXT));
    return document;
  }

  /**
   * The attribute names of the model, resolved the same way the deploy engine resolves them. A
   * model it cannot resolve still gets a context with the entity type only; its attributes expand
   * into the NGSI-LD default namespace.
   */
  private static Set<String> propertyNames(String elementUrn, Map<String, Object> model) {
    try {
      return DataStructureSchema.resolveDefinition(model).properties().keySet();
    } catch (IllegalArgumentException e) {
      log.warn(
          "Cannot resolve the properties of {} for its JSON-LD context: {}",
          Encode.forJava(elementUrn),
          Encode.forJava(e.getMessage()));
      return Set.of();
    }
  }
}
