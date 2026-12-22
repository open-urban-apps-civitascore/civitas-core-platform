package de.civitascore.portal.model.entity;

import de.civitascore.portal.model.embedded.DataSinkState;
import de.civitascore.portal.model.entity.base.DataSetOwnedEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.HashSet;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

/**
 * A table of a POSTGIS {@link DataSink}. Its Data structure version is in the storage's Model Forge
 * configuration; this row holds the state of the table and its name. The tables of a Dataset share
 * one PostGIS schema, so a name is unique in the Dataset.
 */
@Entity
@Table(name = "data_sink_tables")
@Getter
@Setter
public class DataSinkTable extends DataSetOwnedEntity {

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "data_sink_id", nullable = false)
  @NotNull private DataSink dataSink;

  /** Fixed once the table is provisioned: a release creates a table and never renames it. */
  @NotBlank @Column(name = "name", nullable = false, length = 63)
  private String name;

  /** Set by a completed provisioning saga and never reset. */
  @Column(name = "provisioned", nullable = false)
  private boolean provisioned = false;

  @Enumerated(EnumType.STRING)
  @Column(name = "state", nullable = false, length = 32)
  @Setter(AccessLevel.NONE)
  @NotNull private DataSinkState state = DataSinkState.ACTIVE;

  /** A Layer's {@code data_sink_table_id} is non-null, so layers cannot outlive their table. */
  @OneToMany(
      mappedBy = "table",
      fetch = FetchType.LAZY,
      cascade = CascadeType.ALL,
      orphanRemoval = true)
  @Setter(AccessLevel.NONE)
  private Set<Layer> layers = new HashSet<>();

  public boolean isActive() {
    return state == DataSinkState.ACTIVE;
  }

  /** Keeps the row, and with it the name, until the next release drops the table. */
  public void markPendingUnprovision() {
    state = DataSinkState.PENDING_UNPROVISION;
  }
}
