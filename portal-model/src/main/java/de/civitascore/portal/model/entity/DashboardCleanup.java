package de.civitascore.portal.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Dashboard-service objects of a deleted dataset that a cleanup saga must still remove. The
 * optional dashboard step of a delete saga can fail; the dataset is deleted all the same, and this
 * row keeps its id and the dashboard-service ids of its dashboards until a cleanup saga succeeds.
 */
@Entity
@Table(name = "dashboard_cleanups")
@Getter
@Setter
@NoArgsConstructor
public class DashboardCleanup {

  /** Id of the deleted dataset. The dashboard service stamps its datasets with it. */
  @Id
  @Column(name = "dataset_id")
  private UUID datasetId;

  @Column(name = "external_dashboard_ids", columnDefinition = "text[]")
  private List<String> externalDashboardIds;

  /** Saga id of the cleanup saga in flight, or {@code null} when none runs. */
  @Column(name = "saga_id")
  private UUID sagaId;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "last_attempt_at")
  private Instant lastAttemptAt;
}
