-- A Data storage has a name and an optional description. Existing storages get the name of their type.
ALTER TABLE data_sinks
    ADD COLUMN name        VARCHAR(255),
    ADD COLUMN description TEXT;

UPDATE data_sinks
SET name = CASE data_sink_type
               WHEN 'POSTGIS' THEN 'Geodaten-Speicher'
               WHEN 'FROST' THEN 'Sensordaten-Speicher'
               WHEN 'NGSI_LD' THEN 'NGSI-LD-Speicher'
    END;

ALTER TABLE data_sinks
    ALTER COLUMN name SET NOT NULL;
