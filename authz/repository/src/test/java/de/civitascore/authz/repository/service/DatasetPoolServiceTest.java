package de.civitascore.authz.repository.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import de.civitascore.authz.repository.data.DataSetRepository;
import de.civitascore.authz.repository.model.dto.DatapoolDatasetSchema;
import de.civitascore.authz.repository.model.dto.DatapoolDatasetsResponse;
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
      DataSet dataSet = dataset();
      dataSet.setDataPool(pool);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isPresent();
      assertThat(result.get().getPoolId()).isEqualTo(POOL_ID);
    }

    @Test
    @DisplayName("returns null pool id when the dataset has no pool")
    void datasetWithoutPool_returnsNullPoolId() {
      DataSet dataSet = dataset();
      dataSet.setDataPool(null);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isPresent();
      assertThat(result.get().getPoolId()).isNull();
    }

    @Test
    @DisplayName("returns openDataAccess=true when the dataset is flagged for open data")
    void datasetFlaggedOpen_returnsOpenDataAccessTrue() {
      DataSet dataSet = dataset();
      dataSet.setOpenDataAccess(true);
      dataSet.setDataSetStatus(DataSetStatus.AVAILABLE);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isPresent();
      assertThat(result.get().isOpenDataAccess()).isTrue();
      assertThat(result.get().isAvailable()).isTrue();
    }

    @Test
    @DisplayName("marks a draft dataset unavailable even when its open-data flag is set")
    void draftDatasetIsUnavailable() {
      DataSet dataSet = dataset();
      dataSet.setOpenDataAccess(true);
      dataSet.setDataSetStatus(DataSetStatus.DRAFT);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      DatasetPoolResponse result = datasetPoolService.getDatasetPool(DATASET_ID).orElseThrow();

      assertThat(result.isOpenDataAccess()).isTrue();
      assertThat(result.isAvailable()).isFalse();
    }

    @Test
    @DisplayName("returns openDataAccess=false when the dataset is not flagged open")
    void datasetNotFlaggedOpen_returnsOpenDataAccessFalse() {
      DataSet dataSet = dataset();
      dataSet.setOpenDataAccess(false);
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result = datasetPoolService.getDatasetPool(DATASET_ID);

      assertThat(result).isPresent();
      assertThat(result.get().isOpenDataAccess()).isFalse();
    }

    @Test
    @DisplayName("defaults openDataAccess to false when the flag is unset (secure default)")
    void datasetUnsetFlag_defaultsToFalse() {
      DataSet dataSet = dataset();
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
    @DisplayName("returns subscriptionsEnabled=true when the NGSI_LD API has it on")
    void ngsiLdApiWithSubscriptionsOn_subscriptionsEnabled() {
      DataSet dataSet =
          dataSetWith(
              namedApi("sta", ApiStandard.STA, false), namedApi("ld", ApiStandard.NGSI_LD, true));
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

  private static DataSet dataset() {
    DataSet dataSet = new DataSet();
    dataSet.setId(DATASET_ID);
    dataSet.setName("Example dataset");
    return dataSet;
  }

  @Nested
  @DisplayName("getDatasetsInPools")
  class GetDatasetsInPools {

    @Test
    @DisplayName("returns every dataset id the repository resolves for the given pools")
    void returnsResolvedDatasetIds() {
      UUID datasetId1 = UUID.randomUUID();
      UUID datasetId2 = UUID.randomUUID();
      UUID otherPoolId = UUID.randomUUID();
      when(dataSetRepository.findIdsByDataPoolIdIn(List.of(POOL_ID, otherPoolId)))
          .thenReturn(List.of(datasetId1, datasetId2));

      DatapoolDatasetsResponse result =
          datasetPoolService.getDatasetsInPools(List.of(POOL_ID, otherPoolId));

      assertThat(result.getDatasetIds()).containsExactlyInAnyOrder(datasetId1, datasetId2);
    }

    @Test
    @DisplayName("returns an empty list when no dataset belongs to any of the given pools")
    void noMatches_returnsEmptyList() {
      when(dataSetRepository.findIdsByDataPoolIdIn(List.of(POOL_ID))).thenReturn(List.of());

      DatapoolDatasetsResponse result = datasetPoolService.getDatasetsInPools(List.of(POOL_ID));

      assertThat(result.getDatasetIds()).isEmpty();
    }
  }

  @Nested
  @DisplayName("getDatasetSchemas")
  class GetDatasetSchemas {

    @Test
    @DisplayName("lists the stored static name of each dataset")
    void listsStoredStaticNames() {
      UUID datasetId = UUID.fromString("5b3f7428-9004-4b76-becc-1538eb3b8388");
      DataSetRepository.DatasetStaticName row =
          new DataSetRepository.DatasetStaticName() {
            @Override
            public UUID getId() {
              return datasetId;
            }

            @Override
            public String getStaticName() {
              return "temperature_readings_eb3b8388";
            }
          };
      when(dataSetRepository.findAllStaticNames()).thenReturn(List.of(row));

      assertThat(datasetPoolService.getDatasetSchemas())
          .containsExactly(new DatapoolDatasetSchema(datasetId, "temperature_readings_eb3b8388"));
    }
  }

  @Nested
  @DisplayName("getDatasetBySchema")
  class GetDatasetBySchema {

    @Test
    @DisplayName("finds a renamed dataset by its stored static name")
    void renamedDatasetResolvesByStaticName() {
      DataSet dataSet = dataset();
      dataSet.setName("Renamed dataset");
      dataSet.setStaticName("example_dataset_eb3b8388");
      when(dataSetRepository.findIdsByStaticName("example_dataset_eb3b8388"))
          .thenReturn(List.of(DATASET_ID));
      when(dataSetRepository.findWithNamedApisById(DATASET_ID)).thenReturn(Optional.of(dataSet));

      Optional<DatasetPoolResponse> result =
          datasetPoolService.getDatasetBySchema("example_dataset_eb3b8388");

      assertThat(result).isPresent();
      assertThat(result.get().getSchemaName()).isEqualTo("example_dataset_eb3b8388");
    }

    @Test
    @DisplayName("does not resolve a schema name that no dataset has as its static name")
    void unknownSchemaNameIsNotResolved() {
      when(dataSetRepository.findIdsByStaticName("renamed_dataset_eb3b8388")).thenReturn(List.of());

      assertThat(datasetPoolService.getDatasetBySchema("renamed_dataset_eb3b8388")).isEmpty();
    }

    @Test
    @DisplayName("does not resolve a static name that two datasets share")
    void sharedStaticNameIsNotResolved() {
      when(dataSetRepository.findIdsByStaticName("example_dataset_eb3b8388"))
          .thenReturn(List.of(DATASET_ID, UUID.randomUUID()));

      assertThat(datasetPoolService.getDatasetBySchema("example_dataset_eb3b8388")).isEmpty();
    }

    @Test
    @DisplayName("rejects a schema name that is not a lower-case SQL identifier")
    void invalidSchemaNameIsRejected() {
      assertThat(datasetPoolService.getDatasetBySchema("Example-Dataset")).isEmpty();
    }
  }
}
