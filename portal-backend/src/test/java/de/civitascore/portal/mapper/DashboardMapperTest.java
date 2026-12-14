package de.civitascore.portal.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import de.civitascore.portal.model.entity.Dashboard;
import de.civitascore.portal.model.entity.DataSet;
import de.civitascore.portal.model.input.DashboardInputDTO;
import de.civitascore.portal.model.output.DashboardOutputDTO;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DashboardMapper Tests")
class DashboardMapperTest {

  private final DashboardMapper mapper = new DashboardMapperImpl();

  @Test
  @DisplayName("toEntity leaves engine-owned fields unset (they are not client-writable)")
  void toEntity_clientInput_leavesEngineOwnedFieldsUnset() {
    DashboardInputDTO input = new DashboardInputDTO();
    input.setName("Traffic");

    Dashboard entity = mapper.toEntity(input);

    assertThat(entity.getName()).isEqualTo("Traffic");
    // externalDashboardId and the dataset binding are populated by the engine-sync flow and the
    // service respectively — the mapper must never carry a client-supplied value into them.
    assertThat(entity.getExternalDashboardId()).isNull();
    assertThat(entity.getDataSet()).isNull();
  }

  @Test
  @DisplayName("updateEntity does not touch externalDashboardId")
  void updateEntity_rename_keepsExternalDashboardId() {
    Dashboard entity = new Dashboard();
    entity.setExternalDashboardId("engine-set-id");

    DashboardInputDTO input = new DashboardInputDTO();
    input.setName("Renamed");

    mapper.updateEntity(entity, input);

    assertThat(entity.getName()).isEqualTo("Renamed");
    assertThat(entity.getExternalDashboardId()).isEqualTo("engine-set-id");
  }

  @Test
  @DisplayName("released is written when sent and kept when the update omits it")
  void toEntityAndUpdateEntity_releasedSentOrOmitted_writesOrKeepsReleased() {
    DashboardInputDTO publish = new DashboardInputDTO();
    publish.setName("Traffic");
    publish.setReleased(true);
    assertThat(mapper.toEntity(publish).isReleased()).isTrue();

    DashboardInputDTO draft = new DashboardInputDTO();
    draft.setName("Traffic");
    assertThat(mapper.toEntity(draft).isReleased()).isFalse();

    Dashboard entity = new Dashboard();
    entity.setReleased(true);
    DashboardInputDTO rename = new DashboardInputDTO();
    rename.setName("Renamed");
    mapper.updateEntity(entity, rename);
    assertThat(entity.isReleased()).isTrue();

    DashboardInputDTO unpublish = new DashboardInputDTO();
    unpublish.setName("Renamed");
    unpublish.setReleased(false);
    mapper.updateEntity(entity, unpublish);
    assertThat(entity.isReleased()).isFalse();
  }

  @Test
  void toOutput_dataSetWithFailedSyncs_carriesTheRetryState() {
    DataSet dataSet = new DataSet();
    dataSet.setDashboardSyncAttempts(3);
    dataSet.setDashboardSyncNextAttemptAt(Instant.parse("2026-12-02T10:04:00Z"));
    dataSet.setDashboardSyncError("Superset unavailable");
    Dashboard entity = new Dashboard();
    entity.setDataSet(dataSet);
    entity.setSyncFailed(true);

    DashboardOutputDTO output = mapper.toOutput(entity);

    assertThat(output.isSyncFailed()).isTrue();
    assertThat(output.getSyncError()).isEqualTo("Superset unavailable");
    assertThat(output.getSyncAttempts()).isEqualTo(3);
    assertThat(output.getNextSyncAttemptAt()).isEqualTo(Instant.parse("2026-12-02T10:04:00Z"));
  }
}
