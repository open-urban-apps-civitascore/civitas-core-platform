package de.civitascore.portal.model.entity;

import de.civitascore.portal.model.entity.base.NamedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/**
 * A dashboard of a dataset. Like a Pipeline, the row is a thin shell: it keeps the name and the
 * description, what authorization needs (the dataset and {@code released}) and the engine binding
 * (the external id, the model URN and the sync state). The Dashboard model in Model Forge holds the
 * display options; only the model has them. The model also has copies of the name, the description
 * and {@code released}, which DashboardModelStore writes from this row in the same transaction. The
 * API and the visibility rule read these values from the row.
 */
@Entity
@Table(name = "dashboards")
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
public class Dashboard extends NamedEntity {

  @NotNull @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "dataset_id", nullable = false)
  private DataSet dataSet;

  /**
   * Null until the engine has materialised the dashboard: the platform creates the row first, and
   * the engine reports its id back asynchronously.
   */
  @Column(name = "external_dashboard_id")
  private String externalDashboardId;

  /** Logical CORE URN of the authoritative Dashboard model in Model Forge. */
  @Column(name = "model_urn", length = 512)
  private String modelUrn;

  @Builder.Default
  @Column(name = "sync_failed", nullable = false)
  private boolean syncFailed = false;

  /**
   * Whether the dashboard is published in the dashboard engine. CORE owns this state: only the
   * platform service account can change it in the dashboard service.
   */
  @Builder.Default
  @Column(name = "released", nullable = false)
  private boolean released = false;
}
