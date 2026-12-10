package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.modelregistry.ModelRegistryGateway;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("which version record governs a pinned model")
class GoverningVersionLookupTest {

  private static final UUID STRUCTURE_ID = UUID.fromString("6ddf8001-3ba6-83db-8d23-b547419c1ff2");
  private static final String LOGICAL = "urn:core:platform:civitas:element:common:" + STRUCTURE_ID;

  @Mock private DataStructureVersionRepository dataStructureVersionRepository;
  @Mock private ModelRegistryGateway modelRegistryGateway;

  private GoverningVersionLookup lookup;

  @BeforeEach
  void setUp() {
    lookup = new GoverningVersionLookup(dataStructureVersionRepository, modelRegistryGateway);
    lenient()
        .when(modelRegistryGateway.modelIdOf(anyString()))
        .thenReturn(Optional.of(STRUCTURE_ID));
  }

  private void records(DataStructureVersion... versions) {
    when(dataStructureVersionRepository.findAllByDataStructure_IdIn(any()))
        .thenReturn(List.of(versions));
  }

  private static DataStructureVersion record(String version, DataStructureVersionStatus status) {
    DataStructure parent = new DataStructure();
    parent.setId(STRUCTURE_ID);
    parent.setModelLogicalUrn(LOGICAL);
    DataStructureVersion record = new DataStructureVersion();
    record.setId(UUID.randomUUID());
    record.setModelUrn(LOGICAL + ":" + version);
    record.setVersion(version);
    record.setDataStructure(parent);
    record.setDataStructureVersionStatus(status);
    return record;
  }

  @Test
  @DisplayName("a pin is governed by the record of its exact version, not by another of its major")
  void aPinIsGovernedByItsExactVersion() {
    records(
        record("1.0.0", DataStructureVersionStatus.AVAILABLE),
        record("1.1.0", DataStructureVersionStatus.DRAFT),
        record("2.0.0", DataStructureVersionStatus.AVAILABLE));

    assertThat(lookup.governing(LOGICAL + ":1.1.0"))
        .hasValueSatisfying(found -> assertThat(found.getVersion()).isEqualTo("1.1.0"));
    assertThat(lookup.governingAll(List.of(LOGICAL + ":1.0.0")).get(LOGICAL + ":1.0.0"))
        .extracting(DataStructureVersion::getVersion)
        .containsExactly("1.0.0");
  }

  @Test
  @DisplayName("a pin of a version no record holds is governed by nothing")
  void aPinOfAnUnrecordedVersionIsGovernedByNothing() {
    records(record("1.1.0", DataStructureVersionStatus.DRAFT));

    assertThat(lookup.governing(LOGICAL + ":1.0.0")).isEmpty();
  }

  @Test
  @DisplayName("a model the platform keeps no record of is governed by nothing")
  void anUnrecordedModelIsGovernedByNothing() {
    records();

    assertThat(lookup.governing(LOGICAL + ":1.0.0")).isEmpty();
  }

  @Test
  @DisplayName("a pin naming no version is governed by whatever the structure holds")
  void anUnversionedPinTakesWhateverIsHeld() {
    records(record("1.0.0", DataStructureVersionStatus.AVAILABLE));

    assertThat(lookup.governing(LOGICAL)).isPresent();
  }
}
