package de.civitascore.portal.service;

import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.DataSourceStatus;
import de.civitascore.portal.model.embedded.UseCaseArtifactType;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.DataSink;
import de.civitascore.portal.model.entity.DataSinkEntityType;
import de.civitascore.portal.model.entity.DataSinkTable;
import de.civitascore.portal.model.entity.DataSource;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.Layer;
import de.civitascore.portal.model.entity.NamedApi;
import de.civitascore.portal.model.entity.Pipeline;
import de.civitascore.portal.model.entity.Style;
import de.civitascore.portal.model.entity.UseCaseArtifact;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.repository.DataSinkEntityTypeRepository;
import de.civitascore.portal.repository.DataSinkRepository;
import de.civitascore.portal.repository.DataSinkTableRepository;
import de.civitascore.portal.repository.DataSourceRepository;
import de.civitascore.portal.repository.LayerRepository;
import de.civitascore.portal.repository.PipelineRepository;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.SagaInFlightException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Decides, before an uninstall changes anything, whether the artifacts of a use case can be
 * removed.
 *
 * <p>The services of the artifacts make the same decisions when they delete. The uninstall checks
 * first, and the check only reads: a refused uninstall changes nothing, and the message says what
 * blocks it.
 *
 * <p>The uninstall removes only what the install created. The lines of the use case record it, and
 * all checks compare with the lines in the same way ({@link Journal}). A Dataset goes with all that
 * it contains, and a Data structure goes with all its versions. So a Pipeline, Mapping, Data sink,
 * table, entity type, named API, style, layer or dashboard in a Dataset, and a version of a Data
 * structure, that the install did not create, stop the uninstall. A change to an artifact that the
 * install created does not stop it.
 *
 * <p>An assignment does not stop the uninstall, also when a user added it after the install. The
 * assignments of a Dataset, a Data source and a Data structure go with it, as at each other
 * deletion.
 *
 * <p>An artifact is in use when something that the use case did not create references it. The
 * references between the artifacts of the use case do not count, because the uninstall removes both
 * ends.
 *
 * <p>The uninstall releases nothing and unreleases nothing, as the install releases nothing. Each
 * status transition has its own endpoint and its own permission. So a released Dataset or a
 * released Data source stops the uninstall, and the message says which step the caller must do
 * first.
 */
@Component
@RequiredArgsConstructor
public class UninstallGuard {

  private static final String USE_CASE = "UseCase";
  private static final String DATA_SET = "DataSet";
  private static final String DATA_SOURCE = "DataSource";
  private static final String DATA_STRUCTURE = "DataStructure";

  private final DataSetService dataSetService;
  private final DataSourceService dataSourceService;
  private final DataStructureService dataStructureService;
  private final MappingService mappingService;
  private final PipelineRepository pipelineRepository;
  private final DataSourceRepository dataSourceRepository;
  private final DataSinkRepository dataSinkRepository;
  private final DataSinkTableRepository dataSinkTableRepository;
  private final DataSinkEntityTypeRepository dataSinkEntityTypeRepository;
  private final LayerRepository layerRepository;
  private final DashboardRepository dashboardRepository;
  private final ModelRegistryGateway modelRegistryGateway;

  /**
   * What the use case created, as its lines record it. All checks ask this record: an artifact with
   * a row in the portal by the shell id of a line, a version of a Data structure by the version id
   * of a line, an artifact in the registry by the URN of a line.
   */
  private record Journal(List<UseCaseArtifact> lines) {

    /** Whether a line of the type records the shell id. */
    boolean records(UseCaseArtifactType type, UUID shellId) {
      return ofType(type).anyMatch(line -> shellId.equals(line.getShellId()));
    }

    /** Whether a line of the type records the logical URN. */
    boolean records(UseCaseArtifactType type, String logicalUrn) {
      return ofType(type).anyMatch(line -> logicalUrn.equals(line.getUrn()));
    }

    /** Whether a line of a Data structure records the version. */
    boolean recordsVersion(UUID versionId) {
      return ofType(UseCaseArtifactType.DATA_STRUCTURE)
          .anyMatch(line -> versionId.equals(line.getVersionId()));
    }

