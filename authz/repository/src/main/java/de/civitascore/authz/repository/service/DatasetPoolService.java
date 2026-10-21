package de.civitascore.authz.repository.service;

import de.civitascore.authz.repository.data.DataSetRepository;
import de.civitascore.authz.repository.model.dto.DatasetPoolResponse;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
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
   * inheritance), its open-data flag (ABAC), its status and "Enable subscriptions" of its NGSI_LD
   * named APIs. The {@code DataSet} row and its named APIs come from one query (left join).
   *
   * @param datasetId the dataset id
   * @return present with the pool id (possibly {@code null} when the dataset has no pool), the
   *     open-data flag, the status and the subscriptions flag if the dataset exists; empty if the
   *     dataset does not exist
   */
  @Transactional(readOnly = true)
  public Optional<DatasetPoolResponse> getDatasetPool(UUID datasetId) {
    return dataSetRepository
        .findWithNamedApisById(datasetId)
        .map(
            dataSet -> {
              DataPool pool = dataSet.getDataPool();
              return new DatasetPoolResponse(
                  pool != null ? pool.getId() : null,
                  Boolean.TRUE.equals(dataSet.getOpenDataAccess()),
                  dataSet.getDataSetStatus() != null ? dataSet.getDataSetStatus().name() : null,
                  hasSubscriptionsEnabled(dataSet));
            });
  }

  /** Only an NGSI_LD named API has subscriptions; the flag of other standards does not count. */
  private static boolean hasSubscriptionsEnabled(DataSet dataSet) {
    return dataSet.getNamedApis().stream()
        .anyMatch(api -> api.getStandard() == ApiStandard.NGSI_LD && api.isSubscriptionsEnabled());
  }
}
