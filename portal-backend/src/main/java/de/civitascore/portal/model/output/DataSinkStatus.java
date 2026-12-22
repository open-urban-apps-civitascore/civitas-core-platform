package de.civitascore.portal.model.output;

import io.swagger.v3.oas.annotations.media.Schema;

/** The status of a Data storage or of one of its tables. */
@Schema(
    description =
        "CONFIGURED: the next release creates it. PROVISIONED: a release created it. "
            + "SCHEDULED_FOR_DELETION: the next release deletes it with its data; until then a "
            + "new Data storage of the same type, or a table of the same name, is rejected.")
public enum DataSinkStatus {
  CONFIGURED,
  PROVISIONED,
  SCHEDULED_FOR_DELETION
}
