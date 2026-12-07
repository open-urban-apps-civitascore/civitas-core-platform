package de.civitascore.portal.model.embedded;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DataSinkType")
class DataSinkTypeTest {

  @Test
  @DisplayName("Only an NGSI_LD sink can be the target of several Pipelines")
  void onlyNgsiLdIsSharedByPipelines() {
    assertThat(DataSinkType.NGSI_LD.isSharedByPipelines()).isTrue();
    assertThat(DataSinkType.POSTGIS.isSharedByPipelines()).isFalse();
    assertThat(DataSinkType.FROST.isSharedByPipelines()).isFalse();
  }
}
