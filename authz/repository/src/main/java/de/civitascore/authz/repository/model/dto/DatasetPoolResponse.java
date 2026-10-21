package de.civitascore.authz.repository.model.dto;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * DTO describing the authorization-relevant attributes of a single dataset.
 *
 * <p>Returned by the {@code /api/v1/dataset-pool/{datasetId}} endpoint and consumed by OPA. It
 * answers two questions in one round-trip:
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
 *       AVAILABLE}). Read by the NGSI-LD reconciliation of the config adapter, which resumes
 *       subscriptions only of released datasets. OPA ignores it.
 *   <li>{@link #subscriptionsEnabled} — {@code true} when at least one NGSI_LD named API of the
 *       dataset has "Enable subscriptions" on (AC-55, AC-56). Read by the NGSI-LD reconciliation of
 *       the config adapter: when it is {@code false}, the subscriptions of the dataset send no
 *       notifications. Never {@code null}; defaults to {@code false} (secure default).
 * </ul>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DatasetPoolResponse {
  private UUID poolId;
  private boolean openDataAccess;
  private String status;
  private boolean subscriptionsEnabled;
}
