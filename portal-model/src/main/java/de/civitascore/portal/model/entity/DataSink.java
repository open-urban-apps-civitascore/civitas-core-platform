package de.civitascore.portal.model.entity;

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.embedded.DataSinkType;
import de.civitascore.portal.model.entity.base.DataSetOwnedEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.HashSet;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;

/**
 * The Data storage of a {@link DataSet} for one {@link DataSinkType}; a Dataset has at most one per
 * type. Its definition lives in the Model Forge registry, pinned by {@link #configurationUrn}: for
 * {@link DataSinkType#POSTGIS} the name and Data structure version of each table, for {@link
 * DataSinkType#NGSI_LD} the Data structure version of each entity type, for FROST nothing but the
 * type. The state of each table is a {@link DataSinkTable}, of each entity type a {@link
 * DataSinkEntityType}.
 *
 * <p>Several Pipelines of the Dataset can write into the storage. A Pipeline is linked once it
 * declares the storage in its {@code dataSinkIds}; its sink nodes select a table, a port or an
 * entity type.
 *
 * @see DataSinkType
 */
@Entity
@Table(name = "data_sinks")
@Getter
@Setter
public class DataSink extends DataSetOwnedEntity {

  /**
   * The Pipelines that write into this DataSink. A list response reads the Pipelines of each
   * DataSink; the batch size loads them for many DataSinks in one query.
   */
  @ManyToMany(fetch = FetchType.LAZY)
  @BatchSize(size = 100)
  @JoinTable(
      name = "pipeline_data_sinks",
      joinColumns = @JoinColumn(name = "data_sink_id"),
      inverseJoinColumns = @JoinColumn(name = "pipeline_id"))
  @Setter(AccessLevel.NONE)
  private Set<Pipeline> pipelines = new HashSet<>();

  @NotBlank @Column(nullable = false)
  private String name;

  @Column(columnDefinition = "TEXT")
  private String description;

  @Enumerated(EnumType.STRING)
  @Column(name = "data_sink_type", nullable = false, length = 20)
  @NotNull private DataSinkType dataSinkType;

  /**
   * Logical CORE URN of this sink's configuration artifact in Model Forge. Null until a
   * configuration is stored.
   */
  @Column(name = "configuration_logical_urn")
  private String configurationLogicalUrn;

  /**
   * Versioned CORE URN pinning the current configuration document in Model Forge. Null while no
   * configuration is stored.
   */
  @Column(name = "configuration_urn")
  private String configurationUrn;

  /**
   * Set by a completed provisioning saga; the resource survives an unrelease. Only a release that
   * drops the last table of a POSTGIS storage resets it; tables and entity types have their own
   * flags.
   */
  @Column(name = "provisioned", nullable = false)
  private boolean provisioned = false;

  @Enumerated(EnumType.STRING)
  @Column(name = "state", nullable = false, length = 32)
  @Setter(AccessLevel.NONE)
  @NotNull private DataSinkState state = DataSinkState.ACTIVE;

  /** The tables of a POSTGIS storage; empty for every other type. */
  @OneToMany(
      mappedBy = "dataSink",
      fetch = FetchType.LAZY,
      cascade = CascadeType.ALL,
      orphanRemoval = true)
  @BatchSize(size = 100)
  @Setter(AccessLevel.NONE)
  private Set<DataSinkTable> tables = new HashSet<>();

  /** The entity types of an NGSI_LD storage; empty for every other type. */
  @OneToMany(
      mappedBy = "dataSink",
      fetch = FetchType.LAZY,
      cascade = CascadeType.ALL,
      orphanRemoval = true)
  @BatchSize(size = 100)
  @Setter(AccessLevel.NONE)
  private Set<DataSinkEntityType> entityTypes = new HashSet<>();

  public boolean isActive() {
    return state == DataSinkState.ACTIVE;
  }

  /**
   * Keeps only what the next release needs to remove the storage, and drops the link to its Model
   * Forge configuration, which would keep the Data structures of its tables and entity types in
   * use. Unprovisioned tables go at once; the caller deletes the configuration.
   */
  public void markPendingUnprovision() {
    state = DataSinkState.PENDING_UNPROVISION;
    tables.removeIf(table -> !table.isProvisioned());
    tables.forEach(DataSinkTable::markPendingUnprovision);
    configurationUrn = null;
    configurationLogicalUrn = null;
    pipelines.clear();
  }
}