    /** Whether a line of any type records the logical URN. */
    boolean recordsUrn(String logicalUrn) {
      return lines.stream().anyMatch(line -> logicalUrn.equals(line.getUrn()));
    }

    Set<UUID> shellIds(UseCaseArtifactType type) {
      return ofType(type)
          .map(UseCaseArtifact::getShellId)
          .filter(Objects::nonNull)
          .collect(Collectors.toSet());
    }

    private Stream<UseCaseArtifact> ofType(UseCaseArtifactType type) {
      return lines.stream().filter(line -> line.getArtifactType() == type);
    }
  }

  /**
   * Refuses the uninstall if an artifact of the use case cannot be removed. An artifact that no
   * longer exists is not checked.
   *
   * @param useCaseId the id of the use case
   * @param lines the lines of the use case
   * @throws SagaInFlightException if an operation on a Dataset of the use case is in progress
   * @throws ResourceInUseException if a Dataset of the use case is released, has infrastructure on
   *     the platform or contains something that the use case did not create, if a Data structure of
   *     the use case has a version that the use case did not create, if a Data source of the use
   *     case is released, or if something that the use case did not create uses one of its
   *     artifacts
   */
  public void requireRemovable(UUID useCaseId, List<UseCaseArtifact> lines) {
    Journal journal = new Journal(lines);

    List<DataSet> dataSets =
        existing(journal.shellIds(UseCaseArtifactType.DATA_SET), dataSetService::findById);
    // A Dataset with infrastructure needs other steps first, so its message comes first.
    dataSets.forEach(dataSet -> requireNoInfrastructure(dataSet, useCaseId));
    dataSets.forEach(dataSet -> requireOnlyCreatedMembers(dataSet, journal));
    existing(journal.shellIds(UseCaseArtifactType.DATA_SOURCE), dataSourceService::findById)
        .forEach(dataSource -> requireRemovable(dataSource, journal));
    List<DataStructure> dataStructures =
        existing(
            journal.shellIds(UseCaseArtifactType.DATA_STRUCTURE), dataStructureService::findById);
    dataStructures.forEach(dataStructure -> requireOnlyCreatedVersions(dataStructure, journal));
    dataStructures.forEach(dataStructure -> requireNotUsedElsewhere(dataStructure, journal));
  }

  /**
   * A Dataset can be removed in the same transaction only while it has no infrastructure. A
   * released Dataset serves data, and the removal of infrastructure is an operation of its own that
   * completes later. The caller does these steps through the Dataset endpoints, so the uninstall
   * refuses and says which.
   */
  private static void requireNoInfrastructure(DataSet dataSet, UUID useCaseId) {
    if (dataSet.getPendingSagaType() != null) {
      throw new SagaInFlightException(
          dataSet.getId(),
          dataSet.getPendingSagaType(),
          "Cannot uninstall while an operation on Dataset '%s' is in progress: %s"
              .formatted(dataSet.getName(), dataSet.getPendingSagaType()));
    }
    if (dataSet.getDataSetStatus() == DataSetStatus.AVAILABLE) {
      throw new ResourceInUseException(
          USE_CASE,
          useCaseId,
          ("Cannot uninstall because Dataset '%s' is released. Unrelease the Dataset and delete"
                  + " it. Then uninstall again.")
              .formatted(dataSet.getName()));
    }
    if (dataSet.isProvisioned()) {
      throw new ResourceInUseException(
          USE_CASE,
          useCaseId,
          ("Cannot uninstall because Dataset '%s' has infrastructure on the platform. Delete the"
                  + " Dataset. Then uninstall again.")
              .formatted(dataSet.getName()));
    }
  }

