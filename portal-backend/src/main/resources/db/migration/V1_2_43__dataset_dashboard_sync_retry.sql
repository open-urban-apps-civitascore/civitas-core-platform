-- The scheduled retry of a failed dashboard sync (dashboard_access_stale). A change of the dataset,
-- of its dashboards or of the dashboard rights sets the attempt count back to 0.
ALTER TABLE datasets
    -- Failed dashboard syncs in a row. The retry stops after the limit.
    ADD COLUMN dashboard_sync_attempts        INTEGER NOT NULL DEFAULT 0,
    -- When the scheduled retry starts the next dashboard sync; null when no retry is planned.
    ADD COLUMN dashboard_sync_next_attempt_at TIMESTAMP WITHOUT TIME ZONE,
    -- Error text of the last failed dashboard sync; null after a successful one.
    ADD COLUMN dashboard_sync_error           TEXT;

-- The retry job reads the datasets whose retry is due.
CREATE INDEX idx_datasets_dashboard_sync_retry
    ON datasets (dashboard_sync_next_attempt_at)
    WHERE dashboard_access_stale;
