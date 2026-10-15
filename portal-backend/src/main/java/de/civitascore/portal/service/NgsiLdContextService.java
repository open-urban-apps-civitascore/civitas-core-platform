package de.civitascore.portal.service;

import de.civitascore.configadapter.model.dataset.CoreUrn;
import de.civitascore.configadapter.model.dataset.DataStructureSchema;
import de.civitascore.portal.configuration.CivitasProperties;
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
 * The JSON-LD {@code @context} of a data structure version, as NGSI-LD clients and the NGSI-LD
 * storage use it to expand the short attribute and type names of an entity into IRIs.
 *
 * <p>A context belongs to one published (AVAILABLE) data structure version and never changes, so
 * clients can cache it. The IRIs of its terms point back into the context document itself: {@code
 * <api base>/v1/contexts/<element URN>#<term>}. Entity types are not part of the data structure, so
 * {@code @vocab} expands every other term into the same namespace.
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

  /** The public path of the context endpoint, below the API base URL. */
  static final String CONTEXTS_PATH = "/v1/contexts/";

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
  private final CivitasProperties civitasProperties;

  /**
   * The public URL of the context of a data structure version.
   *
   * @param elementUrn the versioned CORE URN of the version's model, as an NGSI_LD sink names it
   */
  public String publicContextUrl(String elementUrn) {
    return civitasProperties.api().baseUrl() + CONTEXTS_PATH + elementUrn;
  }

  /**
   * The context document of a data structure version.
   *
   * @param elementUrn the versioned CORE URN of the version's model
   * @return the document, or empty when the URN names no AVAILABLE data structure version
   */
  @Transactional(readOnly = true)
  public Optional<Map<String, Object>> context(String elementUrn) {
    if (!CoreUrn.isValid(elementUrn) || !isAvailable(elementUrn)) {
      return Optional.empty();
    }
    return modelRegistryGateway
        .fetchInlinedModel(elementUrn)
        .filter(model -> !model.isEmpty())
        .map(model -> buildContext(elementUrn, model));
  }

  /**
   * The links of an NGSI_LD named API: one for each NGSI_LD sink of the dataset, to the context of
   * its data structure version and titled with its entity type.
   *
   * @param dataSet the dataset of the named API
   * @return the links, in the order of the sinks; empty when the dataset has no configured NGSI_LD
   *     sink
   */
  public List<NamedApiOutputDTO.Link> contextLinks(DataSet dataSet) {
    return dataSinkRepository.findByDataSetId(dataSet.getId()).stream()
        .filter(sink -> sink.getDataSinkType() == DataSinkType.NGSI_LD)
        .map(this::contextLink)
        .filter(Objects::nonNull)
        .toList();
  }

  private NamedApiOutputDTO.Link contextLink(DataSink sink) {
    if (sink.getConfigurationUrn() == null) {
      return null;
    }
    Map<String, Object> configuration =
        modelRegistryGateway
            .fetchPayload(sink.getConfigurationUrn())
            .map(ModelRegistryGateway.RegistryDocument::content)
            .orElse(Map.of());
    if (!(configuration.get("element") instanceof String element)) {
      return null;
    }
    String entityType = configuration.get("entityType") instanceof String type ? type : null;
    return new NamedApiOutputDTO.Link(CONTEXT_LINK_REL, publicContextUrl(element), entityType);
  }

  /**
   * Only a version record that pins exactly this URN counts. An old draft pin of a record that is
   * now AVAILABLE names a model that was never published, so it gets no context.
   */
  private boolean isAvailable(String elementUrn) {
    return dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
        elementUrn, DataStructureVersionStatus.AVAILABLE);
  }

  private Map<String, Object> buildContext(String elementUrn, Map<String, Object> model) {
    String namespace = publicContextUrl(elementUrn) + "#";
    Map<String, Object> terms = new LinkedHashMap<>();
    terms.put("@vocab", namespace);
    if (model.get("title") instanceof String title && TERM.matcher(title).matches()) {
      terms.put(title, namespace + title);
    }
    for (String property : propertyNames(elementUrn, model)) {
      if (!CORE_MEMBERS.contains(property) && TERM.matcher(property).matches()) {
        terms.put(property, namespace + property);
      }
    }
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("@context", List.of(terms, CORE_CONTEXT));
    return document;
  }

  /**
   * The attribute names of the model, resolved the same way the deploy engine resolves them. A
   * model it cannot resolve still gets a context: {@code @vocab} covers every name.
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
