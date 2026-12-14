/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.flowable.bpmn;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.DeploymentBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Deploys BPMN XML process definitions from the classpath into the Flowable engine. This is
 * Approach A: workflows defined as standard BPMN 2.0 XML files.
 */
public final class BpmnProcessDeployer {

  private static final Logger LOG = LoggerFactory.getLogger(BpmnProcessDeployer.class);

  private static final List<String> PROCESS_RESOURCES =
      List.of(
          "processes/dataset-create.bpmn",
          "processes/dataset-update.bpmn",
          "processes/dataset-delete.bpmn",
          "processes/dataset-unrelease.bpmn",
          "processes/dataset-dashboard-sync.bpmn",
          "processes/dataset-dashboard-cleanup.bpmn");

  /** The NGSI-LD reconcile process; its timer cycle is set at deployment. */
  static final String RECONCILE_RESOURCE = "processes/ngsild-reconcile.bpmn";

  /** Default of {@code ngsild.reconcile.interval}. */
  public static final Duration RECONCILE_INTERVAL_DEFAULT = Duration.ofMinutes(5);

  private static final String RECONCILE_CYCLE_PLACEHOLDER = "@NGSILD_RECONCILE_CYCLE@";

  private BpmnProcessDeployer() {}

  /**
   * Deploys the dataset saga processes only, without the timer-driven NGSI-LD reconcile process.
   * For tests that drive the sagas and must not see a repeating timer job.
   */
  public static void deploy(RepositoryService repositoryService) {
    deploy(repositoryService, null);
  }

  /**
   * Deploys all saga BPMN process definitions. Duplicate filtering is enabled, so Flowable creates
   * a new process version only when a resource's content has actually changed; redeploying
   * unchanged definitions is a no-op.
   *
   * <p>The timer cycle of the NGSI-LD reconcile process is written into its XML before the
   * deployment, so a changed interval changes the resource and Flowable deploys a new version,
   * which replaces the timer of the old one.
   *
   * @param repositoryService the Flowable repository service
   * @param reconcileInterval the interval of the NGSI-LD reconcile timer ({@code
   *     ngsild.reconcile.interval}); must be positive; null deploys no reconcile process
   */
  public static void deploy(RepositoryService repositoryService, Duration reconcileInterval) {
    if (reconcileInterval != null
        && (reconcileInterval.isNegative() || reconcileInterval.isZero())) {
      throw new IllegalArgumentException("ngsild.reconcile.interval must be a positive duration");
    }
    DeploymentBuilder deploymentBuilder =
        repositoryService
            .createDeployment()
            .name("config-adapter-saga-processes")
            .enableDuplicateFiltering();

    for (String resource : PROCESS_RESOURCES) {
      deploymentBuilder.addClasspathResource(resource);
    }
    if (reconcileInterval != null) {
      deploymentBuilder.addString(RECONCILE_RESOURCE, reconcileProcess(reconcileInterval));
    }

    Deployment deployment = deploymentBuilder.deploy();
    LOG.info(
        "Deployed {} BPMN saga processes (deployment ID: {})",
        PROCESS_RESOURCES.size() + (reconcileInterval == null ? 0 : 1),
        deployment.getId());
  }

  /** The reconcile process XML with a timer that repeats every {@code interval}, without end. */
  static String reconcileProcess(Duration interval) {
    try (InputStream in = BpmnProcessDeployer.class.getResourceAsStream("/" + RECONCILE_RESOURCE)) {
      if (in == null) {
        throw new IllegalStateException("Missing classpath resource " + RECONCILE_RESOURCE);
      }
      String xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      return xml.replace(RECONCILE_CYCLE_PLACEHOLDER, "R/" + interval);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
