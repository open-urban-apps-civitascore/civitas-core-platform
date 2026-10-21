/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.model.dataset;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NgsiLdCoreTermsTest {

  @Test
  void knowsTheTermsOfTheCoreContext() {
    for (String term :
        new String[] {"Property", "Feature", "Subscription", "status", "description", "location"}) {
      assertTrue(NgsiLdCoreTerms.isCoreTerm(term), term);
    }
    for (String term : new String[] {"ParkingSpot", "temperature", "@vocab", "ngsi"}) {
      assertFalse(NgsiLdCoreTerms.isCoreTerm(term), term);
    }
  }

  @Test
  void reservesOnlyTheMembersOfEntitiesAndAttributes() {
    for (String name : new String[] {"value", "object", "observedAt", "unitCode", "datasetId"}) {
      assertTrue(NgsiLdCoreTerms.isReservedAttributeName(name), name);
    }
    for (String name : new String[] {"status", "description", "location", "temperature"}) {
      assertFalse(NgsiLdCoreTerms.isReservedAttributeName(name), name);
    }
  }

  @Test
  void knowsTheCoreTermsThatTheBrokerDoesNotDefine() {
    for (String name : new String[] {"lastN", "jsonldContext", "EntityMap", "splitEntities"}) {
      assertTrue(NgsiLdCoreTerms.isCoreTerm(name), name);
      assertTrue(NgsiLdCoreTerms.isNotInBrokerCore(name), name);
    }
    for (String name : new String[] {"name", "status", "location", "temperature"}) {
      assertFalse(NgsiLdCoreTerms.isNotInBrokerCore(name), name);
    }
  }
}
