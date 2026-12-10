-- A Data sink is the Data storage of its Dataset for one type. A POSTGIS storage holds tables; the
-- name and Data structure version of each table are in the storage's Model Forge configuration,
-- the name and state are here.
CREATE TABLE data_sink_tables
(
    id           UUID                        NOT NULL,
    created_at   TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    modified_at  TIMESTAMP WITHOUT TIME ZONE,
    created_by   UUID,
    modified_by  UUID,
    dataset_id   UUID                        NOT NULL,
    data_sink_id UUID                        NOT NULL,
    name         VARCHAR(63)                 NOT NULL,
    provisioned  BOOLEAN                     NOT NULL DEFAULT FALSE,
    state        VARCHAR(32)                 NOT NULL DEFAULT 'ACTIVE',
    CONSTRAINT pk_data_sink_tables PRIMARY KEY (id),
    CONSTRAINT fk_data_sink_tables_on_dataset FOREIGN KEY (dataset_id) REFERENCES datasets (id),
    CONSTRAINT fk_data_sink_tables_on_data_sink FOREIGN KEY (data_sink_id) REFERENCES data_sinks (id) ON DELETE CASCADE,
    CONSTRAINT ck_data_sink_tables_state CHECK (state IN ('ACTIVE', 'PENDING_UNPROVISION')),
    CONSTRAINT ck_data_sink_tables_pending_provisioned CHECK (state = 'ACTIVE' OR provisioned)
);
CREATE INDEX idx_data_sink_tables_data_sink ON data_sink_tables (data_sink_id);
-- The Dataset's tables share one PostGIS schema, and PostgreSQL folds unquoted names to lower case.
-- A table that waits for its drop keeps its name until the release.
CREATE UNIQUE INDEX uk_data_sink_tables_dataset_name ON data_sink_tables (dataset_id, lower(name));

ALTER TABLE layers
    ADD COLUMN data_sink_table_id UUID,
    ADD CONSTRAINT fk_layers_on_data_sink_table FOREIGN KEY (data_sink_table_id) REFERENCES data_sink_tables (id);

-- An NGSI_LD storage holds entity types; the Data structure version of each is in the storage's
-- Model Forge configuration, its state is here.
CREATE TABLE data_sink_entity_types
(
    id           UUID                        NOT NULL,
    created_at   TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    modified_at  TIMESTAMP WITHOUT TIME ZONE,
    created_by   UUID,
    modified_by  UUID,
    dataset_id   UUID                        NOT NULL,
    data_sink_id UUID                        NOT NULL,
    entity_type  VARCHAR(63)                 NOT NULL,
    provisioned  BOOLEAN                     NOT NULL DEFAULT FALSE,
    CONSTRAINT pk_data_sink_entity_types PRIMARY KEY (id),
    CONSTRAINT fk_data_sink_entity_types_on_dataset FOREIGN KEY (dataset_id) REFERENCES datasets (id),
    CONSTRAINT fk_data_sink_entity_types_on_data_sink FOREIGN KEY (data_sink_id) REFERENCES data_sinks (id) ON DELETE CASCADE,
    CONSTRAINT uk_data_sink_entity_types_sink_type UNIQUE (data_sink_id, entity_type)
);
