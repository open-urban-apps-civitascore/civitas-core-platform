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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import de.civitascore.nifi.frost.batch.BatchMethod;
import de.civitascore.nifi.frost.batch.RecordPlan;
import de.civitascore.nifi.frost.batch.SubRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Upserts one Datastream under an existing Thing and appends the record's Observations.
 *
 * <p>A record with a complete create set creates the Datastream when the lookup misses. Only then
 * does the port look up the Thing, because only the create links it. A record with an incomplete
 * create set must not create a Datastream: its lookup is a parent lookup, and a miss is retried. A
 * record that carries only the two references changes nothing on the Datastream and sends no
 * update; its lookup alone confirms the target of the Observations. Observation writes wait until
 * the Datastream is resolved.
 *
 * <p>ThingTreePort receives a complete create set and does not have this reference-only mode; the
 * common body and nested-entity operations live in {@link DatastreamWriteSupport}.
 */
public final class DatastreamPort implements PortPlanner {

  private static final String THING = "thing";
  private static final String DATASTREAM = "ds";
  private static final String SENSOR = "sensor";
  private static final String OBSERVED_PROPERTY = "op";

  @Override
  public void plan(ObjectNode record, RecordPlan plan, String projectId) {
    String thingReference =
        ReferenceBlock.require(
            record,
            ReferenceBlock.PROPERTIES,
            ReferenceBlock.THING_REFERENCE,
            StaEntities.DATASTREAM);
    String datastreamReference =
        ReferenceBlock.require(
            record, ReferenceBlock.PROPERTIES, ReferenceBlock.REFERENCE, StaEntities.DATASTREAM);

    String lookup = FrostUrls.datastreamLookup(projectId, datastreamReference, thingReference);
    List<String> missingForCreate = missingForCreate(record);
    boolean creatable = missingForCreate.isEmpty();
    if (creatable) {
      plan.ownLookup(StaEntities.DATASTREAM, DATASTREAM, lookup);
      // Only the create needs the Thing. The Datastream lookup already filters by the Thing
      // reference and the project, so the Thing is looked up only when that lookup misses.
      plan.parentLookup(
          StaEntities.THING,
          THING,
          FrostUrls.thingLookup(projectId, thingReference),
          SubRequest.ifMissing(plan.id(DATASTREAM)),
          null);
    } else {
      plan.parentLookup(
          StaEntities.DATASTREAM,
          DATASTREAM,
          lookup,
          null,
          "Datastream does not exist; creation requires: " + String.join(", ", missingForCreate));
    }

    ObjectNode body = DatastreamWriteSupport.body(record, datastreamReference, thingReference);

    // A record with only the references and its Observations changes nothing on the Datastream,
    // so it sends no update. Its Datastream lookup alone confirms the target of the Observations.
    if (hasUpdateFields(body)) {
      plan.write(
          StaEntities.DATASTREAM,
          DATASTREAM + "-update",
          BatchMethod.PATCH,
          SubRequest.reference(plan.id(DATASTREAM)),
          SubRequest.ifResolved(plan.id(DATASTREAM)),
          body,
          true);
    }

    // These lookups use the Datastream lookup reference. Keep them before the create below, which
    // shares that reference: after the create the reference resolves to the created Datastream,
    // not to the result of the lookup. The Observation writes can then safely use the created
    // Datastream reference, just as ThingTreePort does.
    DatastreamWriteSupport.planNestedUpdate(
        record, DATASTREAM, StaEntities.SENSOR, StaEntities.SENSOR, SENSOR, plan, projectId);
    DatastreamWriteSupport.planNestedUpdate(
        record,
        DATASTREAM,
        StaEntities.OBSERVED_PROPERTY,
        StaEntities.OBSERVED_PROPERTY,
        OBSERVED_PROPERTY,
        plan,
        null);

    if (creatable) {
      ObjectNode created = body.deepCopy();
      StaEntities.link(created, StaEntities.THING, SubRequest.reference(plan.id(THING)));
      DatastreamWriteSupport.copyNested(record, created, StaEntities.SENSOR);
      DatastreamWriteSupport.copyNested(record, created, StaEntities.OBSERVED_PROPERTY);
      StaEntities.assignNestedToProject(created, projectId);
      plan.write(
          StaEntities.DATASTREAM,
          DATASTREAM,
          BatchMethod.POST,
          "Datastreams",
          SubRequest.ifMissing(plan.id(DATASTREAM)),
          created,
          true);
    }

    List<ObjectNode> observations =
        StaEntities.membersOf(record, "Observations", StaEntities.OBSERVATION);
    for (int index = 0; index < observations.size(); index++) {
      ObjectNode observation = observations.get(index).deepCopy();
      ObservationFeatureGate.removeAbsentFeature(observation);
      StaEntities.assignNestedToProject(observation, projectId);
      StaEntities.link(
          observation, StaEntities.DATASTREAM, SubRequest.reference(plan.id(DATASTREAM)));
      String observationId = "obs" + index;
      String gate =
          ObservationFeatureGate.requiredRequest(
              observation, plan, DATASTREAM, observationId + "-loc", StaEntities.OBSERVATION);
      plan.write(
          StaEntities.OBSERVATION,
          observationId,
          BatchMethod.POST,
          "Observations",
          SubRequest.ifResolved(plan.id(gate)),
          observation,
          true);
    }
  }

  /** Whether the body carries a Datastream field other than its two references. */
  private static boolean hasUpdateFields(ObjectNode body) {
    for (Map.Entry<String, JsonNode> field : body.properties()) {
      if (!ReferenceBlock.PROPERTIES.equals(field.getKey())) {
        return true;
      }
    }
    for (Map.Entry<String, JsonNode> field : body.path(ReferenceBlock.PROPERTIES).properties()) {
      String name = field.getKey();
      if (!ReferenceBlock.REFERENCE.equals(name) && !ReferenceBlock.THING_REFERENCE.equals(name)) {
        return true;
      }
    }
    return false;
  }

  private static List<String> missingForCreate(ObjectNode record) {
    List<String> missing = new ArrayList<>();
    for (String name : List.of("name", "description", "observationType")) {
      requireText(record, name, name, missing);
    }
    for (String name : List.of("name", "symbol", "definition")) {
      requireText(record.path("unitOfMeasurement"), name, "unitOfMeasurement." + name, missing);
    }
    for (String name : List.of("name", "description", "encodingType", "metadata")) {
      requireText(record.path("Sensor"), name, "Sensor." + name, missing);
    }
    for (String name : List.of("name", "definition", "description")) {
      requireText(record.path("ObservedProperty"), name, "ObservedProperty." + name, missing);
    }
    return missing;
  }

  private static void requireText(JsonNode parent, String name, String path, List<String> missing) {
    JsonNode value = parent.path(name);
    if (!value.isTextual() || value.asText().isBlank()) {
      missing.add(path);
    }
  }
}
