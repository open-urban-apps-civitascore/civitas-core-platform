package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataSetRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("DataSetStaticNames")
class DataSetStaticNamesTest {

  private static final UUID DATASET_ID = UUID.fromString("5b3f7428-9004-4b76-becc-1538eb3b8388");
  private static final String MANIFEST = "urn:core:manifest";
  private static final String NAME = "temperature_readings_eb3b8388";

  @Mock private DataSetRepository dataSetRepository;
  @Mock private ModelRegistryGateway modelRegistryGateway;

  @InjectMocks private DataSetStaticNames staticNames;

  @Test
  @DisplayName("generates the name and writes the manifest before the column")
  void assign_noStoredName_writesTheManifestBeforeTheColumn() {
    when(dataSetRepository.findStaticName(DATASET_ID))
        .thenReturn(Optional.empty(), Optional.of(NAME));

    assertThat(staticNames.assign(DATASET_ID, "Temperature Readings", MANIFEST)).isEqualTo(NAME);

    InOrder order = inOrder(modelRegistryGateway, dataSetRepository);
    order.verify(modelRegistryGateway).ensureDataSetStaticName(MANIFEST, NAME);
    order.verify(dataSetRepository).assignStaticName(DATASET_ID, NAME);
  }

  @Test
  @DisplayName("uses the name that another caller stored first, also in the manifest")
  void assign_nameStoredConcurrently_usesTheStoredName() {
    when(dataSetRepository.findStaticName(DATASET_ID))
        .thenReturn(Optional.empty(), Optional.of(NAME));

    assertThat(staticNames.assign(DATASET_ID, "New Name", MANIFEST)).isEqualTo(NAME);

    verify(modelRegistryGateway).ensureDataSetStaticName(MANIFEST, "new_name_eb3b8388");
    verify(modelRegistryGateway).ensureDataSetStaticName(MANIFEST, NAME);
  }

  @Test
  @DisplayName("leaves the column empty when the manifest write fails, so a later call retries")
  void assign_manifestWriteFails_storesNothing() {
    when(dataSetRepository.findStaticName(DATASET_ID)).thenReturn(Optional.empty());
    doThrow(new IllegalStateException("registry down"))
        .when(modelRegistryGateway)
        .ensureDataSetStaticName(any(), any());

    assertThatThrownBy(() -> staticNames.assign(DATASET_ID, "Temperature Readings", MANIFEST))
        .isInstanceOf(IllegalStateException.class);
    verify(dataSetRepository, never()).assignStaticName(any(), any());
  }

  @Test
  void assign_generatedNameTakenByAnotherDataSet_storesALongerName() {
    String longer = "temperature_readings_becc1538_eb3b8388";
    when(dataSetRepository.findStaticName(DATASET_ID))
        .thenReturn(Optional.empty(), Optional.of(longer));
    when(dataSetRepository.existsByStaticNameAndIdNot(NAME, DATASET_ID)).thenReturn(true);

    assertThat(staticNames.assign(DATASET_ID, "Temperature Readings", MANIFEST)).isEqualTo(longer);

    verify(modelRegistryGateway).ensureDataSetStaticName(MANIFEST, longer);
    verify(dataSetRepository).assignStaticName(DATASET_ID, longer);
  }

  @Test
  void generate_everyShorterNameTaken_usesTheFullUuid() {
    when(dataSetRepository.existsByStaticNameAndIdNot(any(), eq(DATASET_ID))).thenReturn(true);

    assertThat(DataSetStaticNames.generate("Temperature Readings", DATASET_ID, dataSetRepository))
        .isEqualTo("temperature_readings_5b3f742890044b76becc1538_eb3b8388");
  }

  @Test
  void generate_nameFree_usesTheLastEightUuidCharacters() {
    assertThat(DataSetStaticNames.generate("Temperature Readings", DATASET_ID, dataSetRepository))
        .isEqualTo(NAME);
  }
}
