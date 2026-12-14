package de.civitascore.authz.repository.model.dto;

import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * DTO describing the authorization-relevant attributes of a single dataset.
 *
 * <p>Returned by the {@code /api/v1/dataset-pool/{datasetId}} endpoint and consumed by OPA. It
 * answers the dataset's pool membership and public-read state in one round-trip:
 *
 * <ul>
 *   <li>{@link #poolId} — the datapool the dataset belongs to (Epic 1 union inheritance: a
 *       DATAPOOL-scoped grant applies to every dataset in that pool). {@code null} when the dataset
 *       is not assigned to any pool.
 *   <li>{@link #openDataAccess} — whether the dataset is flagged for open data access, i.e. anyone
 *       (including anonymous callers) may read its <b>payload</b> (ABAC, see OPA open_data policy).
 *       Open data is payload-only; metadata/discovery stay authenticated. Never {@code null} —
 *       defaults to {@code false} (secure default).
 *   <li>{@link #status} — the lifecycle status of the dataset ({@code DRAFT}, {@code READY}, {@code
 *       AVAILABLE}). OPA requires DATASET_RELEASE as well to move an AVAILABLE dataset to another
 *       pool. The NGSI-LD reconciliation of the config adapter resumes subscriptions only of
 *       released datasets.
 *   <li>{@link #subscriptionsEnabled} — {@code true} when the NGSI_LD named API of the dataset has
 *       "Enable subscriptions" on (AC-55, AC-56). Read by the NGSI-LD reconciliation of the config
 *       adapter: when it is {@code false}, it deletes the subscriptions of the dataset. Never
 *       {@code null}; {@code false} without such an API (secure default).
 *   <li>{@link #ngsiLdSlug} and {@link #notificationAllowlist} — the slug and the allowlist of
 *       notification targets of the NGSI_LD named API, or {@code null} without one. Read by the
 *       NGSI-LD reconciliation: it deletes the subscriptions of another API and those whose target
 *       the allowlist no longer allows. OPA ignores them.
 *   <li>{@link #sagaInFlight} — whether a saga of the dataset runs. Read by the NGSI-LD
 *       reconciliation, which keeps the {@code @context} folder of the dataset until the saga has
 *       ended. OPA ignores it.
 *   <li>{@link #available} — whether the dataset is released and available. Anonymous dashboard
 *       access requires this in addition to the open-data flag.
 * </ul>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DatasetPoolResponse {
  private UUID datasetId;
  private UUID poolId;
  private String schemaName;
  private boolean openDataAccess;
  private boolean available;
  private String status;
  private boolean subscriptionsEnabled;
  private String ngsiLdSlug;
  private List<String> notificationAllowlist;
  private boolean sagaInFlight;
}
