package de.civitascore.portal.model.embedded;

/**
 * The type of a {@link de.civitascore.portal.model.entity.DataSink}, the Data storage of a Dataset.
 * A Dataset has at most one Data storage per type, and every type can be the target of several
 * Pipelines of its Dataset.
 *
 * <ul>
 *   <li>POSTGIS – tables in the PostGIS schema of the Dataset; a sink node selects one table.
 *   <li>FROST – the FROST project of the Dataset; a sink node selects the port.
 *   <li>NGSI_LD – entity types in the broker tenant of the Dataset; a sink node selects one.
 * </ul>
 */
public enum DataSinkType {
  FROST,
  POSTGIS,
  NGSI_LD
}
