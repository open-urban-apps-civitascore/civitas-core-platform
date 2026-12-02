package de.civitascore.portal.service;

import de.civitascore.portal.mapper.DashboardMapper;
import de.civitascore.portal.mapper.DtoMapper;
import de.civitascore.portal.messaging.saga.DataSetSagaPublisher;
import de.civitascore.portal.model.embedded.DashboardFilterExpansion;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.input.DashboardInputDTO;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.BaseRepository;
import de.civitascore.portal.repository.DashboardRepository;
import de.civitascore.portal.repository.DataSetRepository;
import de.civitascore.portal.util.ResourceNotFoundException;
import de.civitascore.portal.util.SagaInFlightException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Manages the dashboards of a dataset. Every change overwrites the dashboard model in Model Forge
 * (one version, like all payload artifacts) and, for an AVAILABLE dataset, starts a dataset update
 * saga that brings the change to the dashboard service. Changes are rejected while a saga for the
 * dataset is in flight.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardService extends BaseService<Dashboard, DashboardInputDTO> {

  private final DashboardRepository dashboardRepository;
  private final DashboardMapper dashboardMapper;
  private final DataSetRepository dataSetRepository;
  private final DataSetSagaPublisher sagaPublisher;
  private final ModelRegistryGateway modelRegistryGateway;
  private final DashboardModelStore dashboardModelStore;

  @Override
  protected BaseRepository<Dashboard, UUID> getRepository() {
    return dashboardRepository;
  }

  @Override
  protected DtoMapper<DashboardInputDTO, ?, Dashboard> getMapper() {
    return dashboardMapper;
  }

  @Override
  protected String getEntityName() {
    return Dashboard.class.getSimpleName();
  }

  /**
   * Guards the dataset-nested routes: a dashboard reached under a foreign {dataSetId} must read as
   * absent, not as someone else's resource.
   */
  public Dashboard findByIdAndDataSetOrThrow(UUID id, UUID dataSetId) {
    Dashboard dashboard = findByIdOrThrow(id);
    if (dashboard.getDataSet() == null || !dataSetId.equals(dashboard.getDataSet().getId())) {
      throw new ResourceNotFoundException(getEntityName(), id);
    }
    return dashboard;
  }

  @Override
  protected Dashboard postConvertToEntity(Dashboard entity, DashboardInputDTO input) {
    DataSet dataSet =
        Optional.ofNullable(input.getDataSetId())
            .flatMap(dataSetRepository::findById)
            .orElseThrow(() ->
                new ResourceNotFoundException(DataSet.class.getSimpleName(), input.getDataSetId()));
    entity.setDataSet(dataSet);
    // active is a sync status owned by the engine-sync flow, not a delete marker (CRUD delete
    // removes the row). Seed it only on creation so updates can't reset what the sync flow set.
    if (entity.getId() == null) {
      entity.setActive(true);
    }
    // MapStruct calls the Lombok builder setter with null for this option, which replaces the
    // builder default. Restore the domain default before the model is stored.
    if (entity.getFilterExpansion() == null) {
      entity.setFilterExpansion(DashboardFilterExpansion.DEFAULT);
    }
    return super.postConvertToEntity(entity, input);
  }

  /**
   * Locks the dataset row before the dashboard row is inserted. The insert takes a key-share lock
   * on the dataset through the foreign key. If the row lock came after the insert, two concurrent
   * creates on the same dataset would each hold the key-share lock and wait for the other one.
   */
  @Override
  protected DashboardInputDTO preProcessCreateInput(DashboardInputDTO input) {
    if (input.getDataSetId() != null) {
      String pending = dataSetRepository.lockAndReadPendingSagaType(input.getDataSetId());
      if (pending != null) {
        throw sagaInFlight(input.getDataSetId(), PendingSagaType.valueOf(pending));
      }
    }
    return super.preProcessCreateInput(input);
  }

  @Override
  protected DashboardInputDTO preProcessUpdateInput(
      DashboardInputDTO input, Dashboard existingEntity) {
    if (input.getDataSetId() != null
        && existingEntity.getDataSet() != null
        && !input.getDataSetId().equals(existingEntity.getDataSet().getId())) {
      throw new ResourceNotFoundException(getEntityName(), existingEntity.getId());
    }
    guardNoSagaInFlight(existingEntity.getDataSet());
    return super.preProcessUpdateInput(input, existingEntity);
  }

  /**
   * Dashboards are freely editable on an AVAILABLE dataset (unlike named APIs), but every change
   * has to reach the engine: create/update fire a {@code DATASET_DASHBOARD_SYNC} saga so the new
   * dashboard set rides along to the config-adapter (see the dashboard-sync event contract). Reject
   * changes while a saga is already in-flight, so callers don't have to orchestrate request
   * ordering.
   */
  @Override
  protected Dashboard postSave(Dashboard entity, DashboardInputDTO input) {
    // Keep this boundary safe even when postSave is invoked outside BaseService's normal update
    // path. In particular, do not overwrite the Model Forge model before rejecting a concurrent
    // change to a dataset whose saga is still running.
    guardNoSagaInFlight(entity.getDataSet());
    dashboardModelStore.store(entity.getDataSet(), entity);
    triggerSyncIfReleased(entity.getDataSet());
    return super.postSave(entity, input);
  }

  @Override
  protected Dashboard preProcessDelete(UUID id) {
    Dashboard entity = super.preProcessDelete(id);
    // Reject before the row is gone, so a refused delete leaves the dashboard set intact.
    if (entity != null) {
      guardNoSagaInFlight(entity.getDataSet());
    }
    return entity;
  }

  @Override
  protected void postDelete(Dashboard entity) {
    if (entity != null) {
      if (entity.getModelUrn() != null) {
        modelRegistryGateway.unlinkPayloadFromDataSet(
            entity.getDataSet().getManifestLogicalUrn(), entity.getModelUrn());
        modelRegistryGateway.deletePayload(entity.getModelUrn());
      }
      recordDeletedDashboard(
          entity.getDataSet(),
          DataSetSagaPublisher.dashboardServiceRef(
              entity.getExternalDashboardId(), entity.getId()));
      triggerSyncIfReleased(entity.getDataSet());
    }
    super.postDelete(entity);
  }

  /**
   * Keeps the dashboard-service id of a deleted dashboard on its dataset until a saga removed it
   * from the dashboard service. An unreleased dataset runs no saga now, but an unrelease leaves the
   * dashboard in the dashboard service, so the next release or the delete of the dataset removes
   * it. Without an external id, the CORE dashboard id is kept: a failed saga can have created the
   * dashboard before CORE got its external id.
   */
  private void recordDeletedDashboard(DataSet dataSet, String externalDashboardId) {
    if (dataSet == null || externalDashboardId == null || externalDashboardId.isBlank()) {
      return;
    }
    List<String> deleted =
        dataSet.getDeletedDashboardIds() == null
            ? new ArrayList<>()
            : new ArrayList<>(dataSet.getDeletedDashboardIds());
    if (!deleted.contains(externalDashboardId)) {
      deleted.add(externalDashboardId);
    }
    dataSet.setDeletedDashboardIds(deleted);
    dataSetRepository.save(dataSet);
  }

  /**
   * Only a released (AVAILABLE) dataset needs syncing: its release saga created the engine state.
   * The dashboard sync saga changes only the dashboard service, not the other infrastructure.
   * DRAFT/READY datasets have no engine state yet, and their dashboards ride along on the release
   * saga instead. The FROST project id says nothing here: a dataset with only PostGIS sinks has
   * none, but its dashboards live in the engine all the same.
   *
   * @throws SagaInFlightException if a saga is already in-flight for the dataset
   */
  private void triggerSyncIfReleased(DataSet dataSet) {
    if (dataSet == null || dataSet.getDataSetStatus() != DataSetStatus.AVAILABLE) {
      return;
    }
    guardNoSagaInFlight(dataSet);
    dataSet.setPendingSagaType(PendingSagaType.DASHBOARD_SYNC);
    dataSetRepository.save(dataSet);
    sagaPublisher.publishDashboardSyncRequested(dataSet);
  }

  /**
   * Rejects a dashboard change while any saga runs for the dataset, whatever its status: a release
   * or an unrelease in flight would not carry the change, and a successful release clears {@link
   * DataSet#getDeletedDashboardIds()}.
   */
  private void guardNoSagaInFlight(DataSet dataSet) {
    if (dataSet == null) {
      return;
    }
    PendingSagaType pending = dataSet.getPendingSagaType();
    if (pending == null && dataSet.getId() != null) {
      // The in-memory state was loaded before this request waited for any concurrent change.
      // Lock the row and re-read the flag so two concurrent requests cannot both pass the check.
      String locked = dataSetRepository.lockAndReadPendingSagaType(dataSet.getId());
      pending = locked == null ? null : PendingSagaType.valueOf(locked);
    }
    if (pending != null) {
      throw sagaInFlight(dataSet.getId(), pending);
    }
  }

  private static SagaInFlightException sagaInFlight(UUID dataSetId, PendingSagaType pending) {
    return new SagaInFlightException(
        dataSetId, pending, "Cannot change dashboards while a saga is in-flight: " + pending);
  }
}
