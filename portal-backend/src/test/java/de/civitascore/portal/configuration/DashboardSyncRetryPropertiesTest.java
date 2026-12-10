package de.civitascore.portal.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class DashboardSyncRetryPropertiesTest {

  private final DashboardSyncRetryProperties properties =
      new DashboardSyncRetryProperties(
          Duration.ofSeconds(30), Duration.ofMinutes(1), 2.0, Duration.ofMinutes(30), 10);

  @Test
  void delayAfter_firstFailure_initialDelay() {
    assertThat(properties.delayAfter(1)).isEqualTo(Duration.ofMinutes(1));
  }

  @Test
  void delayAfter_nextFailures_multipliesTheDelay() {
    assertThat(properties.delayAfter(2)).isEqualTo(Duration.ofMinutes(2));
    assertThat(properties.delayAfter(5)).isEqualTo(Duration.ofMinutes(16));
  }

  @Test
  void delayAfter_manyFailures_maxDelay() {
    assertThat(properties.delayAfter(6)).isEqualTo(Duration.ofMinutes(30));
    assertThat(properties.delayAfter(5000)).isEqualTo(Duration.ofMinutes(30));
  }
}
