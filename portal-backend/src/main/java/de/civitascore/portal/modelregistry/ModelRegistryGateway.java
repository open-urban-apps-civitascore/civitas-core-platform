package de.civitascore.portal.modelregistry;

import de.civitascore.modelforge.contract.ArtifactId;
import de.civitascore.modelforge.contract.ArtifactKind;
import de.civitascore.modelforge.contract.ArtifactView;
import de.civitascore.modelforge.contract.ArtifactWriteResult;
import de.civitascore.modelforge.contract.CopyIntoDataStructureCommand;
import de.civitascore.modelforge.contract.CopyVersionCommand;
import de.civitascore.modelforge.contract.CreateArtifactCommand;
import de.civitascore.modelforge.contract.DependencyClosureView;
import de.civitascore.modelforge.contract.DependencyQuery;
import de.civitascore.modelforge.contract.Diagnostic;
import de.civitascore.modelforge.contract.ForeignReference;
import de.civitascore.modelforge.contract.ForeignReferencesQuery;
import de.civitascore.modelforge.contract.ImportResult;
import de.civitascore.modelforge.contract.ImportSchemaCommand;
import de.civitascore.modelforge.contract.OverwriteVersionCommand;
import de.civitascore.modelforge.contract.RootCheck;
import de.civitascore.modelforge.contract.SaveArtifactCommand;
import de.civitascore.modelforge.contract.SchemaViewQuery;
import de.civitascore.modelforge.contract.ValidationFailedException;
import de.civitascore.modelforge.facade.ModelForge;
import de.civitascore.modelforge.urn.UrnParser;
import de.civitascore.portal.util.InvalidInputException;
import de.civitascore.portal.util.ModelMemberUnreachableException;
import de.civitascore.portal.util.ModelMissingException;
import de.civitascore.portal.util.ModelReferenceNotAvailableException;
import de.civitascore.portal.util.ModelRootMissingException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.owasp.encoder.Encode;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Anti-corruption layer around embedded Model Forge.
 *
 * <p>This is the <b>only</b> portal-backend package that depends on {@code
 * de.civitascore.modelforge.*}; Model Forge types never leak past it. It exposes schema validation,
 * storing/reading/deleting the model of a data structure version (stage 2/3) and the opaque JSON
 * payloads of pipelines, data sinks and data sources (stage 4).
 *
 * <p><b>Styles convention:</b> UI styles (canvas positions, React Flow layout, …) are model
 * content. They ride inside the stored document under the top-level keyword {@value #X_UI_STYLES};
 * Model Forge's schema fidelity preserves unknown {@code x-*} keywords verbatim. The gateway merges
 * the host's separate {@code styles} map into the document on write and splits it off again on
 * read, so host DTOs keep their stable separate {@code model}/{@code styles} fields. The saga path
 * uses {@link #fetchInlinedModel(String)}, which strips the keyword so the event payload stays a
 * pure schema document.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ModelRegistryGateway {

  /** Top-level document keyword carrying the host's UI styles inside the stored content. */
  public static final String X_UI_STYLES = "x-ui-styles";

  /** The one version a payload artifact holds; a later store overwrites it. */
  private static final String PAYLOAD_VERSION = "1.0.0";

  /** DataSet manifest field of the stable name of the dataset's SQL schema. */
  public static final String STATIC_NAME = "staticName";

  private final ModelForge modelForge;

  private final ObjectMapper objectMapper;

  /**
   * The pin a caller stores on the shell to reference a stored content version. Model Forge is the
   * sole version authority, so all three fields come from what the registry actually assigned.
   *
   * @param logicalUrn stable, version-free CORE URN of the artifact (reused across versions)
   * @param versionedUrn the concrete versioned CORE URN of this stored version
   * @param version the SemVer version segment of {@code versionedUrn}
   */
  public record ModelPin(String logicalUrn, String versionedUrn, String version) {

    /** The UUID segment of the pinned CORE URN, or null when the URN carries none. */
    public UUID id() {
      return UrnParser.idFromUrn(logicalUrn);
    }
  }

  /**
   * A document read back from the registry, split into the host's separate views: {@code content}
   * is the stored document without the {@value #X_UI_STYLES} keyword, {@code styles} is that
   * keyword's value (or {@code null} when the document carries none).
   */
  public record RegistryDocument(Map<String, Object> content, Map<String, Object> styles) {}

  /**
   * What a flow reaches, what of it the registry does not hold, and whether the depth bound stopped
   * the walk short of the whole flow.
   */
  public record ArtifactClosure(Set<String> artifacts, Set<String> unresolved, boolean truncated) {}

  /**
   * An artifact a Data structure model references that is not the Data structure's own, as {@link
   * ModelForge#foreignReferences} reports it.
   */
  public record ModelReference(String target, Kind kind, String mintedBy) {

    /** How the model refers to the target. */
    public enum Kind {
      LINKED,
      EMBEDDED_PINNED,
      EMBEDDED_FLOATING
    }
  }

  /**
   * Stores a model (with its styles merged in as {@value #X_UI_STYLES}) in the registry and returns
   * the version pin. Model Forge assigns the version.
   *
   * <ul>
   *   <li>With a {@code dataStructureId}, the model is imported under that UUID: as the
   *       DataStructure when it is a {@code $defs} library, otherwise as the root Element grouped
   *       by the DataStructure of the same UUID. The document's {@code $id} and its members' {@code
   *       $id}s are replaced; member Element URNs derive from the UUID.
   *   <li>Without one, the document's own {@code $id} decides: a {@code :datastructure:} URN folds
   *       the document into that DataStructure.
   *   <li>Except: a model stored before as an Element whose {@code $id} is no {@code
   *       :datastructure:} URN is stored as a new version of {@code existingLogicalUrn}. The
   *       Element versions the whole document, so a changed member always yields a new version.
   * </ul>
   *
   * <p>With a {@code dataStructureId}, every call adds a version, also for content equal to the
   * highest version's. Without one, unchanged content keeps the version it has.
   *
   * @param existingLogicalUrn the stored logical URN of a previous version, empty on first store
   * @param dataStructureId the id of the Data structure the model belongs to; null for a model that
   *     carries its own identity
   * @param name the data structure's display name, the model's title when it carries none
   * @param model the JSON Schema document to store; empty stores a Data structure version without
   *     members when {@code dataStructureId} is given
   * @param styles the host's UI styles, merged into the document as {@value #X_UI_STYLES}; null or
   *     empty means the stored document carries no styles
   * @param bump MAJOR for the next major above the highest version, MINOR for the next minor in the
   *     major of {@code bumpFromVersion}; ignored on first store, which is 1.0.0
   * @param bumpFromVersion the version whose major a MINOR counts in; null for the highest version
   * @return the pin (logical URN, versioned URN, version) the caller persists on the shell
   * @throws InvalidInputException if {@code dataStructureId} is given and the model's {@code $id}
   *     is a {@code :datastructure:} URN of another data structure
   */
  public ModelPin storeModel(
      Optional<String> existingLogicalUrn,
      UUID dataStructureId,
      String name,
      Map<String, Object> model,
      Map<String, Object> styles,
      VersionBump bump,
      String bumpFromVersion) {
    JsonNode content = mergeStyles(model, styles);
    if (dataStructureId != null) {
      requireNoForeignDataStructureId(content, dataStructureId);
    }
    boolean storedAsElement =
        existingLogicalUrn.map(this::artifactType).filter("element"::equals).isPresent();
    // A :datastructure: $id goes through the import: saveElementVersion would store an Element
    // under that URN.
    ArtifactId root =
        storedAsElement && !isDataStructureUrn(content.path("$id").asText(null))
            ? saveElementVersion(
                existingLogicalUrn.get(), content, bump, bumpFromVersion, dataStructureId != null)
            : importRoot(
                new ImportSchemaCommand(
                    withTitle(content, name),
                    toModelForgeBump(bump),
                    null,
                    false,
                    bumpFromVersion,
                    dataStructureId));
    return toPin(root);
  }

  /**
   * Replaces the stored content of one model version in place, with its styles merged in as {@value
   * #X_UI_STYLES}. The pin and with it the version name stay.
   *
   * <ul>
   *   <li>A model pinned as an Element is stored as that Element, the whole document in one.
   *   <li>A model pinned as a DataStructure is imported under {@code dataStructureId}; a changed
   *       member gets a new Element version, an unchanged one keeps the version it holds.
   * </ul>
   *
   * @param modelUrn the version's pinned model URN
   * @param dataStructureId the id of the Data structure the model belongs to
   * @param name the data structure's display name, the model's title when it carries none
   * @param model the JSON Schema document to store; empty removes every member of a Data structure
   *     version
   * @param styles the host's UI styles; null or empty means the stored document carries none
   * @throws ModelMissingException when the registry holds no such version
   * @throws InvalidInputException if the model's {@code $id} is a {@code :datastructure:} URN of
   *     another data structure, or any {@code :datastructure:} URN while the model is pinned as an
   *     Element
   * @throws de.civitascore.modelforge.contract.ValidationFailedException when a DataStructure is
   *     replaced by a document with a shape of its own instead of a {@code $defs} library
   */
  public void overwriteModel(
      String modelUrn,
      UUID dataStructureId,
      String name,
      Map<String, Object> model,
      Map<String, Object> styles) {
    JsonNode content = mergeStyles(model, styles);
    requireNoForeignDataStructureId(content, dataStructureId);
    ArtifactId pinned = requireExisting(modelUrn);
    if ("element".equals(artifactType(modelUrn))) {
      requireNoDataStructureId(content, dataStructureId);
      ArtifactWriteResult result =
          modelForge.overwriteVersion(
              new OverwriteVersionCommand(pinned, ArtifactKind.ELEMENT, content, null));
      logDependencies(result.artifactId(), result.dependencies());
    } else {
      importRoot(
          new ImportSchemaCommand(
              withTitle(content, name),
              toModelForgeBump(VersionBump.MINOR),
              null,
              false,
              null,
              dataStructureId,
              pinned.version()));
    }
  }

  /**
   * Copies one stored model version, with its styles and references, to a new version.
   *
   * @param versionedUrn the CORE URN pinned to the version to copy
   * @param bump MAJOR for the next major above the highest version, MINOR for the next minor in the
   *     major of {@code bumpFromVersion}
   * @param bumpFromVersion the version whose major a MINOR counts in; null for the source's
   * @return the pin of the copy
   * @throws ModelMissingException when the registry holds no such version
   */
  public ModelPin copyModelVersion(String versionedUrn, VersionBump bump, String bumpFromVersion) {
    ArtifactId source = requireExisting(versionedUrn);
    return toPin(
        modelForge
            .copyVersion(new CopyVersionCommand(source, toModelForgeBump(bump), bumpFromVersion))
            .artifactId());
  }

  /**
   * Copies one stored model version as version 1.0.0 of the model of a data structure that has no
   * model yet. Every Element the source's data structure minted and the version reaches is copied
   * under the new data structure; references to other models stay as they are.
   *
   * @param versionedUrn the CORE URN pinned to the version to copy
   * @param dataStructureId the id of the data structure the copy belongs to
   * @param title the title of the copy
   * @return the pin of the copy
   * @throws ModelMissingException when the registry holds no such version
   * @throws ModelReferenceNotAvailableException when the copy keeps a reference whose target the
   *     registry does not hold
   * @throws ValidationFailedException when the version cannot be copied for another reason, such as
   *     a reference to one of its own Elements at another version
   */
  public ModelPin copyModelVersionInto(String versionedUrn, UUID dataStructureId, String title) {
    ArtifactId source = requireExisting(versionedUrn);
    ImportResult copy;
    try {
      copy =
          modelForge.copyIntoDataStructure(
              new CopyIntoDataStructureCommand(source, dataStructureId, title));
    } catch (ValidationFailedException e) {
      List<Diagnostic> unresolved =
          e.diagnostics().stream()
              .filter(problem -> Diagnostic.UNRESOLVED_REFERENCE.equals(problem.code()))
              .toList();
      if (unresolved.isEmpty()) {
        throw e;
      }
      unresolved.forEach(problem ->
          log.warn(
              "Copy into data structure {} refused: {}",
              dataStructureId,
              Encode.forJava(problem.message())));
      throw new ModelReferenceNotAvailableException();
    }
    logDependencies(copy.rootArtifactId(), copy.dependencies());
    return toPin(copy.rootArtifactId());
  }

  private static void requireNoDataStructureId(JsonNode content, UUID dataStructureId) {
    if (isDataStructureUrn(content.path("$id").asText(null))) {
      throw new InvalidInputException(
          "model",
          dataStructureId,
          "This version stores its model as one element, so its $id cannot name a data"
              + " structure.");
    }
  }

  private static void requireNoForeignDataStructureId(JsonNode content, UUID dataStructureId) {
    String id = content.path("$id").asText(null);
    if (isDataStructureUrn(id) && !dataStructureId.equals(UrnParser.idFromUrn(id))) {
      throw new InvalidInputException(
          "model", dataStructureId, "The model's $id names another data structure.");
    }
  }

  private static boolean isDataStructureUrn(String urn) {
    return UrnParser.isUrn(urn) && "datastructure".equals(UrnParser.artifactTypeFromUrn(urn));
  }

  /**
   * Reads a model back as it was stored, split into content and styles. A PATCH starts from this
   * document: the bundled view adds embedded copies of the members, which would compare as a change
   * and be stored as one.
   *
   * @param urn logical (current version) or versioned (exact version) CORE URN
   * @return the split document, or empty when the artifact does not exist
   */
  public Optional<RegistryDocument> fetchStoredModel(String urn) {
    return modelForge.getArtifact(new ArtifactId(urn)).map(ArtifactView::content).map(this::split);
  }

  /**
   * Reads a model back through the registry's bundled schema view (dependencies embedded under
   * {@code $defs} — semantically the document the host used to persist inline). Styles are split
   * off the {@value #X_UI_STYLES} keyword.
   *
   * @param urn logical (current version) or versioned (exact version) CORE URN
   * @return the split document, or empty when the artifact does not exist
   */
  public Optional<RegistryDocument> fetchModel(String urn) {
    return modelForge
        .getBundledView(new SchemaViewQuery(new ArtifactId(urn)))
        .map(ArtifactView::content)
        .map(this::split);
  }

  /**
   * Reads a model as a fully inlined schema document (every CORE-URN {@code $ref} recursively
   * inlined) with the {@value #X_UI_STYLES} keyword stripped — the shape the dataset saga ships to
   * the config-adapter ({@code datasinks[].dataStructure}). Unknown {@code x-*} keywords such as
   * {@code x-core-primaryKey} survive verbatim.
   *
   * @param urn logical (current version) or versioned (exact version) CORE URN
   * @return the inlined schema document, or empty when the artifact does not exist
   */
  public Optional<Map<String, Object>> fetchInlinedModel(String urn) {
    return modelForge
        .getInlinedView(new SchemaViewQuery(new ArtifactId(urn)))
        .map(ArtifactView::content)
        .map(this::split)
        .map(RegistryDocument::content);
  }

  /**
   * Deletes the artifact (all versions) behind a logical URN. No-op semantics are Model Forge's.
   */
  public void deleteModel(String logicalUrn) {
    String grouping = groupingUrnOf(logicalUrn);
    modelForge.deleteArtifact(new ArtifactId(grouping), true, false);
    // A root Element outlives its grouping once the line it was imported with is deleted.
    if (!grouping.equals(logicalUrn)) {
      modelForge.deleteArtifact(new ArtifactId(logicalUrn), true, false);
    }
  }

  /**
   * Deletes the stored model of one Data structure version, the registry version its pin names, as
   * {@link ModelForge#deleteVersion} defines it.
   *
   * @param modelUrn the version's pinned model URN; null or blank is a no-op
   * @throws de.civitascore.modelforge.contract.ArtifactInUseException when anything still
   *     references the version
   */
  public void deleteModelVersion(String modelUrn) {
    if (modelUrn != null && !modelUrn.isBlank()) {
      modelForge.deleteVersion(new ArtifactId(modelUrn));
    }
  }

  /**
   * What stands in the way of {@link #deleteModelVersion}, named so a caller can go and remove it.
   * Empty when nothing does.
   *
   * @param modelUrn the version's pinned model URN; null or blank yields an empty list
   */
  public List<String> versionReferencesTo(String modelUrn) {
    if (modelUrn == null || modelUrn.isBlank()) {
      return List.of();
    }
    return modelForge.versionDeletionBlockers(new ArtifactId(modelUrn));
  }

  /**
   * Whether the registry still holds the artifact at any version.
   *
   * @param urn logical or versioned CORE URN
   */
  public boolean holds(String urn) {
    return !modelForge.existing(List.of(new ArtifactId(urn))).isEmpty();
  }

  /**
   * The DataStructure grouping a model is addressed by. A delete and the in-use answer both
   * describe the grouping with its member Elements; asking an Element alone would report its own
   * grouping as a reference.
   */
  private static String groupingUrnOf(String urn) {
    return "element".equals(UrnParser.artifactTypeFromUrn(urn))
        ? UrnParser.withArtifactType(urn, "datastructure")
        : urn;
  }

  /**
   * Refuses a model without the single root that publication needs, as {@link ModelForge#checkRoot}
   * defines it.
   *
   * @param modelUrn CORE URN of a stored Element or Data structure model
   * @throws ModelMissingException when the registry holds no such model
   * @throws ModelRootMissingException when no member of the model is its root
   * @throws ModelMemberUnreachableException when members are not reachable from the root
   */
  public void requireSingleRoot(String modelUrn) {
    ArtifactId model = requireExisting(modelUrn);
    switch (modelForge.checkRoot(model)) {
      case RootCheck.Rooted _ -> {}
      case RootCheck.NoRoot _ -> throw new ModelRootMissingException();
      case RootCheck.UnreachableMembers unreachable ->
          throw new ModelMemberUnreachableException(unreachable.memberNames());
    }
  }

  /**
   * The foreign references a model about to be stored adds to the version's stored model, as {@link
   * ModelForge#foreignReferences} defines them.
   *
   * @param dataStructureId the id of the Data structure the model belongs to
   * @param model the submitted model
   * @param styles the submitted styles, read like {@link #storeModel} stores them
   * @param storedModelUrn the version's stored model, or null when it has none yet
   */
  public List<ModelReference> addedForeignReferences(
      UUID dataStructureId,
      Map<String, Object> model,
      Map<String, Object> styles,
      String storedModelUrn) {
    ArtifactId stored =
        storedModelUrn == null || storedModelUrn.isBlank() ? null : new ArtifactId(storedModelUrn);
    return toModelReferences(
        modelForge.foreignReferences(
            new ForeignReferencesQuery(dataStructureId, mergeStyles(model, styles), stored)));
  }

  /**
   * Every foreign reference of a stored model, including those of the own Elements it reaches.
   *
   * @param dataStructureId the id of the Data structure the model belongs to
   * @param modelUrn CORE URN of the stored model
   * @throws ModelMissingException when the registry holds no such model
   */
  public List<ModelReference> foreignReferencesOf(UUID dataStructureId, String modelUrn) {
    return toModelReferences(
        modelForge.foreignReferences(
            new ForeignReferencesQuery(dataStructureId, null, requireExisting(modelUrn))));
  }

  /**
   * Whether a source node of the Pipeline reads a Data source with API calls but names none of
   * them, as {@link ModelForge#unnamedParts} defines it.
   *
   * @param modelUrn CORE URN of a stored Pipeline model
   * @throws ModelMissingException when the registry holds no such model
   */
  public boolean hasSourceNodeWithoutApiCall(String modelUrn) {
    List<Diagnostic> unnamed =
        modelForge.unnamedParts(requireExisting(modelUrn)).stream()
            .filter(problem -> problem.path() != null && problem.path().endsWith("/apiCallId"))
            .toList();
    unnamed.forEach(problem ->
        log.info("Pipeline {}: {}", Encode.forJava(modelUrn), Encode.forJava(problem.message())));
    return !unnamed.isEmpty();
  }

  private ArtifactId requireExisting(String modelUrn) {
    ArtifactId model = new ArtifactId(modelUrn);
    if (modelForge.existing(List.of(model)).isEmpty()) {
      throw new ModelMissingException();
    }
    return model;
  }

  private static List<ModelReference> toModelReferences(List<ForeignReference> references) {
    return references.stream()
        .map(reference ->
            new ModelReference(
                reference.target(),
                ModelReference.Kind.valueOf(reference.kind().name()),
                reference.mintedBy()))
        .toList();
  }

  /**
   * What stands in the way of deleting the model, named so a caller can go and remove it. Empty
   * when nothing does.
   *
   * @param modelUrn versioned or logical CORE URN of the model; null/blank yields an empty list
   */
  public List<String> referencesTo(String modelUrn) {
    if (modelUrn == null || modelUrn.isBlank()) {
      return List.of();
    }
    return modelForge.deletionBlockers(new ArtifactId(groupingUrnOf(modelUrn)));
  }

  /**
   * The logical (version-free) form of a CORE URN. Exposed so host services can normalize a URN
   * without importing Model Forge's {@code UrnParser} directly — Model Forge stays behind this
   * anti-corruption layer (enforced by {@code ModelForgeBoundaryTest}).
   *
   * @param urn a versioned, logical or {@code :latest} CORE URN
   * @return the logical URN (no trailing version)
   */
  public String logicalUrn(String urn) {
    return UrnParser.logicalUrn(urn);
  }

  /**
   * The version a CORE URN names.
   *
   * @return the version or {@code latest}, or null when the URN names none
   */
  public static String versionOf(String urn) {
    return UrnParser.versionFromUrn(urn);
  }

  /**
   * The CORE artifact-type segment of a URN, such as {@code "pipeline"} or {@code "element"}.
   *
   * @return the segment, or null when {@code urn} is not a CORE URN
   */
  public String artifactType(String urn) {
    return UrnParser.artifactTypeFromUrn(urn);
  }

  /**
   * The UUID of an Element or Data structure URN. The model of a Data structure carries the Data
   * structure's id there, so this is the id to look the structure up by.
   *
   * @param urn logical or versioned CORE URN
   * @return the UUID, or empty when {@code urn} is no CORE URN or names another artifact type
   */
  public Optional<UUID> modelIdOf(String urn) {
    String type = UrnParser.artifactTypeFromUrn(urn);
    return "element".equals(type) || "datastructure".equals(type)
        ? Optional.of(UrnParser.idFromUrn(urn))
        : Optional.empty();
  }

  public static UUID deriveId(String key) {
    return UrnParser.deriveId(key);
  }

  /**
   * The logical URNs a Data structure row may store as the model of an Element or Data structure:
   * the artifact itself, each Data structure grouping that contains it, and the root Element of
   * each such grouping.
   *
   * @param urn logical or versioned CORE URN of an Element or Data structure
   */
  public Set<String> hostModelUrnsOf(String urn) {
    String logical = logicalUrn(urn);
    Set<String> hosts = new LinkedHashSet<>(hostModelUrnsOfGrouping(logical));
    if ("element".equals(artifactType(logical))) {
      hosts.add(logical);
      modelForge.dependents(new DependencyQuery(new ArtifactId(urn))).nodes().stream()
          .map(node -> node.artifactId().value())
          .filter(u -> "datastructure".equals(UrnParser.artifactTypeFromUrn(u)))
          .forEach(grouping -> hosts.addAll(hostModelUrnsOfGrouping(logicalUrn(grouping))));
    }
    return hosts;
  }

  /**
   * An imported model's grouping takes its UUID from its root Element, which is what a Data
   * structure row stores for a model that is not a UML Data structure.
   */
  private static Set<String> hostModelUrnsOfGrouping(String logicalUrn) {
    if (!"datastructure".equals(UrnParser.artifactTypeFromUrn(logicalUrn))) {
      return Set.of();
    }
    return Set.of(logicalUrn, UrnParser.withArtifactType(logicalUrn, "element"));
  }

  /**
   * The pins of the artifacts of a given type that {@code urn} depends on, read from Model Forge's
   * dependency graph. This is the envelope-level way for host orchestration to learn, e.g., which
   * Mappings a pipeline references — <b>without ever parsing the pipeline's content</b> (the
   * dependency graph is part of the envelope; see the portal-backend integration contract). Empty
   * when {@code urn} is null/blank.
   *
   * @param urn the depending artifact's logical or versioned CORE URN
   * @param artifactType the CORE artifact-type segment to keep (e.g. {@code "mapping"})
   */
  public List<ModelPin> dependencyPinsOfType(String urn, String artifactType) {
    if (urn == null || urn.isBlank()) {
      return List.of();
    }
    return modelForge.dependencies(new DependencyQuery(new ArtifactId(urn))).nodes().stream()
        .map(node -> node.artifactId().value())
        .filter(u -> artifactType.equals(UrnParser.artifactTypeFromUrn(u)))
        .distinct()
        .map(u -> toPin(new ArtifactId(u)))
        .toList();
  }

  /**
   * The direct dependencies of {@code urn} in Model Forge's dependency graph, in graph order and
   * without duplicates. A pinned reference comes back exactly as the referencing artifact carries
   * it; a logical or {@code :latest} reference comes back resolved to the current version. The
   * result does not say whether the registry holds each target. Empty when {@code urn} is
   * null/blank.
   *
   * @param urn the depending artifact's logical or versioned CORE URN
   */
  public List<String> dependencyUrns(String urn) {
    if (urn == null || urn.isBlank()) {
      return List.of();
    }
    return modelForge.dependencies(new DependencyQuery(new ArtifactId(urn))).edges().stream()
        .map(edge -> edge.target().value())
        .distinct()
        .toList();
  }

  /**
   * A flow's participating closure: every artifact reachable from {@code urn} within {@code
   * maxDepth} reference hops, and which of them the registry no longer holds.
   *
   * <p>Unlike {@link #dependencyPinsOfType}, which reports direct edges of one type, this walks the
   * graph transitively. The walk is level-bounded and guards a cyclic graph with a visited set, so
   * a mutually referencing pair terminates rather than recursing. The entry artifact is not a
   * member of its own closure.
   *
   * <p>An unresolved reference — one whose target the registry no longer holds — is deliberately
   * kept as an edge, so it is reached by the walk and reported in {@code unresolved} rather than
   * silently missing. The registry answers that for the whole closure at once.
   *
   * @param urn the flow's entry artifact, logical or versioned; null or blank yields an empty
   *     closure
   * @param maxDepth how many hops to walk; zero or negative yields an empty closure
   */
  public ArtifactClosure closure(String urn, int maxDepth) {
    if (urn == null || urn.isBlank() || maxDepth <= 0) {
      return new ArtifactClosure(Set.of(), Set.of(), false);
    }
    DependencyClosureView view =
        modelForge.closure(new DependencyQuery(new ArtifactId(urn), maxDepth));
    return new ArtifactClosure(urns(view.closure()), urns(view.unresolved()), view.truncated());
  }

  private static Set<String> urns(List<ArtifactId> ids) {
    return ids.stream().map(ArtifactId::value).collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /**
   * Stores an opaque JSON payload (pipeline definition, sink/source configuration) as a registry
   * artifact of the given kind and returns the version pin (stage 4).
   *
   * <ul>
   *   <li>First store ({@code existingLogicalUrn} empty): {@code createArtifact} — Model Forge
   *       builds the URN from {@code id} and stamps it into the document's {@code id}.
   *   <li>Follow-up store ({@code existingLogicalUrn} present): {@code overwriteVersion} of the
   *       artifact's one version, {@code 1.0.0}, so every pin of it reads the new content.
   * </ul>
   *
   * @param kind the host payload kind, mapped onto the Model Forge artifact kind
   * @param existingLogicalUrn the stored logical URN of a previous version, empty on first store
   * @param id the id of the host entity the payload belongs to, the UUID of its URN; null mints one
   * @param name display name of the artifact on first store (must not be blank)
   * @param payload the payload document; null is stored as an empty object when styles exist
   * @param styles optional UI styles, merged into the document as {@value #X_UI_STYLES}
   * @return the pin (logical URN, versioned URN, version) the caller persists on the shell
   * @throws ModelMissingException when a follow-up store finds no version {@code 1.0.0}
   */
  public ModelPin storePayload(
      PayloadKind kind,
      Optional<String> existingLogicalUrn,
      UUID id,
      String name,
      Map<String, Object> payload,
      Map<String, Object> styles) {
    return storePayload(kind, existingLogicalUrn, id, name, payload, styles, null);
  }

  /**
   * As {@link #storePayload(PayloadKind, Optional, UUID, String, Map, Map)}, but additionally links
   * the stored artifact into a DataSet: {@code dataSet} is the CORE URN of the DataSet manifest to
   * add it to. Model Forge maintains the manifest (for a Pipeline it links the whole reference
   * closure too). {@code null} stores without DataSet membership.
   */
  public ModelPin storePayload(
      PayloadKind kind,
      Optional<String> existingLogicalUrn,
      UUID id,
      String name,
      Map<String, Object> payload,
      Map<String, Object> styles,
      String dataSet) {
    JsonNode content = mergeStyles(payload, styles);
    ArtifactKind artifactKind = toArtifactKind(kind);
    ArtifactId root =
        existingLogicalUrn
            .map(logicalUrn -> overwritePayload(logicalUrn, artifactKind, content, dataSet))
            .orElseGet(() -> {
              ArtifactWriteResult result =
                  modelForge.createArtifact(
                      new CreateArtifactCommand(artifactKind, name, content, dataSet, id));
              logDependencies(result.artifactId(), result.dependencies());
              return result.artifactId();
            });
    return toPin(root);
  }

  private ArtifactId overwritePayload(
      String logicalUrn, ArtifactKind kind, JsonNode content, String dataSet) {
    ArtifactId pinned = requireExisting(UrnParser.withVersion(logicalUrn, PAYLOAD_VERSION));
    ArtifactWriteResult result =
        modelForge.overwriteVersion(new OverwriteVersionCommand(pinned, kind, content, dataSet));
    logDependencies(result.artifactId(), result.dependencies());
    return result.artifactId();
  }

  /**
   * Creates an (initially empty) DataSet manifest artifact under the Data set's id and returns its
   * pin. Members are linked in later by storing them with this DataSet's URN (see the {@code
   * dataSet} parameter of {@link #storePayload}); Model Forge maintains the manifest and validates
   * it against {@code dataset.schema.json}.
   */
  public ModelPin createDataSetManifest(UUID dataSetId, String name, String staticName) {
    String safeName = name == null || name.isBlank() ? "dataset" : name;
    Map<String, Object> manifest = new LinkedHashMap<>();
    manifest.put("title", safeName);
    if (staticName != null && !staticName.isBlank()) {
      manifest.put(STATIC_NAME, staticName);
    }
    JsonNode content = mergeStyles(manifest, null);
    ArtifactWriteResult result =
        modelForge.createArtifact(
            new CreateArtifactCommand(ArtifactKind.DATA_SET, safeName, content, null, dataSetId));
    return toPin(result.artifactId());
  }

  /**
   * Writes the static name of a DataSet into its manifest when the manifest does not have this name
   * yet. It overwrites the one manifest version only on a change. A no-op when the DataSet has no
   * manifest.
   */
  public void ensureDataSetStaticName(String manifestLogicalUrn, String staticName) {
    if (manifestLogicalUrn == null
        || manifestLogicalUrn.isBlank()
        || staticName == null
        || staticName.isBlank()) {
      return;
    }
    modelForge
        .getArtifact(new ArtifactId(manifestLogicalUrn))
        .map(ArtifactView::content)
        .filter(content -> content instanceof ObjectNode)
        .filter(content -> !staticName.equals(content.path(STATIC_NAME).asText(null)))
        .ifPresent(content -> {
          ObjectNode updated = ((ObjectNode) content).deepCopy();
          updated.put(STATIC_NAME, staticName);
          overwritePayload(manifestLogicalUrn, ArtifactKind.DATA_SET, updated, null);
        });
  }

  /**
   * Deletes an artifact under the DataSet-aware deletion policy, taking the artifacts it owns with
   * it when {@code cascade} is set. A reference the registry still holds refuses the delete; there
   * is no way past that refusal here, because deleting past a reference leaves the artifact holding
   * it pointing at nothing and reports success.
   */
  public void deleteArtifact(String logicalUrn, boolean cascade) {
    if (logicalUrn != null && !logicalUrn.isBlank()) {
      modelForge.deleteArtifact(new ArtifactId(logicalUrn), cascade, false);
    }
  }

  /**
   * Reads an opaque payload back as its authored content, split into content and {@value
   * #X_UI_STYLES} styles.
   *
   * @param urn logical (current version) or versioned (exact version) CORE URN
   * @return the split document, or empty when the artifact does not exist
   */
  public Optional<RegistryDocument> fetchPayload(String urn) {
    return modelForge
        .getArtifact(new ArtifactId(urn))
        .map(ArtifactView::content)
        .map(this::splitPayload);
  }

  /**
   * As {@link #fetchPayload(String)} for many URNs, with one registry read. A URN that the registry
   * does not hold has no entry.
   *
   * @param urns logical or versioned CORE URNs; null entries are ignored
   * @return the split documents keyed by the given URNs
   */
  public Map<String, RegistryDocument> fetchPayloads(Collection<String> urns) {
    List<ArtifactId> ids =
        urns.stream().filter(Objects::nonNull).distinct().map(ArtifactId::new).toList();
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<String, RegistryDocument> documents = new LinkedHashMap<>();
    modelForge
        .getArtifacts(ids)
        .forEach((id, view) -> documents.put(id.value(), splitPayload(view.content())));
    return documents;
  }

  /**
   * Whether the given content+styles equal the document already pinned by {@code versionedUrn} (the
   * registry's self-description stamps are ignored). Callers use this to skip the registry write on
   * updates that do not change the stored document — otherwise every host-side metadata update
   * (description, name, …) would overwrite the artifact version.
   */
  public boolean isUnchanged(
      String versionedUrn, Map<String, Object> content, Map<String, Object> styles) {
    JsonNode merged = comparable(mergeStyles(content, styles));
    return modelForge
        .getArtifact(new ArtifactId(versionedUrn))
        .map(ArtifactView::content)
        .map(ModelRegistryGateway::comparable)
        .map(merged::equals)
        .orElse(false);
  }

  /**
   * As {@link #isUnchanged(String, Map, Map)}, against a document the caller has already read with
   * {@link #fetchPayload(String)}.
   */
  public boolean isUnchanged(
      RegistryDocument stored, Map<String, Object> content, Map<String, Object> styles) {
    return comparable(mergeStyles(stored.content(), stored.styles()))
        .equals(comparable(mergeStyles(content, styles)));
  }

  /**
   * Deletes the payload artifact (all versions) behind a logical URN. No-op semantics are Model
   * Forge's.
   */
  public void deletePayload(String logicalUrn) {
    modelForge.deleteArtifact(new ArtifactId(logicalUrn));
  }

  /** Removes a Dataset member edge before deleting its model artifact. */
  public void unlinkPayloadFromDataSet(String dataSetUrn, String logicalUrn) {
    if (dataSetUrn != null && logicalUrn != null) {
      modelForge.unlinkFromDataSet(new ArtifactId(dataSetUrn), new ArtifactId(logicalUrn));
    }
  }

  /**
   * Stores a document through the import path, which splits its members and builds the grouping
   * that references them. The root pin is returned, dependency edges are logged.
   */
  private ArtifactId importRoot(ImportSchemaCommand command) {
    ImportResult result = modelForge.importSchema(command);
    logDependencies(result.rootArtifactId(), result.dependencies());
    return result.rootArtifactId();
  }

  /** Stores a follow-up version of an existing artifact; dependency edges are logged. */
  private ArtifactId saveElementVersion(
      String logicalUrn,
      JsonNode content,
      VersionBump bump,
      String bumpFromVersion,
      boolean alwaysAddsVersion) {
    ArtifactWriteResult result =
        modelForge.saveArtifact(
            new SaveArtifactCommand(
                new ArtifactId(logicalUrn),
                ArtifactKind.ELEMENT,
                content,
                toModelForgeBump(bump),
                null,
                bumpFromVersion,
                alwaysAddsVersion));
    logDependencies(result.artifactId(), result.dependencies());
    return result.artifactId();
  }

  private static ModelPin toPin(ArtifactId root) {
    return new ModelPin(root.logicalUrn(), root.value(), root.version());
  }

  /**
   * Dependency lists returned by registry writes (rel name -> target URNs), logged at debug for
   * diagnosis. Deliberately not mirrored into host tables: Model Forge answers dependency questions
   * itself, and a copy here would be a second record of the same edges to keep in step.
   */
  private static void logDependencies(
      ArtifactId artifactId, Map<String, List<ArtifactId>> dependencies) {
    if (log.isDebugEnabled() && dependencies != null && !dependencies.isEmpty()) {
      log.debug(
          "Registry write {} produced dependency edges: {}",
          artifactId.value(),
          dependencies.entrySet().stream()
              .map(e -> e.getKey() + "=" + e.getValue().stream().map(ArtifactId::value).toList())
              .toList());
    }
  }

  /** Maps the host payload kind onto the Model Forge artifact kind. */
  private static ArtifactKind toArtifactKind(PayloadKind kind) {
    return switch (kind) {
      case PIPELINE -> ArtifactKind.PIPELINE;
      case DATA_SOURCE -> ArtifactKind.DATA_SOURCE;
      case DATA_SINK -> ArtifactKind.DATA_SINK;
      case MAPPING -> ArtifactKind.MAPPING;
      case DASHBOARD -> ArtifactKind.DASHBOARD;
    };
  }

  /**
   * Maps the host change class onto the Model Forge one. A missing class defaults to the minor, the
   * narrower of the two.
   */
  private static de.civitascore.modelforge.contract.VersionBump toModelForgeBump(VersionBump bump) {
    return switch (bump == null ? VersionBump.MINOR : bump) {
      case MAJOR -> de.civitascore.modelforge.contract.VersionBump.MAJOR;
      case MINOR -> de.civitascore.modelforge.contract.VersionBump.MINOR;
    };
  }

  /**
   * Builds the stored document: the content map plus the styles merged in under {@value
   * #X_UI_STYLES}. A null content becomes an empty object; null/empty styles leave the keyword out.
   */
  private JsonNode mergeStyles(Map<String, Object> content, Map<String, Object> styles) {
    ObjectNode document = objectMapper.valueToTree(content == null ? Map.of() : content);
    document.remove(X_UI_STYLES); // the keyword is gateway-owned; never trust inbound copies
    if (styles != null && !styles.isEmpty()) {
      document.set(X_UI_STYLES, objectMapper.valueToTree(styles));
    }
    return document;
  }

  /** Splits a stored document into content and the {@value #X_UI_STYLES} styles map. */
  @SuppressWarnings("unchecked")
  private RegistryDocument split(JsonNode document) {
    Map<String, Object> content =
        new LinkedHashMap<>(objectMapper.convertValue(document, Map.class));
    Object styles = content.remove(X_UI_STYLES);
    return new RegistryDocument(content, styles instanceof Map<?, ?> map ? (Map) map : null);
  }

  /**
   * {@link #split(JsonNode)} variant for opaque payloads: the registry's self-description stamps
   * ({@code $schema}, {@code id}) are registry metadata, not authored content — they are stripped
   * so payloads round-trip verbatim through the host API. Content that is empty after stripping is
   * served as null (a payload that was stored for its styles only).
   */
  private RegistryDocument splitPayload(JsonNode document) {
    RegistryDocument doc = split(document);
    Map<String, Object> content = doc.content();
    content.remove("$schema");
    content.remove("id");
    return new RegistryDocument(content.isEmpty() ? null : content, doc.styles());
  }

  /** A copy of the document without the registry's identity/self-description stamps. */
  private static JsonNode comparable(JsonNode document) {
    ObjectNode copy = (ObjectNode) document.deepCopy();
    copy.remove("$schema");
    copy.remove("id");
    copy.remove("$id");
    return copy;
  }

  /** Backfills the schema {@code title} from the data structure name, its registry display name. */
  private static JsonNode withTitle(JsonNode content, String name) {
    if (content instanceof ObjectNode object
        && name != null
        && !name.isBlank()
        && !object.has("title")) {
      object.put("title", name);
    }
    return content;
  }
}
