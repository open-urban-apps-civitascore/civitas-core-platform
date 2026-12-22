package de.civitascore.portal.configuration;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on {@code @Scheduled} jobs, for example the retry of dashboard cleanups. */
@Configuration
@EnableScheduling
public class SchedulingConfiguration {}
