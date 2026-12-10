-- Dashboards of a dataset. The portal manages them; the dashboard saga step creates them in the dashboard service.
CREATE TABLE dashboards
(
    id                    UUID                        NOT NULL,
    created_at            TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    modified_at           TIMESTAMP WITHOUT TIME ZONE,
    created_by            UUID,
    modified_by           UUID,
    name                  VARCHAR(255)                NOT NULL,
    description           TEXT,
    dataset_id            UUID                        NOT NULL,
    -- Dashboard id in the dashboard service, set by the saga result.
    external_dashboard_id VARCHAR(255),
    active                BOOLEAN                     NOT NULL DEFAULT TRUE,
    -- CORE publication state; only CORE changes it in the dashboard service.
    released              BOOLEAN                     NOT NULL DEFAULT FALSE,
    standalone_mode       INTEGER                     NOT NULL DEFAULT 1 CHECK (standalone_mode BETWEEN 0 AND 3),
    show_filters          BOOLEAN                     NOT NULL DEFAULT TRUE,
    filter_expansion      VARCHAR(16)                 NOT NULL DEFAULT 'DEFAULT'
        CHECK (filter_expansion IN ('DEFAULT', 'COLLAPSED', 'EXPANDED')),
    -- Model Forge artifact of the dashboard.
    model_urn             VARCHAR(512),
    -- The last sync of this dashboard to the dashboard service failed.
    sync_failed           BOOLEAN                     NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_dashboards PRIMARY KEY (id),
    CONSTRAINT uk_dashboards_external_dashboard_id UNIQUE (external_dashboard_id),
    CONSTRAINT fk_dashboards_on_dataset FOREIGN KEY (dataset_id) REFERENCES datasets (id)
);

CREATE INDEX idx_dashboards_dataset_id ON dashboards (dataset_id);

ALTER TABLE datasets
    -- External ids of deleted dashboards that the next saga must remove from the dashboard service.
    ADD COLUMN deleted_dashboard_ids  TEXT[],
    -- A change of dashboard rights that an update saga must still bring to the dashboard service.
    ADD COLUMN dashboard_access_stale BOOLEAN NOT NULL DEFAULT FALSE,
    -- The static name of the dataset: its readable SQL schema (PostGIS views, FROST dataset schema,
    -- Trino, dashboard service). CORE generates it once and keeps it after a rename of the dataset.
    ADD COLUMN static_name            VARCHAR(63);

-- DATASET_DASHBOARD_WRITE is now DATASET_DASHBOARD_UPDATE (PermissionName). Carry the role grants
-- over to the new name, so that no role loses its dashboard rights.

-- When PermissionInitializer already created DATASET_DASHBOARD_UPDATE, move the role links from the
-- old permission to it and drop the old one.
INSERT INTO role_permissions (permission_id, role_id)
SELECT new_permission.id, role_permission.role_id
FROM role_permissions role_permission
         JOIN permissions old_permission
              ON old_permission.id = role_permission.permission_id
                  AND old_permission.name = 'DATASET_DASHBOARD_WRITE'
         JOIN permissions new_permission
              ON new_permission.name = 'DATASET_DASHBOARD_UPDATE'
                  AND new_permission.source = old_permission.source
ON CONFLICT DO NOTHING;

DELETE
FROM role_permissions
WHERE permission_id IN (SELECT old_permission.id
                        FROM permissions old_permission
                        WHERE old_permission.name = 'DATASET_DASHBOARD_WRITE'
                          AND EXISTS (SELECT 1
                                      FROM permissions new_permission
                                      WHERE new_permission.name = 'DATASET_DASHBOARD_UPDATE'
                                        AND new_permission.source = old_permission.source));

DELETE
FROM permissions old_permission
WHERE old_permission.name = 'DATASET_DASHBOARD_WRITE'
  AND EXISTS (SELECT 1
              FROM permissions new_permission
              WHERE new_permission.name = 'DATASET_DASHBOARD_UPDATE'
                AND new_permission.source = old_permission.source);

-- Otherwise rename in place; the role links stay attached to the same row.
UPDATE permissions
SET name = 'DATASET_DASHBOARD_UPDATE'
WHERE name = 'DATASET_DASHBOARD_WRITE';
