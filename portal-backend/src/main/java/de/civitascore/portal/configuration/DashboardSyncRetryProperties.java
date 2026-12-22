package de.civitascore.portal.configuration;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * The scheduled retry of a failed dashboard sync, bound from {@code saga.dashboard-sync-retry.*}.
 * After the n-th failed sync in a row, the retry waits {@code initial-delay * multiplier^(n-1)},
 * but not longer than {@code max-delay}. After {@code max-attempts} failed retries it stops and
 * logs a warning; the next change of the dataset, of its dashboards or of the dashboard rights
 * starts again from zero.
 *
 * @param pollInterval how often the job looks for datasets whose retry is due
 * @param initialDelay wait before the first retry
 * @param multiplier factor of the wait from one retry to the next
 * @param maxDelay longest wait before a retry
 * @param maxAttempts retries after the first failed sync; 0 turns the retry off
 */
@Validated
@ConfigurationProperties(prefix = "saga.dashboard-sync-retry")
public record DashboardSyncRetryProperties(
    @NotNull @DefaultValue("PT30S") Duration pollInterval,
    @NotNull @DefaultValue("PT1M") Duration initialDelay,
    @DecimalMin("1.0") @DefaultValue("2.0") double multiplier,
    @NotNull @DefaultValue("PT30M") Duration maxDelay,
    @PositiveOrZero @DefaultValue("10") int maxAttempts) {

  /**
   * The wait before the retry that follows the given number of failed syncs in a row (1 or more).
   */
  public Duration delayAfter(int failedAttempts) {
    double factor = Math.pow(multiplier, Math.max(0, failedAttempts - 1));
    double millis = initialDelay.toMillis() * factor;
    if (Double.isInfinite(millis) || millis >= maxDelay.toMillis()) {
      return maxDelay;
    }
    return Duration.ofMillis((long) millis);
  }
}
