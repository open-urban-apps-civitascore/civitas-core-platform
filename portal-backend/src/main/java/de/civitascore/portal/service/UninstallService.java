package de.civitascore.portal.service;

import de.civitascore.portal.model.embedded.UseCaseArtifactType;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.model.entity.UseCase;
import de.civitascore.portal.model.entity.UseCaseArtifact;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.UseCaseRepository;
import de.civitascore.portal.util.ResourceInUseException;
import de.civitascore.portal.util.ResourceNotFoundException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.owasp.encoder.Encode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes what the install of a use case created and keeps the record of the use case.
 *
 * <p>The uninstall first makes sure that each artifact can be removed ({@link UninstallGuard}), and
 * it changes nothing if one cannot. Then it removes the artifacts in the reverse order of the
 * install: first the Dataset, then the Data sources, then the Data structures. A Data structure
 * goes before the ones that it references. Each removal goes through the service of its artifact,
 * so the rules of the platform apply. All changes are in one transaction.
 *
 * <p>The uninstall removes only what the install created. A Dataset goes with all that it contains:
 * its Pipelines, Mappings, Data sinks with their tables, named APIs, styles, layers and dashboards.
 * A Data structure goes with all its versions. So the guard refuses the uninstall when a Dataset
 * contains something, or a Data structure has a version, that the install did not create. The Data
 * pool stays, because the install did not create it.
 *
 * <p>An artifact that no longer exists is skipped, because a user can delete it by hand. Thus a
 * caller that removes the Dataset first, for example to remove its infrastructure, can then
 * uninstall.
 *
 * <p>The uninstall reads the use case with a row lock. A second uninstall of the same use case
 * waits until the first one commits, and then changes nothing.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UninstallService {

  private final UseCaseRepository useCaseRepository;
  private final DataSetService dataSetService;
  private final DataSourceService dataSourceService;
  private final DataStructureService dataStructureService;
  private final UninstallGuard uninstallGuard;
  private final ModelRegistryGateway modelRegistryGateway;

  /**
   * Removes the artifacts of a use case and records the time of the uninstall. A use case that is
   * already uninstalled stays as it is.
   *
   * @param id the id of the use case
   * @throws ResourceNotFoundException if the use case does not exist
   * @throws ResourceInUseException if a Dataset of the use case is released, has infrastructure on
   *     the platform or contains something that the use case did not create, if a Data structure of
   *     the use case has a version that the use case did not create, if a Data source of the use
   *     case is released, or if something that the use case did not create uses one of its
   *     artifacts
   * @throws de.civitascore.portal.util.SagaInFlightException if an operation on a Dataset of the
   *     use case is in progress
   */
  @Transactional
  public void uninstall(UUID id) {
    uninstall(
        useCaseRepository
            .findLockedById(id)
            .orElseThrow(() -> new ResourceNotFoundException("UseCase", id.toString())));
  }

  private void uninstall(UseCase useCase) {
    if (useCase.isUninstalled()) {
      return;
    }
    List<UseCaseArtifact> lines = useCase.getArtifacts();
    uninstallGuard.requireRemovable(useCase.getId(), lines);

    Map<Boolean, List<UseCaseArtifact>> byIsStructure =
        lines.reversed().stream()
            .collect(
                Collectors.partitioningBy(
                    line -> line.getArtifactType() == UseCaseArtifactType.DATA_STRUCTURE));
    byIsStructure.get(false).forEach(this::remove);
    referrersFirst(byIsStructure.get(true)).forEach(this::remove);

    useCase.setUninstalledAt(LocalDateTime.now());
    useCaseRepository.save(useCase);
    log.info(
        "Uninstalled use case {} of package {}",
        useCase.getId(),
        Encode.forJava(useCase.getPackageId()));
  }

  /**
   * Returns the lines of the Data structures, each one before the ones that it references. The
   * platform refuses to remove a Data structure while another one references it. The reverse order
   * of the install is not enough, because a user can add a reference after the install. Data
   * structures that reference each other keep their order, and their service refuses the first one.
   */
  private List<UseCaseArtifact> referrersFirst(List<UseCaseArtifact> structures) {
    Map<UUID, Set<UUID>> referrers = new HashMap<>();
    structures.forEach(
        structure -> referrers.put(structure.getShellId(), referrersOf(structure, structures)));
    List<UseCaseArtifact> remaining = new ArrayList<>(structures);
    List<UseCaseArtifact> ordered = new ArrayList<>();
    while (!remaining.isEmpty()) {
      UseCaseArtifact next =
          remaining.stream()
              .filter(structure ->
                  remaining.stream()
                      .map(UseCaseArtifact::getShellId)
                      .noneMatch(referrers.get(structure.getShellId())::contains))
              .findFirst()
              .orElseGet(remaining::getFirst);
      remaining.remove(next);
      ordered.add(next);
    }
    return ordered;
  }

  /**
   * Returns the ids of the other Data structures of the use case that reference a version of this
   * one. The registry can name an Element of the referrer, so the check asks for the Data
   * structures that contain it.
   */
  private Set<UUID> referrersOf(UseCaseArtifact structure, List<UseCaseArtifact> structures) {
    Set<String> referrers =
        dataStructureService.findById(structure.getShellId()).stream()
            .flatMap(found -> found.getDataStructureVersions().stream())
            .map(DataStructureVersion::getModelUrn)
            .flatMap(version -> modelRegistryGateway.referencesTo(version).stream())
            .flatMap(referrer -> modelRegistryGateway.hostModelUrnsOf(referrer).stream())
            .collect(Collectors.toSet());
    return structures.stream()
        .filter(other -> other != structure && referrers.contains(other.getUrn()))
        .map(UseCaseArtifact::getShellId)
        .collect(Collectors.toSet());
  }

  /**
   * Removes the artifact of one line. The Dataset removes its Mappings, Data sinks with their
   * tables, Pipelines, named APIs, styles and layers, so their lines need no step of their own. The
   * guard refused the known cases before the first removal, so a refusal here is not usual. It
   * names the artifact, because the message of the service does not, and a package can have more
   * than one artifact of a kind.
   */
  private void remove(UseCaseArtifact line) {
    try {
      switch (line.getArtifactType()) {
        case DATA_SET ->
            removeIfExists(line, dataSetService::existsById, dataSetService::deleteById);
        case DATA_SOURCE ->
            removeIfExists(line, dataSourceService::existsById, dataSourceService::deleteById);
        case DATA_STRUCTURE ->
            removeIfExists(
                line, dataStructureService::existsById, dataStructureService::deleteById);
        case NAMED_API, MAPPING, DATA_SINK, DATA_SINK_TABLE, PIPELINE, STYLE, LAYER -> {
          // The Dataset removes them.
        }
      }
    } catch (ResourceInUseException e) {
      throw new ResourceInUseException(
          e.getResourceType(),
          e.getResourceId(),
          "Cannot uninstall because '%s' is in use. %s".formatted(line.getName(), e.getMessage()),
          e.getBlockedBy());
    }
  }

  private static void removeIfExists(
      UseCaseArtifact line, Predicate<UUID> exists, Consumer<UUID> delete) {
    if (!exists.test(line.getShellId())) {
      log.info(
          "Uninstall skips {} {}, because it no longer exists",
          line.getArtifactType(),
          line.getShellId());
      return;
    }
    delete.accept(line.getShellId());
  }
}
