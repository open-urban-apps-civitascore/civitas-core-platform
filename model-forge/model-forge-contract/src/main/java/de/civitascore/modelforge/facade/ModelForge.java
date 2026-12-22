package de.civitascore.modelforge.facade;

import de.civitascore.modelforge.contract.ArtifactId;
import de.civitascore.modelforge.contract.ArtifactKind;
import de.civitascore.modelforge.contract.ArtifactSearchQuery;
import de.civitascore.modelforge.contract.ArtifactSummary;
import de.civitascore.modelforge.contract.ArtifactView;
import de.civitascore.modelforge.contract.ArtifactWriteResult;
import de.civitascore.modelforge.contract.CopyIntoDataStructureCommand;
import de.civitascore.modelforge.contract.CopyVersionCommand;
import de.civitascore.modelforge.contract.CreateArtifactCommand;
import de.civitascore.modelforge.contract.DependencyClosureView;
import de.civitascore.modelforge.contract.DependencyGraphView;
import de.civitascore.modelforge.contract.DependencyQuery;
import de.civitascore.modelforge.contract.Diagnostic;
import de.civitascore.modelforge.contract.ForeignReference;
import de.civitascore.modelforge.contract.ForeignReferencesQuery;
import de.civitascore.modelforge.contract.ImportResult;
import de.civitascore.modelforge.contract.ImportSchemaCommand;
import de.civitascore.modelforge.contract.ImportSmartDataModelCommand;
import de.civitascore.modelforge.contract.ImportXRepositoryCommand;
import de.civitascore.modelforge.contract.RootCheck;
import de.civitascore.modelforge.contract.SaveArtifactCommand;
import de.civitascore.modelforge.contract.SchemaViewQuery;
import de.civitascore.modelforge.contract.ValidateInstanceCommand;
import de.civitascore.modelforge.contract.ValidateSchemaCommand;
import de.civitascore.modelforge.contract.ValidationFailedException;
import de.civitascore.modelforge.contract.NonConformingArtifact;
import de.civitascore.modelforge.contract.OverwriteVersionCommand;
import de.civitascore.modelforge.contract.ValidationResult;
import de.civitascore.modelforge.contract.XRepositoryHit;
import de.civitascore.modelforge.contract.XRepositorySearchQuery;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Public Java entry point for embedded Model Forge usage.
 *
 * <p>Methods are grouped below as: import, read, validate, dependency graph, search, write,
 * delete. The API is uniform in its argument and return shapes:
 * <ul>
 *   <li><b>Arguments</b> — every operation takes a single argument: either the {@link ArtifactId}
 *       identity value object (for the identity-only operations {@link #getArtifact} and
 *       {@link #deleteArtifact}), or a dedicated {@code Command}/{@code Query} record. No operation
 *       takes a raw {@code JsonNode} or a loose primitive; adding a parameter therefore means adding
 *       a field to the record, never changing a signature (see {@link SchemaViewQuery#maxDepth()}
 *       and {@link DependencyQuery#maxDepth()}, both added that way).
 *   <li><b>Returns</b> — reads return a typed view ({@link ArtifactView}), never a raw
 *       {@code JsonNode}; writes return a typed result ({@link ImportResult} /
 *       {@link ArtifactWriteResult}); an absent single result is an {@link Optional}.
 * </ul>
 */
public interface ModelForge {

    // ── Import ───────────────────────────────────────────────────────────────

    /**
     * Imports one JSON Schema document. The returned {@link ImportResult#rootArtifactId()} is a
     * <em>versioned</em> URN pinning the concrete version the registry assigned — store it to
     * reference exactly this version later (Model Forge owns version assignment; see
     * {@link ImportResult}).
     *
     * <p>The import stores the Elements (splitting {@code $defs}) and their automatic
     * DataStructure grouping. Composition into a DataSet is the caller's concern: link the members
     * through {@link #linkToDataSet}, which overwrites the manifest's current version.
     *
     * @throws ValidationFailedException when the document fails schema validation or has an
     *     unresolved {@code x-core-ref} foreign key
     */
    ImportResult importSchema(ImportSchemaCommand command);

    /**
     * Imports a JSON Schema from the public Smart Data Models catalogue.
     *
     * @throws ValidationFailedException when the fetched document fails schema validation or has
     *     an unresolved {@code x-core-ref} foreign key
     */
    ImportResult importFromSmartDataModels(ImportSmartDataModelCommand command);

    /**
     * Downloads and imports one artifact from the XRepository (xOEV) catalog — either converted
     * to JSON Schema Elements, or stored as a raw XSD artifact (see
     * {@link ImportXRepositoryCommand#importAsXsd()}). When converting, every type the XSD
     * declares is imported atomically as one document, so {@link ImportResult#importedArtifactIds()}
     * lists all of them — the same single-document convention as {@link #importSchema}.
     *
     * @throws ValidationFailedException when the (converted or raw) document fails schema
     *     validation or has an unresolved {@code x-core-ref} foreign key
     */
    ImportResult importFromXRepository(ImportXRepositoryCommand command);

    // ── Read ─────────────────────────────────────────────────────────────────

    /**
     * Reads an artifact's authored content. Accepts both a logical (version-free) URN — reads the
     * current version — and a versioned URN — reads exactly that version. See {@link ArtifactId}.
     */
    Optional<ArtifactView> getArtifact(ArtifactId artifactId);

    /**
     * Reads the authored content of many artifacts: one call in place of a {@link #getArtifact} per
     * id. The rule per id is exactly {@code getArtifact(id)}. The result is keyed by the caller's
     * own ids, verbatim; an id the registry does not hold has no entry. Null ids are ignored and an
     * empty input yields an empty result.
     *
     * <p>This default calls {@link #getArtifact} per id; an implementation that can read in one
     * registry query overrides it.
     */
    default Map<ArtifactId, ArtifactView> getArtifacts(Collection<ArtifactId> artifactIds) {
        Map<ArtifactId, ArtifactView> views = new LinkedHashMap<>();
        if (artifactIds != null) {
            for (ArtifactId artifactId : artifactIds) {
                if (artifactId != null && !views.containsKey(artifactId)) {
                    getArtifact(artifactId).ifPresent(view -> views.put(artifactId, view));
                }
            }
        }
        return views;
    }

    /**
     * Bundled view: dependencies embedded under {@code $defs}. The query's {@link ArtifactId}
     * may be logical (current version) or versioned (that exact version).
     */
    Optional<ArtifactView> getBundledView(SchemaViewQuery query);

    /**
     * Inlined view: same artifact as {@link #getBundledView(SchemaViewQuery)}, but with every
     * CORE-URN {@code $ref} recursively inlined instead of embedded under {@code $defs}. See
     * {@code ViewService} for when to prefer one over the other.
     */
    Optional<ArtifactView> getInlinedView(SchemaViewQuery query);

    /**
     * Of the given ids, the subset the registry holds — one call in place of a {@link #getArtifact}
     * per id, and without reading any content.
     *
     * <p>A <em>versioned</em> id is held only when that concrete version exists; a logical or
     * {@code :latest} id is held when the artifact exists at any version. Returned ids are the
     * caller's own, verbatim, so the missing subset is a plain set difference. An empty input yields
     * an empty result.
     *
     * <p>Takes a collection rather than a Command record, as {@link #orphans(ArtifactKind)} takes a
     * bare kind: the question carries no parameters beyond the ids themselves.
     */
    Set<ArtifactId> existing(Collection<ArtifactId> artifactIds);

    // ── Validate ─────────────────────────────────────────────────────────────

    ValidationResult validateSchema(ValidateSchemaCommand command);

    ValidationResult validateInstance(ValidateInstanceCommand command);

    /**
     * Whether the model has the single root that publication needs. An Element is its own root. A
     * DataStructure has one when its top-level {@code $ref} names one of its own {@code $defs}
     * members and every other member is reachable from that root through {@code $ref}, directly or
     * through other members. A member that references the root back does not break the rule.
     *
     * <p>Writes accept a DataStructure that fails this check, so that modelling is not interrupted.
     * A caller whose step needs a root, such as publication, asks here.
     *
     * @throws IllegalArgumentException when the registry holds no such artifact, or it is neither an
     *     Element nor a DataStructure
     */
    RootCheck checkRoot(ArtifactId artifactId);

    /**
     * The nodes of a Pipeline that reference an artifact with parts but name none of its parts, such as a source node of
     * a DataSource with API calls that names no API call.
     *
     * <p>Writes accept such a Pipeline, so that modelling is not interrupted, and removing a part detaches the nodes
     * that named it. A caller whose step needs every part named, such as staging, asks here.
     *
     * @return one diagnostic per such node, with the JSON pointer of its missing field; empty when there is none
     * @throws IllegalArgumentException when the registry holds no such Pipeline
     */
    List<Diagnostic> unnamedParts(ArtifactId pipeline);

    /**
     * The artifacts a DataStructure model references that are not its own, each with the
     * DataStructure that minted it. A reference is a CORE-URN {@code $ref} at any depth or a
     * concrete {@code x-core-ref}; own is what the DataStructure minted.
     *
     * <p>Asked of a document before either store path, or of a stored version with the own
     * Elements it reaches. Answered from the stored references, not the in-memory graph; whether a
     * reference is allowed is the caller's decision.
     *
     * @throws IllegalArgumentException when only a stored version is asked about and the registry
     *     does not hold it
     */
    List<ForeignReference> foreignReferences(ForeignReferencesQuery query);

    // ── Dependency graph ─────────────────────────────────────────────────────

    DependencyGraphView dependencies(DependencyQuery query);

    /** Reverse of {@link #dependencies}: artifacts that reference this one. */
    DependencyGraphView dependents(DependencyQuery query);

    /** Mappings that use this artifact as their source, as {@code maps-to} edges. */
    DependencyGraphView mapsTo(DependencyQuery query);

    /** Mappings that use this artifact as their target, as {@code mapped-from} edges. */
    DependencyGraphView mappedFrom(DependencyQuery query);

    /**
     * The transitive dependency closure of one artifact together with the part of it that does not
     * resolve — "is everything this model participates in actually there", answered in one call
     * rather than an existence probe per member.
     *
     * <p>The query's {@link DependencyQuery#maxDepth()} is <b>required</b>: the bound belongs to the
     * caller, which knows how much traversal it is willing to spend. A depth of zero or less yields
     * an empty closure.
     *
     * <p>See {@link DependencyClosureView} for the members' URN form and the root's exclusion.
     * Traversal terminates on a cyclic graph.
     *
     * @throws IllegalArgumentException when the query carries no {@code maxDepth}
     */
    DependencyClosureView closure(DependencyQuery query);

    // ── Search ───────────────────────────────────────────────────────────────

    /** Searches the local artifact registry. */
    List<ArtifactSummary> search(ArtifactSearchQuery query);

    /** Searches the external XRepository (xOEV) catalog; import a hit via {@link #importFromXRepository}. */
    List<XRepositoryHit> searchXRepository(XRepositorySearchQuery query);

    // ── Write ────────────────────────────────────────────────────────────────

    /**
     * Creates a <em>new</em> Mapping, Pipeline, DataSource, DataSink, DataSet or DataStructure.
     * Model Forge builds the URN from the command's UUID (or a minted one), stamps it into the
     * document's {@code id}, records the display name beside it when the document has no title of
     * its own and returns the <em>versioned</em> pin plus the artifact's outgoing
     * {@link ArtifactWriteResult#dependencies() dependency lists}.
     * Store the returned id and pass it to {@link #overwriteVersion(OverwriteVersionCommand)} to
     * change the content under the same version, or to {@link #saveArtifact(SaveArtifactCommand)}
     * to add a version. Elements are created via {@link #importSchema(ImportSchemaCommand)}
     * instead.
     *
     * @throws IllegalArgumentException when {@code command.kind()} is {@code ELEMENT}
     * @throws ValidationFailedException when the content fails schema validation or has an
     *     unresolved {@code x-core-ref} foreign key
     */
    ArtifactWriteResult createArtifact(CreateArtifactCommand command);

    /**
     * Stores a new version of an artifact and returns the <em>versioned</em> pin the registry
     * assigned plus the version's outgoing {@link ArtifactWriteResult#dependencies() dependency
     * lists}. The version segment of the command's {@code artifactId} is not authoritative —
     * Model Forge assigns the SemVer version from the command's {@code versionBump} — so the
     * returned pin, not the input, is what a caller stores.
     *
     * @throws ValidationFailedException when the content fails schema validation or has an
     *     unresolved {@code x-core-ref} foreign key
     */
    ArtifactWriteResult saveArtifact(SaveArtifactCommand command);

    /**
     * Replaces the content of a stored version and the References it holds, and returns the same
     * pin with the version's outgoing {@link ArtifactWriteResult#dependencies() dependency lists}.
     * No number is assigned, and References to the version stay, so every pin of it reads the new
     * content afterwards. Stamping, validation and DataSet linking are those of
     * {@link #saveArtifact}. Content identical to the stored content writes nothing. The
     * dependency graph that {@link #dependencies} and {@link #closure} read takes the new
     * References over once the surrounding transaction commits.
     *
     * @throws IllegalArgumentException when the registry does not hold the version, when its stored
     *     format differs, when the content is an XSD document, or when the version is a Data
     *     Structure's, which {@link #importSchema} overwrites together with its member Elements
     * @throws ValidationFailedException when the content fails schema validation or has an
     *     unresolved {@code x-core-ref} foreign key
     */
    ArtifactWriteResult overwriteVersion(OverwriteVersionCommand command);

    /**
     * Copies one version of an artifact to a new version, with its content, every stored format and
     * its References unchanged, and makes the copy current when it is the highest version. A
     * Versioned URN names the source version; a logical URN or {@code :latest} copies the current
     * one. The new version is built from the stored rows, so a caller never reads content out and
     * writes it back — a round trip that would drop the References the content does not spell out.
     *
     * <p>A MAJOR copy is numbered at the next major above the highest version the artifact holds,
     * whichever version is the source: copying 1.0.0 while 1.1.0 and 2.0.0 exist gives 3.0.0 with
     * the content of 1.0.0. A MINOR copy is numbered at the next minor above the highest version in
     * the major of {@link CopyVersionCommand#bumpFromVersion()}, by default the source's: the same
     * copy as a MINOR gives 1.2.0, and 2.0.0 stays current.
     *
     * <p>This <em>always</em> mints a version, also when the content is byte-identical to a stored
     * one. Carrying unchanged content forward is the whole point.
     *
     * <p>When the grouping version with the same number as the source Element holds that Element as
     * a member, the grouping version is copied together with it, atomically and to the same new
     * version, which then counts above the highest version of either artifact. The grouping copy
     * becomes the grouping's current version; its References to the source Element point to the
     * copied Element, all other References stay unchanged. Otherwise the Element is copied on its
     * own, also when a grouping version with another number holds it.
     *
     * @throws IllegalArgumentException when the artifact is unknown, holds no version to copy, or
     *     does not hold the requested version
     * @throws ValidationFailedException when a MINOR copy counts in a major that holds no version,
     *     or names an Element copied together with its grouping
     * @throws de.civitascore.modelforge.contract.RegistryConflictException when a version the copy
     *     needs exists already; nothing is written
     */
    ArtifactWriteResult copyVersion(CopyVersionCommand command);

    /**
     * Copies one version of a DataStructure as version {@code 1.0.0} of the new DataStructure with
     * the command's {@code dataStructureId}, whose {@code title} is the command's title. The source
     * does not change.
     *
     * <p>An Element is own when the source minted it: its UUID derives from the source's UUID and a
     * {@code $defs} key of any source version. The copy holds every own Element the version lists,
     * and every own Element reached from one of them through {@code $ref} or
     * {@code x-core-ref.type}, at any depth. Each becomes exactly one new Element at version
     * {@code 1.0.0}, with the content of its source version, whose UUID derives from the new UUID
     * and the key the new DataStructure lists it under: the first key in document order that lists
     * it in the source version, or, when the version does not list it, the key it was minted under,
     * as an added {@code $defs} entry. Every entry that listed it, aliases included, names the copy.
     * Every {@code $ref} and {@code x-core-ref.type} naming an own Element, the root {@code $ref}
     * included, keeps its form: a logical URN names the copy logically, the source version names the
     * copy at {@code 1.0.0}. Every other member stays a reference to the same versioned URN, and every
     * other {@code $ref} must resolve in its authored form before anything is written.
     * {@code x-ui-styles} and the {@code $defs} keys are kept.
     *
     * <p>A source stored as one root Element counts the Elements of its grouping as own. A root that
     * holds a {@code $defs} library is copied as that library: its inline members become new
     * Elements of the copy, without their {@code $id}. A root with a shape of its own is copied as
     * a member that the root {@code $ref} names, listed under its title, or under {@code Root}
     * without one, with a numeric suffix when the source holds a member under that key; its
     * {@code x-ui-styles} move to the new DataStructure.
     *
     * <p>Takes the write lock of the source, then that of the new DataStructure, and holds both
     * until the surrounding transaction ends. Joins a surrounding transaction; the dependency graph
     * takes the copy over once it commits.
     *
     * @return the Versioned URN of the new DataStructure as root, and every copied Element
     * @throws IllegalArgumentException when the registry does not hold the source version or an own
     *     Element version at the moment the copy reads it, or already holds the new DataStructure
     * @throws ValidationFailedException when the source references an own Element at
     *     another version, at {@code latest}, at two versions, or under a key the copy cannot keep,
     *     or the copy fails import validation. A reference whose target the registry does not hold
     *     carries the code {@link Diagnostic#UNRESOLVED_REFERENCE}
     */
    ImportResult copyIntoDataStructure(CopyIntoDataStructureCommand command);

    // ── Delete ───────────────────────────────────────────────────────────────

    /**
     * Deletes the artifact (all versions) behind a logical URN. Equivalent to
     * {@link #deleteArtifact(ArtifactId, boolean) deleteArtifact(artifactId, false)}.
     *
     * @throws de.civitascore.modelforge.contract.ArtifactInUseException when any other artifact
     *     still references this one — the model stays intact; remove or update the listed dependents
     *     first. The policy is the one defined on
     *     {@link #deleteArtifact(ArtifactId, boolean, boolean)}: every reference type blocks
     *     unconditionally (a grouping protects its member too) except DataSet membership, which is
     *     count-based; self-references never block.
     */
    default void deleteArtifact(ArtifactId artifactId) {
        deleteArtifact(artifactId, false, false);
    }

    default void deleteArtifact(ArtifactId artifactId, boolean cascade) {
        deleteArtifact(artifactId, cascade, false);
    }

    /**
     * Deletes the artifact (all versions) behind a logical URN under the DataSet-aware deletion
     * policy (see the deletion-policy concept), optionally cascading into its members.
     *
     * <p>Non-DataSet references block unconditionally (referential integrity). DataSet membership is
     * count-based: 0 → delete; 1 → delete and auto-unlink from that DataSet's manifest; ≥2 → blocked
     * (remove from the other DataSets first). A DataStructure's memberships are not counted.
     *
     * <p>With {@code cascade}, the artifacts the target <em>owns</em> go too — a grouping's
     * Elements of every version, a pipeline's Mapping, a DataSet's pipelines and mappings — each
     * only while nothing else holds it, under the same two rules. Ownership is read off the reference, so what a
     * DataSet merely groups (its data structures, sources and sinks) stays. {@code force} overrides
     * both blocks and unlinks from every DataSet; it may dangle references, so administrative
     * repair only.
     *
     * @throws de.civitascore.modelforge.contract.ArtifactInUseException when a non-DataSet artifact
     *     still references the target, or it is a member of ≥2 DataSets (never for a DataStructure),
     *     and {@code force} is false.
     */
    void deleteArtifact(ArtifactId artifactId, boolean cascade, boolean force);

    /**
     * What stands in the way of deleting the artifact, without attempting the delete. Asked of the
     * whole set a cascade removes, so a grouping does not report the Elements it owns. Empty when
     * nothing stands in the way.
     *
     * <p>Memberships count for the named artifact only, from the second onwards, and never for a
     * DataStructure. Neither does a reference from an Element that another version of the same
     * DataStructure contains.
     *
     * <p>A versioned URN asks about that version alone; a logical URN about the artifact as a whole,
     * which is the question a delete asks. Answered from the stored references, not the in-memory
     * graph.
     */
    List<String> deletionBlockers(ArtifactId artifactId);

    /**
     * Deletes the one version a pinned id names. Other versions stay. The current version moves to
     * the highest version left. A member version that only the deleted version holds goes with it,
     * and so does a member left with no version; one another version still holds stays. An
     * Element's version also takes the versions of its own grouping, the Data Structure of the same
     * UUID, that hold it. When it is the artifact's only version, the artifact goes as
     * {@link #deleteArtifact(ArtifactId, boolean, boolean)} deletes it with cascade and without
     * force.
     *
     * <p>A deleted major's number is assigned again when no higher version remains, a deleted
     * minor's when no higher version remains in its major. An artifact stored again after the whole
     * artifact is gone starts at 1.0.0; an import that names an explicit version is stored with it
     * as given. A no-op when the registry holds no such artifact or version.
     *
     * @throws IllegalArgumentException when the id is logical or {@code :latest}
     * @throws de.civitascore.modelforge.contract.ArtifactInUseException when
     *     {@link #versionDeletionBlockers} names anything; nothing is deleted then
     */
    void deleteVersion(ArtifactId pinnedVersion);

    /**
     * What stands in the way of {@link #deleteVersion}: whatever references any version the
     * delete removes. A referrer counts with its current version and with every version that can
     * still be in use: any version of an Element or Data Structure, and a version a reference pins.
     * A reference that names no version holds every version and so blocks. A referrer the same
     * delete removes does not count. An unpinned reference from an Element of any version of the
     * same Data Structure does not block while another version of its target survives; explicit
     * pins from surviving versions do. Data Set memberships do not count. Empty when nothing stands
     * in the way or the registry holds no such version.
     *
     * @throws IllegalArgumentException when the id is logical or {@code :latest}
     */
    List<String> versionDeletionBlockers(ArtifactId pinnedVersion);

    // ── DataSet membership ─────────────────────────────────────────────────────

    /**
     * Artifacts of the given kind that belong to no DataSet (no {@code dataset-ref} in-edge) — the
     * generic "orphans by type" query (e.g. all Mappings / Pipelines / DataSources in no DataSet), so
     * they can be reviewed, assigned, or cleaned up.
     */
    List<ArtifactSummary> orphans(ArtifactKind kind);

    /**
     * Stored Elements whose schema does not conform to JSON Schema 2020-12 — the ones written before
     * the write paths enforced conformance, which a re-save would now refuse.
     *
     * <p>Reads of these artifacts keep working; this is the inventory to review before treating the
     * registry as uniformly conforming. An empty list means every stored Element conforms.
     */
    List<NonConformingArtifact> nonConformingElements();

    /**
     * Explicitly adds a reusable artifact to a DataSet's manifest (a {@code dataset-ref} member),
     * independent of any Pipeline that uses it. Idempotent; no-op if already a member.
     */
    void linkToDataSet(ArtifactId dataSet, ArtifactId member);

    /** Explicitly removes an artifact from a DataSet's manifest. Idempotent. */
    void unlinkFromDataSet(ArtifactId dataSet, ArtifactId member);
}
