package de.civitascore.portal.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataStructure;
import de.civitascore.portal.model.entity.DataStructureVersion;
import de.civitascore.portal.repository.DataStructureRepository;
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
  @Autowired private DataStructureRepository dataStructureRepository;
  @Autowired private DataStructureVersionRepository dataStructureVersionRepository;

  @AfterEach
  void cleanup() {
    portalData.cleanAll();
  }

  private List<DataStructureVersion> versionsOf(DataStructure structure) {
    return dataStructureVersionRepository.findAllByDataStructure_IdIn(List.of(structure.getId()));
  }

  @Test
  void draftsOfADataStructureWithoutModelGetMajorsInCreationOrder() {
    DataStructure structure = portalData.dataStructure();
    DataStructureVersion older = withoutModel(portalData.dataStructureVersion(structure));
    DataStructureVersion newer = withoutModel(portalData.dataStructureVersion(structure));

    backfill.run(null);

    DataStructureVersion olderBackfilled = reload(older);
    assertThat(olderBackfilled.getVersion()).isEqualTo("1.0.0");
    assertThat(olderBackfilled.getDataStructureVersionStatus())
        .isEqualTo(DataStructureVersionStatus.DRAFT);
    assertThat(reload(newer).getVersion()).isEqualTo("2.0.0");
    String logicalUrn =
        dataStructureRepository.findById(structure.getId()).orElseThrow().getModelLogicalUrn();
    assertThat(olderBackfilled.getModelUrn()).isEqualTo(logicalUrn + ":1.0.0");
  }

  @Test
  void aVersionWithoutModelGetsAnEmptyModelAsTheNextMajor() {
    DataStructure structure = portalData.dataStructure();
    portalData.attachModel(
        portalData.dataStructureVersion(structure), portalData.dataStructureVersionModel("First"));
    DataStructureVersion draft = withoutModel(portalData.dataStructureVersion(structure));

    backfill.run(null);

    DataStructureVersion backfilled = reload(draft);
    assertThat(backfilled.getVersion()).isEqualTo("2.0.0");
    assertThat(backfilled.getModelUrn()).endsWith(":2.0.0");
    assertThat(versionsOf(structure)).hasSize(2);
  }

  @Test
  void aSecondRunWritesNothing() {
    DataStructure structure = portalData.dataStructure();
    DataStructureVersion version = withoutModel(portalData.dataStructureVersion(structure));
    backfill.run(null);
    String modelUrn = reload(version).getModelUrn();

    backfill.run(null);

    assertThat(versionsOf(structure))
        .singleElement()
        .satisfies(stored -> assertThat(stored.getModelUrn()).isEqualTo(modelUrn));
  }

  /** A version as it was stored before every version had a number and a model. */
  private DataStructureVersion withoutModel(DataStructureVersion version) {
    version.setVersion(null);
    return dataStructureVersionRepository.save(version);
  }

  private DataStructureVersion reload(DataStructureVersion version) {
    return dataStructureVersionRepository.findById(version.getId()).orElseThrow();
  }
}
