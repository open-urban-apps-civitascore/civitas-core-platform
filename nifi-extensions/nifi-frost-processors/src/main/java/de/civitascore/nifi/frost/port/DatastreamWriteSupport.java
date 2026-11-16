/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.nifi.frost.port;

import com.fasterxml.jackson.databind.node.ObjectNode;
import de.civitascore.nifi.frost.batch.BatchMethod;
import de.civitascore.nifi.frost.batch.RecordPlan;
import de.civitascore.nifi.frost.batch.SubRequest;

/** Shared Datastream body and nested-entity updates for the Datastream and ThingTree ports. */
final class DatastreamWriteSupport {

  private DatastreamWriteSupport() {}

  static ObjectNode body(ObjectNode datastream, String reference, String thingReference) {
    ObjectNode body = StaEntities.withoutNavigation(datastream);
    ReferenceBlock.write(body, ReferenceBlock.PROPERTIES, ReferenceBlock.REFERENCE, reference);
    ReferenceBlock.write(
        body, ReferenceBlock.PROPERTIES, ReferenceBlock.THING_REFERENCE, thingReference);
    return body;
  }

  static void copyNested(ObjectNode source, ObjectNode target, String navigation) {
    if (source.get(navigation) instanceof ObjectNode nested) {
      target.set(navigation, nested.deepCopy());
    }
  }

  static void planNestedUpdate(
      ObjectNode datastream,
      String datastreamId,
      String entity,
      String navigation,
      String lookupId,
      RecordPlan plan,
      String projectId) {
    if (!(datastream.get(navigation) instanceof ObjectNode nested)) {
      return;
    }
    ObjectNode body = StaEntities.withoutNavigation(nested);
    if (projectId != null) {
      StaEntities.assignToProject(body, projectId);
    }
    plan.ownLookup(
        entity,
        lookupId,
        FrostUrls.navigation(SubRequest.reference(plan.id(datastreamId)), navigation),
        SubRequest.ifResolved(plan.id(datastreamId)));
    plan.write(
        entity,
        lookupId + "-update",
        BatchMethod.PATCH,
        SubRequest.reference(plan.id(lookupId)),
        SubRequest.ifResolved(plan.id(lookupId)),
        body,
        false);
  }
}
