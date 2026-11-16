/**
 * <p>This work and the accompanying materials are made available under the terms of the European Union Public License (EU-PL) 1.2 which is available at https://joinup.ec.europa.eu/collection/eupl/eupl-text-eupl-12
 *
 * <p>SPDX-License-Identifier: EUPL-1.2
 *
 * <p>This project doesn't require a CLA (Contributor License Agreement). The copyright belongs to all the individual contributors:
 * Copyright (c) 2026 Civitas Connect e. V. and others.
 *
 */
package de.civitascore.configadapter.ngsild;

import java.util.List;
import java.util.Map;

/**
 * Whether a user context grants {@code DATASET_PAYLOAD_READ} on a dataset, with the rules of the
 * OPA policy {@code permission_eval.rego} for a DATASET resource: an Assignment that carries the
 * Permission and has no scope, the Platform scope ({@code TENANT}), the scope of the dataset, or
 * the scope of the Data pool of the dataset. The policy tests check the same cases ({@code
 * authz/rego/cases/payload-read-cases.json}).
 */
final class PayloadReadRights {

  static final String PERMISSION = "DATASET_PAYLOAD_READ";

  private PayloadReadRights() {}

  static boolean granted(Map<String, Object> userContext, String datasetId, String poolId) {
    for (Object group : list(userContext.get("groups"))) {
      if (!(group instanceof Map<?, ?> groupMap)) {
        continue;
      }
      for (Object assignment : list(groupMap.get("assignments"))) {
        if (assignment instanceof Map<?, ?> map
            && list(map.get("permissions")).contains(PERMISSION)
            && inScope(map.get("scopeType"), map.get("scopeId"), datasetId, poolId)) {
          return true;
        }
      }
    }
    return false;
  }

  private static boolean inScope(
      Object scopeType, Object scopeId, String datasetId, String poolId) {
    if (scopeType == null || "TENANT".equals(scopeType)) {
      return true;
    }
    if (!(scopeId instanceof String id)) {
      return false;
    }
    return "DATASET".equals(scopeType) && id.equals(datasetId)
        || "DATAPOOL".equals(scopeType) && id.equals(poolId);
  }

  private static List<?> list(Object value) {
    return value instanceof List<?> list ? list : List.of();
  }
}
