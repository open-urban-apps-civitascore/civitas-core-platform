-- Every existing version has the source OWN, so each data structure becomes CUSTOM.
ALTER TABLE data_structures ADD COLUMN type VARCHAR(50) NOT NULL DEFAULT 'CUSTOM';
ALTER TABLE data_structure_versions DROP COLUMN data_structure_version_source;