  /**
   * The removal of a Dataset removes all that it contains. A user can add a Pipeline, a Mapping, a
   * Data sink, a table, an entity type, a named API, a style, a layer or a dashboard to an
   * installed Dataset, and the uninstall must not remove it. The message names the kinds, and the
   * log has the ids.
   */
  private void requireOnlyCreatedMembers(DataSet dataSet, Journal journal) {
    UUID id = dataSet.getId();
    Map<String, List<String>> notCreated = new LinkedHashMap<>();
    notCreated.put(
        "Pipeline",
        notRecorded(
            dataSet.getPipelines(), Pipeline::getId, UseCaseArtifactType.PIPELINE, journal));
    notCreated.put(
        "Mapping",
        mappingService.list(id).stream()
            .filter(mapping -> !journal.records(UseCaseArtifactType.MAPPING, mapping.logicalUrn()))
            .map(mapping -> mapping.mappingId().toString())
            .toList());
    List<DataSink> sinks = dataSinkRepository.findByDataSetId(id);
    notCreated.put(
        "Data sink", notRecorded(sinks, DataSink::getId, UseCaseArtifactType.DATA_SINK, journal));
    // The parts of a Data sink that a user created go with that Data sink.
    List<UUID> createdSinks =
        sinks.stream()
            .map(DataSink::getId)
            .filter(sinkId -> journal.records(UseCaseArtifactType.DATA_SINK, sinkId))
            .toList();
    notCreated.put(
        "table",
        notRecorded(
            createdSinks.stream()
                .flatMap(sinkId -> dataSinkTableRepository.findByDataSinkId(sinkId).stream())
                .toList(),
            DataSinkTable::getId,
            UseCaseArtifactType.DATA_SINK_TABLE,
            journal));
    notCreated.put(
        "entity type",
        // An install creates no entity type, so each one is the work of a user.
        createdSinks.stream()
            .flatMap(sinkId -> dataSinkEntityTypeRepository.findByDataSinkId(sinkId).stream())
            .map(DataSinkEntityType::getId)
            .map(UUID::toString)
            .toList());
    notCreated.put(
        "named API",
        notRecorded(
            dataSet.getNamedApis(), NamedApi::getId, UseCaseArtifactType.NAMED_API, journal));
    notCreated.put(
        "style",
        notRecorded(dataSet.getStyles(), Style::getId, UseCaseArtifactType.STYLE, journal));
    notCreated.put(
        "layer",
        // Not dataSet.getLayers(): the uninstall deletes the Data sinks before the Dataset, and
        // their layers go with them. A loaded collection on the Dataset would undo that deletion.
        notRecorded(
            layerRepository.findByDataSetId(id), Layer::getId, UseCaseArtifactType.LAYER, journal));
    notCreated.put(
        "dashboard",
        // An install creates no dashboard, so each one is the work of a user.
        dashboardRepository.findByDataSetId(id).stream()
            .map(Dashboard::getId)
            .map(UUID::toString)
            .toList());
    notCreated.values().removeIf(List::isEmpty);
    if (notCreated.isEmpty()) {
      return;
    }
    throw new ResourceInUseException(
        DATA_SET,
        id,
        ("Cannot uninstall because Dataset '%s' contains artifacts that the use case did not"
                + " create: %s. Delete them. Then uninstall again.")
            .formatted(dataSet.getName(), String.join(", ", notCreated.keySet())),
        notCreated.entrySet().stream()
            .flatMap(
                kind -> kind.getValue().stream().map(memberId -> kind.getKey() + " " + memberId))
            .toList());
  }

  /** The ids of the members that no line of the type records. */
  private static <T> List<String> notRecorded(
      Collection<T> members, Function<T, UUID> idOf, UseCaseArtifactType type, Journal journal) {
    return members.stream()
        .map(idOf)
        .filter(memberId -> !journal.records(type, memberId))
        .map(UUID::toString)
        .toList();
  }

