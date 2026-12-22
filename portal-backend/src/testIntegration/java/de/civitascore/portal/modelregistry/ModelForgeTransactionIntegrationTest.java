package de.civitascore.portal.modelregistry;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.config.BaseKeycloakIntegrationTest;
import de.civitascore.portal.config.PortalTestDataFactory;
import de.civitascore.portal.model.entity.DataSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Model Forge runs embedded and writes through the portal's transaction manager and data source.
 * Its writes therefore join the portal transaction: a rollback of the portal transaction also
 * removes a stored artifact and restores a deleted one, so a dashboard row and its Model Forge
 * artifact cannot drift apart.
 */
@DisplayName("Model Forge writes join the portal transaction")
class ModelForgeTransactionIntegrationTest extends BaseKeycloakIntegrationTest {

  @Autowired private PortalTestDataFactory portalData;
  @Autowired private ModelRegistryGateway modelRegistryGateway;
  @Autowired private TransactionTemplate transactionTemplate;

  @AfterEach
  void cleanup() {
    portalData.cleanAll();
  }

  private static Map<String, Object> dashboardModel(String title) {
    Map<String, Object> content = new LinkedHashMap<>();
    content.put("title", title);
    content.put("released", false);
    content.put("standaloneMode", 1);
    content.put("showFilters", true);
    content.put("filterExpansion", "DEFAULT");
    return content;
  }

  private ModelRegistryGateway.ModelPin storeDashboard(DataSet dataSet, String title) {
    return modelRegistryGateway.storePayload(
        PayloadKind.DASHBOARD,
        Optional.empty(),
        UUID.randomUUID(),
        title,
        dashboardModel(title),
        null,
        dataSet.getManifestLogicalUrn());
  }

  @Test
  @DisplayName("a rollback removes an artifact stored in the transaction")
  void storePayload_transactionRolledBack_removesTheArtifact() {
    DataSet dataSet = portalData.dataSet();

    ModelRegistryGateway.ModelPin pin =
        transactionTemplate.execute(status -> {
          ModelRegistryGateway.ModelPin stored = storeDashboard(dataSet, "Rolled back");
          assertThat(modelRegistryGateway.fetchPayload(stored.logicalUrn())).isPresent();
          status.setRollbackOnly();
          return stored;
        });

    assertThat(modelRegistryGateway.fetchPayload(pin.logicalUrn())).isEmpty();
  }

  @Test
  @DisplayName("a rollback restores an artifact deleted in the transaction")
  void deletePayload_transactionRolledBack_restoresTheArtifact() {
    DataSet dataSet = portalData.dataSet();
    ModelRegistryGateway.ModelPin pin = storeDashboard(dataSet, "Kept");

    transactionTemplate.executeWithoutResult(status -> {
      modelRegistryGateway.unlinkPayloadFromDataSet(
          dataSet.getManifestLogicalUrn(), pin.logicalUrn());
      modelRegistryGateway.deletePayload(pin.logicalUrn());
      assertThat(modelRegistryGateway.fetchPayload(pin.logicalUrn())).isEmpty();
      status.setRollbackOnly();
    });

    assertThat(modelRegistryGateway.fetchPayload(pin.logicalUrn())).isPresent();
  }
}
