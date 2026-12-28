-- Journal of package installs: one row for each install, the use case, and one line for each
-- artifact that the install created.
--
-- A line names its artifact by id and URN, not by a foreign key. The journal is a record of what
-- happened, so it must stay when a user deletes an artifact that it names. A foreign key would
-- block the deletion or delete the line together with the artifact.
--
-- A line of a Data structure also has the id of the version that the install created. A new version
-- can get the number and the URN of a deleted one, so only the id identifies the version.
--
-- An uninstall removes the artifacts of a use case and keeps its record. The record gets the time
-- of the uninstall in uninstalled_at.
--
-- A use case keeps the Data pool of the Data sources and of the Dataset that the install created.
-- A package without Data sources and without a Dataset has no Data pool, and the use case keeps
-- null. The column datapool_id has no foreign key, for the same reason as the lines of the journal:
-- the record must stay when a user deletes the Data pool.

CREATE TABLE use_cases
(
    id              UUID                        NOT NULL,
    created_at      TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    modified_at     TIMESTAMP WITHOUT TIME ZONE,
    created_by      UUID,
    modified_by     UUID,
    package_id      VARCHAR(255)                NOT NULL,
    package_version VARCHAR(255),
    uninstalled_at  TIMESTAMP WITHOUT TIME ZONE,
    datapool_id     UUID,
    CONSTRAINT pk_use_cases PRIMARY KEY (id)
);

CREATE TABLE use_case_artifacts
(
    id              UUID                        NOT NULL,
    created_at      TIMESTAMP WITHOUT TIME ZONE NOT NULL,
    modified_at     TIMESTAMP WITHOUT TIME ZONE,
    created_by      UUID,
    modified_by     UUID,
    use_case_id     UUID                        NOT NULL,
    position        INTEGER                     NOT NULL,
    artifact_type   VARCHAR(32)                 NOT NULL,
    name            VARCHAR(255),
    shell_id        UUID,
    version_id      UUID,
    urn             VARCHAR(1024),
    versioned_urn   VARCHAR(1024),
    origin          VARCHAR(1024),
    CONSTRAINT pk_use_case_artifacts PRIMARY KEY (id),
    CONSTRAINT fk_use_case_artifacts_on_use_case FOREIGN KEY (use_case_id) REFERENCES use_cases (id)
);

CREATE INDEX idx_use_case_artifacts_use_case ON use_case_artifacts (use_case_id);

-- A Data pool has only one active use case of a package. An instance has only one active use case
-- of a package without a Data pool. A package without an active use case can be installed again,
-- so the index covers only the active use cases. A unique index treats two nulls as different
-- values, so COALESCE gives all use cases without a Data pool the same value. The install checks
-- this first. Two installs of one package that run at the same time can both pass the check; the
-- index stops the second one.
CREATE UNIQUE INDEX uq_use_cases_active_package_datapool
    ON use_cases (package_id, COALESCE(datapool_id, '00000000-0000-0000-0000-000000000000'::uuid))
    WHERE uninstalled_at IS NULL;