  /**
   * The removal of a Data structure removes all its versions. A user can add a version to an
   * installed Data structure, and the uninstall must not remove it. A version keeps its id when a
   * user changes its model, so a changed version of the install still counts as created. The URN
   * does not show who created a version: after a user deletes the installed version, the next new
   * version can get its number and its URN.
   */
  private static void requireOnlyCreatedVersions(DataStructure dataStructure, Journal journal) {
    List<String> notCreated =
        dataStructure.getDataStructureVersions().stream()
            .map(DataStructureVersion::getId)
            .filter(versionId -> !journal.recordsVersion(versionId))
            .map(UUID::toString)
            .toList();
    if (!notCreated.isEmpty()) {
      throw new ResourceInUseException(
          DATA_STRUCTURE,
          dataStructure.getId(),
          ("Cannot uninstall because Data structure '%s' has a version that the use case did not"
                  + " create. Delete the version. Then uninstall again.")
              .formatted(dataStructure.getName()),
          notCreated);
    }
  }

  /**
   * The platform deletes only a Data source that is not released. A Pipeline of a Dataset that the
   * use case did not create must not use it.
   */
  private void requireRemovable(DataSource dataSource, Journal journal) {
    if (dataSource.getDataSourceStatus() == DataSourceStatus.AVAILABLE) {
      throw new ResourceInUseException(
          DATA_SOURCE,
          dataSource.getId(),
          ("Cannot uninstall because Data source '%s' is released. Unrelease the Data source."
                  + " Then uninstall again.")
              .formatted(dataSource.getName()));
    }
    List<String> pipelines =
        pipelineRepository.findByDataSourcesId(dataSource.getId()).stream()
            .filter(pipeline ->
                !journal.records(UseCaseArtifactType.DATA_SET, pipeline.getDataSet().getId()))
            .map(pipeline -> pipeline.getId().toString())
            .toList();
    if (!pipelines.isEmpty()) {
      throw new ResourceInUseException(
          DATA_SOURCE,
          dataSource.getId(),
          ("Cannot uninstall because Data source '%s' is used by a Pipeline that the use case"
                  + " did not create.")
              .formatted(dataSource.getName()),
          pipelines);
    }
  }

  /**
   * A Data source pins a version by a column of the portal, which the registry does not see. The
   * registry knows all other references.
   */
  private void requireNotUsedElsewhere(DataStructure dataStructure, Journal journal) {
    Set<DataStructureVersion> versions = dataStructure.getDataStructureVersions();
    if (versions.isEmpty()) {
      return;
    }
    Set<UUID> versionIds =
        versions.stream().map(DataStructureVersion::getId).collect(Collectors.toSet());
    List<String> dataSources =
        Stream.of(DataSourceStatus.values())
            .map(status ->
                dataSourceRepository.findIdsByDataStructureVersionIdInAndStatus(versionIds, status))
            .flatMap(Collection::stream)
            .filter(id -> !journal.records(UseCaseArtifactType.DATA_SOURCE, id))
            .map(UUID::toString)
            .toList();
    if (!dataSources.isEmpty()) {
      throw new ResourceInUseException(
          DATA_STRUCTURE,
          dataStructure.getId(),
          ("Cannot uninstall because Data structure '%s' is used by a Data source that the"
                  + " use case did not create.")
              .formatted(dataStructure.getName()),
          dataSources);
    }

    List<String> referrers =
        versions.stream()
            .map(DataStructureVersion::getModelUrn)
            .map(modelRegistryGateway::referencesTo)
            .flatMap(Collection::stream)
            .distinct()
            .filter(referrer -> !isCreated(referrer, journal))
            .toList();
    if (!referrers.isEmpty()) {
      throw new ResourceInUseException(
          DATA_STRUCTURE,
          dataStructure.getId(),
          ("Cannot uninstall because Data structure '%s' is used by an artifact that the"
                  + " use case did not create.")
              .formatted(dataStructure.getName()),
          referrers);
    }
  }

  /**
   * Whether the use case created the artifact behind a URN. A reference can come from an Element,
   * and the record names the Data structure that contains it.
   */
  private boolean isCreated(String urn, Journal journal) {
    return journal.recordsUrn(modelRegistryGateway.logicalUrn(urn))
        || modelRegistryGateway.hostModelUrnsOf(urn).stream().anyMatch(journal::recordsUrn);
  }

  private static <T> List<T> existing(Set<UUID> ids, Function<UUID, Optional<T>> finder) {
    return ids.stream().map(finder).flatMap(Optional::stream).toList();
  }
}
