package de.civitascore.portal.model.entity;

import de.civitascore.portal.model.embedded.DataSetStatus;
import de.civitascore.portal.model.embedded.PendingSagaType;
import de.civitascore.portal.model.entity.base.BaseDataEntity;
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
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/**
 * Represents a dataset with its lifecycle status, infrastructure references, and relationships to
 * {@link Pipeline Pipelines}.
 *
 * @see DataSetStatus
 */
@Entity
@Table(name = "datasets")
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
public class DataSet extends BaseDataEntity {

  /** Status of the dataset in its lifecycle. Default is DRAFT. */
  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  @Builder.Default
  private DataSetStatus dataSetStatus = DataSetStatus.DRAFT;

  @OneToMany(
      mappedBy = "dataSet",
      fetch = FetchType.LAZY,
      cascade = CascadeType.ALL,
      orphanRemoval = true)
  @Builder.Default
  private Set<Pipeline> pipelines = new HashSet<>();

  /**
   * Logical CORE URN of this DataSet's manifest artifact in Model Forge — the manifest its member
   * artifacts (Pipelines and, transitively, their sources/sinks/mappings/structures) are linked
   * into. Null until the manifest is created on dataset creation.
   */
  @Column(name = "manifest_logical_urn")
  private String manifestLogicalUrn;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "datapool_id")
  private DataPool dataPool;

  @Column(name = "open_data_access", nullable = false)
  @Builder.Default
  private Boolean openDataAccess = false;

  @Column(name = "project_id")
  private String projectId;

  @Column(name = "frost_base_url", length = 500)
  private String frostBaseUrl;

  /**
   * Name of the readable SQL schema (PostGIS view schema, FROST dataset schema) that Trino and the
   * dashboard service use for this dataset. Generated once from the dataset name and id when the
   * first saga runs, then stable: a rename of the dataset does not change it. Null until then.
   */
  @Column(name = "static_name", length = 63)
  private String staticName;

  @Column(name = "service_id")
  private String serviceId;

  @Column(name = "public_url", length = 500)
  private String publicUrl;

  /**
   * The slug of the NGSI_LD named API at the last release. It stays over an unrelease, so the next
   * release can tell that the API path changed.
   */
  @Column(name = "released_ngsild_slug", length = 32)
  private String releasedNgsiLdSlug;

  @Column(name = "pipeline_ids", columnDefinition = "text[]")
  private List<String> pipelineIds;

  /**
   * Ids of deleted dashboards that the dashboard service still has: the external id, or the CORE
   * dashboard id when CORE had no external id. The next release, update or delete saga removes
   * them; a successful dashboard sync clears the list. A dashboard deleted while no saga can run
   * (the dataset is not released) would else stay in the dashboard service forever.
   */
  @Column(name = "deleted_dashboard_ids", columnDefinition = "text[]")
  private List<String> deletedDashboardIds;

  /**
   * A change of dashboard rights has not reached the dashboard engine yet. An update saga brings it
   * there; while another saga runs, the flag waits for the end of that saga. After a failed sync, a
   * scheduled retry starts the next sync at {@link #dashboardSyncNextAttemptAt}.
   */
  @Column(name = "dashboard_access_stale", nullable = false)
  @Builder.Default
  private boolean dashboardAccessStale = false;

  /** Failed dashboard syncs in a row. The scheduled retry stops after its limit. */
  @Column(name = "dashboard_sync_attempts", nullable = false)
  @Builder.Default
  private int dashboardSyncAttempts = 0;

  /** When the scheduled retry starts the next dashboard sync; null when no retry is planned. */
  @Column(name = "dashboard_sync_next_attempt_at")
  private Instant dashboardSyncNextAttemptAt;

  /** Error text of the last failed dashboard sync; null after a successful one. */
  @Column(name = "dashboard_sync_error", columnDefinition = "text")
  private String dashboardSyncError;

  /**
   * Named API endpoints exposed by this dataset. Each entry produces one APISIX route after
   * release. Slug uniqueness within the dataset is enforced by a DB unique constraint.
   */
  @OneToMany(
      mappedBy = "dataSet",
      fetch = FetchType.LAZY,
      cascade = CascadeType.ALL,
      orphanRemoval = true)
  @Builder.Default
  private Set<NamedApi> namedApis = new HashSet<>();

  @OneToMany(
      mappedBy = "dataSet",
      fetch = FetchType.LAZY,
      cascade = CascadeType.ALL,
      orphanRemoval = true)
  @Setter(AccessLevel.NONE)
  @Builder.Default
  private Set<Layer> layers = new HashSet<>();

  @OneToMany(
      mappedBy = "dataSet",
      fetch = FetchType.LAZY,
      cascade = CascadeType.ALL,
      orphanRemoval = true)
  @Setter(AccessLevel.NONE)
  @Builder.Default
  private Set<Style> styles = new HashSet<>();

  @Enumerated(EnumType.STRING)
  @Column(name = "pending_saga_type", length = 30)
  private PendingSagaType pendingSagaType;

  /**
   * Whether a provisioning saga has completed for this dataset, so whatever sinks it carried at
   * release physically exist (PostGIS table / FROST project). Set on any provisioning saga's
   * completion regardless of which sinks the dataset has, and left untouched by unrelease — the
   * sinks survive it. (There is no reset path: the row is removed on DELETE-saga completion.)
   * Distinguishes "never released, nothing provisioned yet" from "infrastructure exists, holds
   * data" so a delete knows a teardown saga is required. It cannot be derived from the sink flags:
   * a release also deploys the pipelines, which need a teardown even when the dataset has no sink.
   */
  @Column(name = "provisioned", nullable = false)
  private boolean provisioned = false;

  @OneToMany(
      mappedBy = "dataset",
      fetch = FetchType.LAZY,
      cascade = CascadeType.ALL,
      orphanRemoval = true)
  @Setter(AccessLevel.NONE)
  @Builder.Default
  private Set<Assignment> assignments = new HashSet<>();

  /** {@inheritDoc} Links the assignment to this dataset by setting its scope. */
  @Override
  protected void linkAssignment(Assignment assignment) {
    assignment.setScope(this);
  }

  /**
   * Replaces the current pipelines with the provided collection, clearing then re-adding to satisfy
   * Hibernate orphan-removal semantics.
   *
   * @param newPipelines the new pipelines, or {@code null} to clear
   */
  public void setPipelines(Collection<Pipeline> newPipelines) {
    this.pipelines.clear();
    if (newPipelines != null) {
      this.pipelines.addAll(newPipelines);
    }
  }

  /**
   * Replaces the current named APIs with the provided collection, clearing then re-adding to
   * satisfy Hibernate orphan-removal semantics. Each entry's {@link NamedApi#getDataSet()} is set
   * to this dataset.
   *
   * @param newNamedApis the new named APIs, or {@code null} to clear
   */
  public void setNamedApis(Collection<NamedApi> newNamedApis) {
    this.namedApis.clear();
    if (newNamedApis != null) {
      newNamedApis.forEach(api -> api.setDataSet(this));
      this.namedApis.addAll(newNamedApis);
    }
  }

  /**
   * Replaces the current layers with the provided collection, clearing then re-adding to satisfy
   * Hibernate orphan-removal semantics.
   *
   * @param newLayers the new layers, or {@code null} to clear
   */
  public void setLayers(Collection<Layer> newLayers) {
    this.layers.clear();
    if (newLayers != null) {
      this.layers.addAll(newLayers);
    }
  }

  /**
   * Replaces the current styles with the provided collection, clearing then re-adding to satisfy
   * Hibernate orphan-removal semantics.
   *
   * @param newStyles the new styles, or {@code null} to clear
   */
  public void setStyles(Collection<Style> newStyles) {
    this.styles.clear();
    if (newStyles != null) {
      this.styles.addAll(newStyles);
    }
  }

  /**
   * Starts the retry of the dashboard sync again from zero, for a sync that a change of the
   * dataset, of its dashboards or of the dashboard rights starts. The last error text stays until a
   * sync succeeds.
   */
  public void resetDashboardSyncRetry() {
    this.dashboardSyncAttempts = 0;
    this.dashboardSyncNextAttemptAt = null;
  }

  /**
   * Clears the ingest and consumer-access infrastructure torn down by an unrelease: the pipeline
   * ids, the per-named-API {@code routeId}, and the APISIX access fields {@code serviceId} (the
   * per-dataset upstream, deleted by {@code DELETE_ROUTE}) and {@code publicUrl} (the gateway
   * endpoint, unreachable once the route is gone). The two data-holding sink references {@code
   * projectId} and {@code frostBaseUrl} are deliberately left intact — the FROST project survives
   * an unrelease and is reused on re-release. The named-API entries themselves are preserved (they
   * are user-authored). The {@code namedApis} collection must be initialized before this is called.
   */
  public void clearRouteAndPipelineInfrastructure() {
    this.pipelineIds = null;
    this.serviceId = null;
    this.publicUrl = null;
    this.namedApis.forEach(api -> api.setRouteId(null));
  }
}
