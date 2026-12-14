package de.civitascore.portal.configuration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Core CIVITAS platform configuration properties bound from the {@code saga.*} namespace. Contains
 * the trigger topic name, the publish timeout in seconds and the interval of the dashboard cleanup
 * retry. A cleanup saga without a result after one interval counts as lost and starts again.
 */
@Validated
@ConfigurationProperties(prefix = "saga")
public record SagaProperties(
    @NotBlank @DefaultValue("de.civitascore.dataset.saga.trigger") String triggerTopic,
    @Positive @DefaultValue("10") int publishTimeoutSeconds,
    @NotNull @DefaultValue("PT15M") Duration dashboardCleanupInterval) {}
