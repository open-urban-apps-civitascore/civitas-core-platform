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
import de.civitascore.nifi.frost.batch.RecordPlan;
import de.civitascore.nifi.frost.batch.SubRequest;

/** Checks whether FROST can resolve the FeatureOfInterest of an Observation. */
final class ObservationFeatureGate {

  private static final String FEATURE_OF_INTEREST = "FeatureOfInterest";
  private static final String MISSING_FEATURE =
      "Observation has no FeatureOfInterest, and none can be derived because the Datastream's"
          + " Thing has no GeoJSON Location. Provide a FeatureOfInterest or add a Location with"
          + " encodingType application/geo+json to the Thing.";

  private ObservationFeatureGate() {}

  /**
   * Removes a FeatureOfInterest that is not an object, for example an explicit null. FROST refuses
   * such a member, but derives a feature when the member is absent.
   */
  static void removeAbsentFeature(ObjectNode observation) {
    if (!observation.path(FEATURE_OF_INTEREST).isObject()) {
      observation.remove(FEATURE_OF_INTEREST);
    }
  }

  /**
   * Returns the request whose resolved entity permits the Observation write. An explicit feature
   * needs only the Datastream. Otherwise, FROST needs a GeoJSON Location of that Datastream's
   * Thing. A Thing without one is a data error, so the record fails and is not retried.
   */
  static String requiredRequest(
      ObjectNode observation,
      RecordPlan plan,
      String datastreamId,
      String locationCheckId,
      String observationEntity) {
    if (observation.path(FEATURE_OF_INTEREST).isObject()) {
      return datastreamId;
    }
    plan.preconditionLookup(
        observationEntity,
        locationCheckId,
        FrostUrls.positionOfThing(SubRequest.reference(plan.id(datastreamId))),
        SubRequest.ifResolved(plan.id(datastreamId)),
        MISSING_FEATURE);
    return locationCheckId;
  }
}
