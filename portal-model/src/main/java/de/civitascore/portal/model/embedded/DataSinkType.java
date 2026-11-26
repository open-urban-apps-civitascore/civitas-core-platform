package de.civitascore.portal.model.embedded;

/**
 * Discriminator for a {@link de.civitascore.portal.model.entity.DataSink}, determining which
 * configuration shape is stored in the {@code configuration} JSONB column.
 *
 * <ul>
 *   <li>POSTGIS – writes to a PostGIS table; requires {@code tableName} and {@code
 *       dataStructureVersionId} in the configuration.
 *   <li>FROST – writes to a FROST SensorThings server; requires an empty configuration.
 *   <li>NGSI_LD – writes the entities of one NGSI-LD entity type to the context broker, in the
 *       broker tenant of the dataset; requires {@code element} and {@code entityType}.
 * </ul>
 */
public enum DataSinkType {
  FROST,
  POSTGIS,
  NGSI_LD;

  /**
   * Whether several Pipelines of a Dataset can write into one sink of this type. Only NGSI_LD: each
   * write is an upsert that changes only the attributes of the record, so Pipelines from different
   * Data sources can fill one entity. Every other type belongs to at most one Pipeline.
   */
  public boolean isSharedByPipelines() {
    return this == NGSI_LD;
  }
}
