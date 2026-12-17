package de.civitascore.portal.model.entity;

import de.civitascore.portal.model.entity.base.DataSetOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

/**
 * An entity type of an NGSI_LD {@link DataSink}. Its Data structure version is in the storage's
 * definition in Model Forge; this row holds the state of the entity type.
 */
@Entity
@Table(name = "data_sink_entity_types")
@Getter
@Setter
public class DataSinkEntityType extends DataSetOwnedEntity {

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "data_sink_id", nullable = false)
  @NotNull private DataSink dataSink;

  @NotBlank @Column(name = "entity_type", nullable = false, length = 63)
  private String entityType;

  /** Set by a completed provisioning saga and never reset. */
  @Column(name = "provisioned", nullable = false)
  private boolean provisioned = false;
}
