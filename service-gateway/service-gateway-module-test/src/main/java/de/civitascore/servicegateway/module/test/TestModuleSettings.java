package de.civitascore.servicegateway.module.test;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The settings of the test module: its own prefix {@code gateway.modules.test} only (spec 2649,
 * contract 9).
 *
 * @param greeting an example value
 */
@ConfigurationProperties("gateway.modules.test")
public record TestModuleSettings(String greeting) {}
