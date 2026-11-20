package de.civitascore.portal.configuration;

import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;

@Configuration
public class FlywayConfig {

  /** Portal migrations read and write the Model Forge registry, so its schema migrates first. */
  @Bean
  @DependsOn("modelForgeFlyway")
  public FlywayMigrationStrategy flywayMigrationStrategy() {
    return Flyway::migrate;
  }
}
