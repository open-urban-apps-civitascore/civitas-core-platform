package de.civitascore.portal.service.validation;

import de.civitascore.portal.configuration.PipelineClosureValidationProperties;
import de.civitascore.portal.model.embedded.DataSourceStatus;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.embedded.ScopeType;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.security.ScopeAccessAuthorizer;
import de.civitascore.portal.service.GoverningVersionLookup;
import de.civitascore.portal.util.PipelineClosureValidationException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.owasp.encoder.Encode;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * Refuses to let a Data Set be released while an artifact its flows depend on cannot carry a
 * release. Provisioning configures NiFi, FROST, PostGIS, GeoServer and APISIX, so an artifact that
 * proves unusable afterwards has to be undone through saga compensation.
 *
 * <p>A Pipeline with a stored model participates; one without contributes no flow. Its Data sources
 * are the ones referenced on the Pipeline itself, and the registry walk starts at its model and
 * follows the recorded references. Pipeline content is never parsed, and a Dataset member that no
 * flow reaches does not block it.
 *
 * <p>A Data sink that no participating Pipeline writes into is walked from its configuration as
 * well, because the release provisions the storage of every active Data sink. The others are
 * reached through their Pipeline, where the Data source exemption applies.
 *
 * <p>Every Data source of a participating Pipeline must be AVAILABLE. Every registry artifact must
 * resolve. An artifact with a Data structure version row must also be released, and readable unless
 * a Data source of the flow names it. The row, not the URN's kind, gives it a lifecycle and a
 * Scope. An artifact without a row is held to resolvability alone. Elements are reusable, so
 * inheriting a lifecycle would block a shared element on an unrelated draft.
 *
 * <p>Findings are collected across every Pipeline and Data sink and reported together.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PipelineClosureValidator {

  private final ModelRegistryGateway modelRegistryGateway;
  private final GoverningVersionLookup governingVersions;
  private final ScopeAccessAuthorizer scopeAccessAuthorizer;
  private final PipelineClosureValidationProperties properties;

  /**
   * Validates the artifacts that every one of the Data Set's flows and Data sinks reach.
   *
   * @param pipelines the Data Set's pipelines; one with no stored model yet contributes no flow
   * @param dataSinks the Data Set's sinks whose storage the release provisions; one with no stored
   *     configuration, or one that a participating Pipeline writes into, is not walked on its own
   * @throws PipelineClosureValidationException naming every pipeline and sink that blocks, so one
   *     attempt reports them all
   */
  public void validate(Collection<Pipeline> pipelines, Collection<DataSink> dataSinks) {
    // Keep one verdict per structure for the whole call. Several versions and flows can reach the
    // same structure, and each decision otherwise reads the caller's Assignments again.
    Map<UUID, Boolean> structureReadability = new HashMap<>();
    List<UUID> offendingPipelines = new ArrayList<>();
    for (Pipeline pipeline : pipelines) {
      if (isBlank(pipeline.getModelUrn())) {
        continue;
      }
      boolean dataSourcesBlock = dataSourcesBlock(pipeline);
      boolean closureBlocks =
          closureBlocks(
              "pipeline " + pipeline.getId(),
              pipeline.getModelUrn(),
              dataSourceStructures(pipeline),
              structureReadability);
      if (dataSourcesBlock || closureBlocks) {
        offendingPipelines.add(pipeline.getId());
      }
    }
    List<UUID> offendingDataSinks = new ArrayList<>();
    for (DataSink dataSink : dataSinks) {
      if (!isBlank(dataSink.getConfigurationUrn())
          && dataSink.getPipelines().stream().allMatch(pipeline -> isBlank(pipeline.getModelUrn()))
          && closureBlocks(
              "data sink " + dataSink.getId(),
              dataSink.getConfigurationUrn(),
              Set.of(),
              structureReadability)) {
        offendingDataSinks.add(dataSink.getId());
      }
    }
    if (!offendingPipelines.isEmpty() || !offendingDataSinks.isEmpty()) {
      throw new PipelineClosureValidationException(offendingPipelines, offendingDataSinks);
    }
  }

  private static boolean isBlank(String urn) {
    return urn == null || urn.isBlank();
  }

  /**
   * Whether what the registry walk from {@code rootUrn} reaches blocks a release. The reply names
   * only the root; the log gives detail.
   *
   * @param root what the log names as having reached an artifact
   * @param dataSourceStructures the Data structure versions the root's Data sources name
   */
  private boolean closureBlocks(
      String root,
      String rootUrn,
      Set<String> dataSourceStructures,
      Map<UUID, Boolean> structureReadability) {
    ModelRegistryGateway.ArtifactClosure closure =
        modelRegistryGateway.closure(rootUrn, properties.maxDepth());

    boolean blocks = false;
    if (closure.truncated()) {
      // Passing here would report "nothing found" for a walk nobody took to its end.
      log.warn(
          "Closure validation: {} reaches beyond the configured depth of {}",
          root,
          properties.maxDepth());
      blocks = true;
    }
    for (String urn : closure.unresolved()) {
      log.warn(
          "Closure validation: unresolved reference to {} reached by {}",
          Encode.forJava(urn),
          root);
      blocks = true;
    }
    List<String> resolved =
        closure.artifacts().stream().filter(urn -> !closure.unresolved().contains(urn)).toList();
    if (resolved.isEmpty()) {
      return blocks;
    }
    Map<String, List<DataStructureVersion>> governed = governingVersions.governingAll(resolved);
    for (String urn : resolved) {
      List<DataStructureVersion> records = governed.get(urn);
      if (records == null) {
        continue;
      }
      boolean urnBlocks =
          dataSourceStructures.contains(urn)
              ? unreleased(root, urn, records)
              : governedBlocks(root, urn, records, structureReadability);
      if (urnBlocks) {
        blocks = true;
      }
    }
    return blocks;
  }

  /**
   * Whether a Data source of this flow blocks a release. No permission on the Data source is
   * required: saving the Pipeline authorized the reference through the Use relationship, and the
   * reply discloses nothing about the Data source.
   */
  private boolean dataSourcesBlock(Pipeline pipeline) {
    boolean blocks = false;
    for (DataSource dataSource : pipeline.getDataSources()) {
      if (dataSource.getDataSourceStatus() != DataSourceStatus.AVAILABLE) {
        log.info(
            "Closure validation: data source {} reached by pipeline {} is still a draft",
            dataSource.getId(),
            pipeline.getId());
        blocks = true;
      }
    }
    return blocks;
  }

  /**
   * The Data structure versions that the Data sources of this flow name, for the Data source and
   * for each of its API calls. The caller needs no permission to read them: they chose the Data
   * source, not the Data structure it delivers.
   */
  private Set<String> dataSourceStructures(Pipeline pipeline) {
    Set<String> structures = new HashSet<>();
    for (DataSource dataSource : pipeline.getDataSources()) {
      DataStructureVersion version = dataSource.getDataStructureVersion();
      if (version != null && version.getModelUrn() != null) {
        structures.add(version.getModelUrn());
      }
      structures.addAll(modelRegistryGateway.dependencyUrns(dataSource.getConfigurationUrn()));
    }
    return structures;
  }

  /**
   * Holds one governed artifact to what a released flow needs of it. Readability is judged first:
   * reporting a draft state to a caller who may not read the artifact would confirm it exists.
   */
  private boolean governedBlocks(
      String root, String urn, List<DataStructureVersion> records, Map<UUID, Boolean> readability) {
    List<DataStructureVersion> readable =
        records.stream().filter(version -> isReadable(version, readability)).toList();
    if (readable.isEmpty()) {
      log.warn(
          "Closure validation: caller may not read any data structure holding {} reached by {}",
          Encode.forJava(urn),
          root);
      return true;
    }
    return unreleased(root, urn, readable);
  }

  /** Several records can pin the same artifact, so one released record is enough. */
  private static boolean unreleased(String root, String urn, List<DataStructureVersion> records) {
    if (records.stream().noneMatch(PipelineClosureValidator::isReleased)) {
      log.info("Closure validation: {} reached by {} is still a draft", Encode.forJava(urn), root);
      return true;
    }
    return false;
  }

  /**
   * Whether the caller may read the structure carrying this version. Decided here because OPA never
   * sees a structure two hops away, and the scope header it emits is typed to the route's own
   * scope.
   */
  private boolean isReadable(DataStructureVersion version, Map<UUID, Boolean> readability) {
    return readability.computeIfAbsent(
        version.getDataStructure().getId(), structureId -> decideReadable(version));
  }

  private boolean decideReadable(DataStructureVersion version) {
    try {
      scopeAccessAuthorizer.authorizeReferences(
          ScopeType.DATASTRUCTURE, Set.of(version.getDataStructure().getId()));
      return true;
    } catch (AccessDeniedException denied) {
      return false;
    }
  }

  private static boolean isReleased(DataStructureVersion version) {
    return version.getDataStructureVersionStatus() == DataStructureVersionStatus.AVAILABLE;
  }
}
