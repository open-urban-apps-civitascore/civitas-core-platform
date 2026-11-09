package de.civitascore.authz.repository.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import de.civitascore.authz.repository.data.DataSetRepository;
import de.civitascore.authz.repository.model.dto.DatasetPoolResponse;
import de.civitascore.portal.model.embedded.ApiStandard;
import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.entity.DataPool;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.entity.NamedApi;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DatasetPoolServiceTest {

  @Mock private DataSetRepository dataSetRepository;

  @InjectMocks private DatasetPoolService datasetPoolService;

  private static final UUID DATASET_ID = UUID.randomUUID();
  private static final UUID POOL_ID = UUID.randomUUID();

  @Nested
  @DisplayName("getDatasetPool")
  class GetDatasetPool {

    @Test
    @DisplayName("returns empty when the dataset does not exist")
    void datasetNotFound_returnsEmpty() {
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.empty());

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("returns the pool id when the dataset belongs to a pool")
    void datasetWithPool_returnsPoolId() {
      DataPool pool = new DataPool();
      pool.setId(POOL_ID);
      DataSet dataSet = new DataSet();
      dataSet.setDataPool(pool);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isPresent();
      assertThat(result.get().getPoolId()).isEqualTo(POOL_ID);
    }

    @Test
    @DisplayName("returns null pool id when the dataset has no pool")
    void datasetWithoutPool_returnsNullPoolId() {
      DataSet dataSet = new DataSet();
      dataSet.setDataPool(null);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isPresent();
      assertThat(result.get().getPoolId()).isNull();
    }

    @Test
    @DisplayName("returns openDataAccess=true when the dataset is flagged for open data")
    void datasetFlaggedOpen_returnsOpenDataAccessTrue() {
      DataSet dataSet = new DataSet();
      dataSet.setOpenDataAccess(true);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isPresent();
      assertThat(result.get().isOpenDataAccess()).isTrue();
    }

    @Test
    @DisplayName("returns openDataAccess=false when the dataset is not flagged open")
    void datasetNotFlaggedOpen_returnsOpenDataAccessFalse() {
      DataSet dataSet = new DataSet();
      dataSet.setOpenDataAccess(false);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isPresent();
      assertThat(result.get().isOpenDataAccess()).isFalse();
    }

    @Test
    @DisplayName("defaults openDataAccess to false when the flag is unset (secure default)")
    void datasetUnsetFlag_defaultsToFalse() {
      DataSet dataSet = new DataSet();
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isPresent();
      assertThat(result.get().isOpenDataAccess()).isFalse();
    }

    @Test
    @DisplayName("returns the lifecycle status of the dataset (read by the NGSI-LD reconciliation)")
    void datasetStatus_isReturned() {
      DataSet dataSet = new DataSet();
      dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isPresent();
      assertThat(result.get().getStatus()).isEqualTo("AVAILABLE");
    }

    @Test
    @DisplayName("returns DRAFT for a new dataset")
    void newDataset_statusDraft() {
      when(dataSetRepository.findWithNamedApisById(DATASET_ID))
          .thenReturn(Optional.of(new DataSet()));

      assertThat(datasetPoolService.getDatasetPool(DATASET_ID).orElseThrow().getStatus())
          .isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("returns subscriptionsEnabled=false for a dataset without named APIs")
    void noNamedApis_subscriptionsDisabled() {
      when(dataSetRepository.findWithNamedApisById(DATASET_ID))
          .thenReturn(Optional.of(new DataSet()));

      assertThat(
              datasetPoolService.getDatasetPool(DATASET_ID).orElseThrow().isSubscriptionsEnabled())
          .isFalse();
    }

    @Test
    @DisplayName("returns subscriptionsEnabled=false when no NGSI_LD API has subscriptions on")
    void ngsiLdApiWithSubscriptionsOff_subscriptionsDisabled() {
      DataSet dataSet =
          dataSetWith(
              namedApi("ld", ApiStandard.NGSI_LD, false), namedApi("sta", ApiStandard.STA, false));
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      assertThat(
              datasetPoolService.getDatasetPool(DATASET_ID).orElseThrow().isSubscriptionsEnabled())
          .isFalse();
    }

    @Test
    @DisplayName("returns subscriptionsEnabled=true when one NGSI_LD API of several has it on")
    void oneNgsiLdApiWithSubscriptionsOn_subscriptionsEnabled() {
      DataSet dataSet =
          dataSetWith(
              namedApi("ld-1", ApiStandard.NGSI_LD, false),
              namedApi("ld-2", ApiStandard.NGSI_LD, true));
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      assertThat(
              datasetPoolService.getDatasetPool(DATASET_ID).orElseThrow().isSubscriptionsEnabled())
          .isTrue();
    }

    @Test
    @DisplayName("ignores the flag on a named API of another standard")
    void flagOnOtherStandard_ignored() {
      // The portal backend rejects this state; the repository must not trust it.
      DataSet dataSet = dataSetWith(namedApi("sta", ApiStandard.STA, true));
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      assertThat(
              datasetPoolService.getDatasetPool(DATASET_ID).orElseThrow().isSubscriptionsEnabled())
          .isFalse();
    }

    @Test
    @DisplayName("returns the slug and the allowlist of the NGSI_LD named API")
    void ngsiLdApi_slugAndAllowlist() {
      NamedApi api = namedApi("ngsi-ld", ApiStandard.NGSI_LD, true);
      api.setNotificationAllowlist(new ArrayList<>(List.of("https://partner.example.org/hook")));
      DataSet dataSet = dataSetWith(api, namedApi("sta", ApiStandard.STA, false));
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      DatasetPoolResponse result = datasetPoolService.getDatasetPool(DATASET_ID).orElseThrow();

      assertThat(result.getNgsiLdSlug()).isEqualTo("ngsi-ld");
      assertThat(result.getNotificationAllowlist())
          .containsExactly("https://partner.example.org/hook");
    }

    @Test
    @DisplayName("returns no slug and no allowlist without an NGSI_LD named API")
    void noNgsiLdApi_noSlugNoAllowlist() {
      DataSet dataSet = dataSetWith(namedApi("sta", ApiStandard.STA, false));
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      DatasetPoolResponse result = datasetPoolService.getDatasetPool(DATASET_ID).orElseThrow();

      assertThat(result.getNgsiLdSlug()).isNull();
      assertThat(result.getNotificationAllowlist()).isNull();
    }

    @Test
    @DisplayName("returns sagaInFlight=true while a saga of the dataset runs")
    void pendingSaga_sagaInFlight() {
      DataSet dataSet = dataSetWith();
      dataSet.setPendingSagaType(PendingSagaType.UNRELEASE);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      assertThat(datasetPoolService.getDatasetPool(DATASET_ID).orElseThrow().isSagaInFlight())
          .isTrue();
    }

    @Test
    @DisplayName("returns sagaInFlight=false when no saga of the dataset runs")
    void noPendingSaga_noSagaInFlight() {
      when(dataSetRepository.findWithNamedApisById(DATASET_ID))
          .thenReturn(Optional.of(dataSetWith()));

      assertThat(datasetPoolService.getDatasetPool(DATASET_ID).orElseThrow().isSagaInFlight())
          .isFalse();
    }

    private DataSet dataSetWith(NamedApi... apis) {
      DataSet dataSet = new DataSet();
      dataSet.setNamedApis(new HashSet<>(Set.of(apis)));
      return dataSet;
    }

    private NamedApi namedApi(String slug, ApiStandard standard, boolean subscriptionsEnabled) {
      NamedApi api = new NamedApi();
      api.setSlug(slug);
      api.setStandard(standard);
      api.setSubscriptionsEnabled(subscriptionsEnabled);
      return api;
    }
  }
}
