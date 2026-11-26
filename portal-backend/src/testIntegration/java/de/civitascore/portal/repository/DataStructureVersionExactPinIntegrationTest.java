package de.civitascore.portal.repository;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.embedded.DataStructureVersionStatus;
import de.civitascore.portal.model.entity.DataStructure;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The public NGSI-LD {@code @context} is served only for a pin that an AVAILABLE version record
 * holds exactly (AC-4, G-14). The unit test stubs this query; this test runs it against Postgres.
 */
@DisplayName("DataStructureVersionRepository: exact pin of an AVAILABLE version")
class DataStructureVersionExactPinIntegrationTest extends BaseKeycloakIntegrationTest {

  private static final String LOGICAL_URN =
      "urn:core:platform:civitas:datastructure:common:40d62719-abbf-8678-b20d-76f1ab99a2eb";
  private static final String OLD_DRAFT_PIN = LOGICAL_URN + ":1.0.0";
  private static final String PUBLISHED_PIN = LOGICAL_URN + ":1.0.1";

  @Autowired private PortalTestDataFactory portalData;
  @Autowired private DataStructureVersionRepository dataStructureVersionRepository;

  @AfterEach
  void cleanup() {
    portalData.cleanAll();
  }

  @Test
  @DisplayName("matches the pin that an AVAILABLE record holds")
  void matchesPublishedPin() {
    DataStructure structure = portalData.dataStructure();
    portalData.dataStructureVersion(
        structure,
        b ->
            b.modelUrn(PUBLISHED_PIN)
                .dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE));

    assertThat(
            dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
                PUBLISHED_PIN, DataStructureVersionStatus.AVAILABLE))
        .isTrue();
  }

  @Test
  @DisplayName("does not match the old draft pin of a record that is AVAILABLE now")
  void rejectsOldDraftPinOfAvailableVersion() {
    // The record was edited as a draft (pin 1.0.0), then published with the pin 1.0.1.
    DataStructure structure = portalData.dataStructure();
    portalData.dataStructureVersion(
        structure,
        b ->
            b.modelUrn(PUBLISHED_PIN)
                .dataStructureVersionStatus(DataStructureVersionStatus.AVAILABLE));

    assertThat(
            dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
                OLD_DRAFT_PIN, DataStructureVersionStatus.AVAILABLE))
        .isFalse();
    assertThat(
            dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
                LOGICAL_URN + ":1.0.10", DataStructureVersionStatus.AVAILABLE))
        .isFalse();
    assertThat(
            dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
                LOGICAL_URN, DataStructureVersionStatus.AVAILABLE))
        .isFalse();
  }

  @Test
  @DisplayName("does not match the pin of a DRAFT record")
  void rejectsDraftPin() {
    DataStructure structure = portalData.dataStructure();
    portalData.dataStructureVersion(
        structure,
        b ->
            b.modelUrn(OLD_DRAFT_PIN).dataStructureVersionStatus(DataStructureVersionStatus.DRAFT));

    assertThat(
            dataStructureVersionRepository.existsByModelUrnAndDataStructureVersionStatus(
                OLD_DRAFT_PIN, DataStructureVersionStatus.AVAILABLE))
        .isFalse();
  }
}
