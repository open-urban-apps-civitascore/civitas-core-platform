package de.civitascore.portal.model.entity;

import de.civitascore.portal.model.embedded.DashboardFilterExpansion;
import de.civitascore.portal.model.entity.base.NamedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
 * The Dashboard model in Model Forge is authoritative for user-controlled configuration. This
 * platform row holds the engine binding and a compatibility projection for existing API and
 * authorization paths.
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
  @Column(name = "active", nullable = false)
  private boolean active = true;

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

  /** Standalone rendering mode included in the dashboard link. */
  @Builder.Default
  @Column(name = "standalone_mode", nullable = false)
  private int standaloneMode = 1;

  /** Whether the dashboard shows its filter bar. */
  @Builder.Default
  @Column(name = "show_filters", nullable = false)
  private boolean showFilters = true;

  /** Initial expanded/collapsed state of the dashboard filter bar. */
  @Builder.Default
  @Enumerated(EnumType.STRING)
  @Column(name = "filter_expansion", nullable = false, length = 16)
  private DashboardFilterExpansion filterExpansion = DashboardFilterExpansion.DEFAULT;
}
