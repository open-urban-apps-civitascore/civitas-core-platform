package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.repository.DataStructureVersionRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@DisplayName("DataStructureModelBackfill against the database and the registry")
class DataStructureModelBackfillIntegrationTest extends BaseKeycloakIntegrationTest {

  @Autowired private PortalTestDataFactory portalData;
  @Autowired private DataStructureModelBackfill backfill;
  @Autowired private DataStructureVersionRepository dataStructureVersionRepository;

  @AfterEach
  void cleanup() {
    portalData.cleanAll();
  }

  private List<DataStructureVersion> versionsOf(DataStructure structure) {
    return dataStructureVersionRepository.findAllByDataStructure_IdIn(List.of(structure.getId()));
  }

  @Test
  void aDataStructureWithoutVersionGetsADraftVersion1_0_0WithAModel() {
    DataStructure structure = portalData.dataStructure();

    backfill.run(null);

    assertThat(versionsOf(structure))
        .singleElement()
        .satisfies(version -> {
          assertThat(version.getVersion()).isEqualTo("1.0.0");
          assertThat(version.getDataStructureVersionStatus())
              .isEqualTo(DataStructureVersionStatus.DRAFT);
          assertThat(version.getModelUrn()).endsWith(":" + structure.getId() + ":1.0.0");
        });
  }

  @Test
  void aVersionWithoutModelGetsAnEmptyModelAsTheNextMajor() {
    DataStructure structure = portalData.dataStructure();
    portalData.attachModel(
        portalData.dataStructureVersion(structure), portalData.dataStructureVersionModel("First"));
    DataStructureVersion withoutModel = portalData.dataStructureVersion(structure);

    backfill.run(null);

    DataStructureVersion backfilled =
        dataStructureVersionRepository.findById(withoutModel.getId()).orElseThrow();
    assertThat(backfilled.getVersion()).isEqualTo("2.0.0");
    assertThat(backfilled.getModelUrn()).endsWith(":2.0.0");
    assertThat(versionsOf(structure)).hasSize(2);
  }

  @Test
  void aSecondRunWritesNothing() {
    DataStructure structure = portalData.dataStructure();
    backfill.run(null);
    DataStructureVersion first = versionsOf(structure).getFirst();

    backfill.run(null);

    assertThat(versionsOf(structure))
        .singleElement()
        .satisfies(version -> assertThat(version.getModelUrn()).isEqualTo(first.getModelUrn()));
  }
}
