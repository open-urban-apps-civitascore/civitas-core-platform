-- Dashboard-service objects of deleted datasets. The optional dashboard step of a delete saga can
-- fail; the dataset is deleted all the same. A row keeps what a cleanup saga must still remove and
-- goes when that saga succeeds.
CREATE TABLE dashboard_cleanups
(
    -- Id of the deleted dataset. The dashboard service stamps its datasets with it.
    dataset_id             UUID                        NOT NULL,
    -- Dashboard ids in the dashboard service of the dashboards of the deleted dataset.
    external_dashboard_ids TEXT[],
    -- Saga id of the cleanup saga in flight, or null when none runs.
    saga_id                UUID,
    created_at             TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    last_attempt_at        TIMESTAMP WITHOUT TIME ZONE,
    CONSTRAINT pk_dashboard_cleanups PRIMARY KEY (dataset_id)
);
