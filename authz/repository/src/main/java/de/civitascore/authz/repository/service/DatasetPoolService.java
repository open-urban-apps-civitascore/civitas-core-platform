package de.civitascore.authz.repository.service;

import de.civitascore.authz.repository.data.DataSetRepository;
import de.civitascore.authz.repository.model.dto.DatapoolDatasetSchema;
import de.civitascore.authz.repository.model.dto.DatapoolDatasetsResponse;
import de.civitascore.authz.repository.model.dto.DatasetPoolResponse;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.NamedApi;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service resolving the datapool a dataset belongs to.
 *
 * <p>Consumed by OPA (via the dataset-pool endpoint) to apply Epic 1 union inheritance: a
 * DATAPOOL-scoped grant applies to every dataset in that pool. A dataset belongs to at most one
 * pool, so the response is a single id (or none), never a list — the OPA-side decision is therefore
 * O(1) in pool size. (The lookup itself loads the DataSet row via {@code findById}; a projection
 * could trim that if this becomes a hot path — see review proposals.)
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DatasetPoolService {

  private final DataSetRepository dataSetRepository;

  /**
   * Returns the authorization attributes of a dataset: its datapool membership (Epic 1 union
   * inheritance), its static name, its open-data flag (ABAC), its status and availability, whether
   * a saga runs, and the settings of its NGSI_LD named API. The {@code DataSet} row and its named
   * APIs come from one query (left join).
   *
   * @param datasetId the dataset id
   * @return present with the pool id (possibly {@code null} when the dataset has no pool) and the
   *     other attributes if the dataset exists; empty if the dataset does not exist
   */
  @Transactional(readOnly = true)
  public Optional<DatasetPoolResponse> getDatasetPool(UUID datasetId) {
    return dataSetRepository
        .findWithNamedApisById(datasetId)
        .map(dataSet -> {
          DataPool pool = dataSet.getDataPool();
          Optional<NamedApi> ngsiLdApi = ngsiLdApi(dataSet);
          return new DatasetPoolResponse(
              dataSet.getId(),
              pool != null ? pool.getId() : null,
              dataSet.getStaticName(),
              Boolean.TRUE.equals(dataSet.getOpenDataAccess()),
              dataSet.getDataSetStatus() == DataSetStatus.AVAILABLE,
              dataSet.getDataSetStatus() != null ? dataSet.getDataSetStatus().name() : null,
              ngsiLdApi.isPresent() && ngsiLdApi.get().isSubscriptionsEnabled(),
              ngsiLdApi.map(NamedApi::getSlug).orElse(null),
              ngsiLdApi.map(api -> List.copyOf(api.getNotificationAllowlist())).orElse(null),
              dataSet.getPendingSagaType() != null);
        });
  }

  /** A dataset has at most one NGSI_LD named API. */
  private static Optional<NamedApi> ngsiLdApi(DataSet dataSet) {
    return dataSet.getNamedApis().stream()
        .filter(api -> api.getStandard() == ApiStandard.NGSI_LD)
        .findFirst();
  }

  /**
   * Resolves a readable schema name to its CORE dataset through the static name that CORE stores
   * for the dataset. A dataset without a static name has no readable schema. Two datasets with the
   * same static name resolve to none.
   */
  @Transactional(readOnly = true)
  public Optional<DatasetPoolResponse> getDatasetBySchema(String schemaName) {
    if (schemaName == null || !schemaName.matches("[a-z0-9_]{1,63}")) {
      return Optional.empty();
    }
    List<UUID> matches = dataSetRepository.findIdsByStaticName(schemaName);
    return matches.size() == 1 ? getDatasetPool(matches.getFirst()) : Optional.empty();
  }

  /**
   * Reverse of {@link #getDatasetPool(UUID)}: resolves every dataset belonging to any of the given
   * pools, deduplicated. Consumed by OPA to enumerate the datasets a DATAPOOL-scoped grant covers
   * for listing purposes (e.g. the schema list of the dashboard service), where per-dataset {@code
   * pool_of()} lookups don't help since the caller doesn't yet know which dataset ids exist in the
   * pool.
   *
   * @param poolIds the datapool ids to resolve
   * @return the deduplicated union of dataset ids across all given pools
   */
  @Transactional(readOnly = true)
  public DatapoolDatasetsResponse getDatasetsInPools(List<UUID> poolIds) {
    return new DatapoolDatasetsResponse(dataSetRepository.findIdsByDataPoolIdIn(poolIds));
  }

  @Transactional(readOnly = true)
  public List<DatapoolDatasetSchema> getDatasetSchemas() {
    return dataSetRepository.findAllStaticNames().stream()
        .map(dataset -> new DatapoolDatasetSchema(dataset.getId(), dataset.getStaticName()))
        .toList();
  }
}
