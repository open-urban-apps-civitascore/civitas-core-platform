/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.nifi.flow.stage.transform;

import static de.civitascore.configadapter.nifi.mapping.JsltMappingCompiler.FAILURE_ATTRIBUTE;

import de.civitascore.configadapter.exception.FatalAdapterException;
import de.civitascore.configadapter.nifi.flow.stage.BuildContext;
import de.civitascore.configadapter.nifi.flow.stage.Fragment;
import de.civitascore.configadapter.nifi.flow.stage.Processor;
import de.civitascore.configadapter.nifi.mapping.JsltMapping;
import de.civitascore.configadapter.nifi.mapping.JsltMappingCompiler;
import java.util.List;

/**
 * The mapping nodes of a Pipeline in a process group of their own. Each node is {@code
 * JSLTTransformJSON} → {@code PartitionRecord} → {@code RouteOnAttribute}: the expression maps
 * every record of the FlowFile and puts a marker record in place of each source record that fails,
 * and the two processors after it move the marker records to the {@code failed} port. The other
 * records stay together, so a message reaches the sink as one FlowFile.
 */
public final class JsltMappingGroup {

  /**
   * The friendly name of the JSON writer of {@code PartitionRecord}. It leaves out a field that a
   * record lacks, so the marker field of a failed record never reaches the mapped records.
   */
  public static final String RECORD_WRITER = "MappingJsonRecordSetWriter";

  private static final String GROUP_NAME = "Mapping";
  private static final String FAILED = "failed";

  private JsltMappingGroup() {}

  /**
   * The ports of the group.
   *
   * @param records the input port for the records to map
   * @param mapped the output port for the mapped records
   * @param failed the output port for the marker records and for FlowFiles a processor rejects
   */
  public record Ports(Processor records, Processor mapped, Processor failed) {}

  /**
   * Adds the group with one node per mapping, in flow order, to the context's process group.
   *
   * @param mappings the compiled mapping nodes; not empty
   */
  public static Ports build(BuildContext parent, List<JsltMapping> mappings)
      throws FatalAdapterException {
    BuildContext group = parent.childGroup(GROUP_NAME);
    Ports ports =
        new Ports(
            group.addPort(Fragment.INPUT_PORT, "records"),
            group.addPort(Fragment.OUTPUT_PORT, "mapped"),
            group.addPort(Fragment.OUTPUT_PORT, FAILED));
    Processor tail = ports.records();
    for (int index = 0; index < mappings.size(); index++) {
      tail = addNode(group, mappings.get(index), String.valueOf(index), tail, ports.failed());
    }
    group.addChainConnection(tail, ports.mapped());
    return ports;
  }

  private static Processor addNode(
      BuildContext group, JsltMapping mapping, String index, Processor upstream, Processor failed)
      throws FatalAdapterException {
    Processor transform = group.loadProcessor(Fragment.JSLT_TRANSFORM_JSON, "success", index);
    BuildContext.setProp(transform, "JSLT Transformation", mapping.expression());
    Processor partition = group.loadProcessor(Fragment.PARTITION_RECORD, "success", index);
    BuildContext.setProp(partition, FAILURE_ATTRIBUTE, "/" + JsltMappingCompiler.ERROR_FIELD);
    group.setControllerServiceProp(partition, "Record Writer", RECORD_WRITER);
    Processor route = group.loadProcessor(Fragment.ROUTE_ON_ATTRIBUTE, "unmatched", index);
    BuildContext.removeAutoTerminated(route, route.outRelationship());
    BuildContext.setExpression(route, FAILED, "${" + FAILURE_ATTRIBUTE + ":isEmpty():not()}");
    for (Processor processor : List.of(transform, partition, route)) {
      group.addProcessor(processor);
    }
    group.addChainConnection(upstream, transform);
    group.addChainConnection(transform, partition);
    group.addChainConnection(partition, route);
    group.routeFailure(transform, failed);
    group.routeFailure(partition, failed);
    group.addConnection(route, failed, FAILED);
    return route;
  }
}
