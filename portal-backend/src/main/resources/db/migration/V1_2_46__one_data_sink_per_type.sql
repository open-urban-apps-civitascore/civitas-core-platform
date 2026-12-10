-- Every Layer shows a table, and a Dataset has one Data sink per type.
ALTER TABLE layers
    ALTER COLUMN data_sink_table_id SET NOT NULL,
    ADD CONSTRAINT uk_layers_data_sink_table_layer_name UNIQUE (data_sink_table_id, layer_name);
CREATE INDEX idx_layers_data_sink_table ON layers (data_sink_table_id);
-- Drops fk_layers_on_datasink, uk_layers_datasink_layer_name and idx_layers_datasink with it.
ALTER TABLE layers DROP COLUMN datasink_id;

-- A table that waits for its drop is a data_sink_tables row.
ALTER TABLE data_sinks
    DROP CONSTRAINT ck_data_sinks_unprovision_table_pending,
    DROP COLUMN unprovision_table_name;

-- A Dataset has one Data storage per type. A storage that waits for its removal counts: its
-- physical resources belong to the Dataset until the release removes them.
CREATE UNIQUE INDEX uk_data_sinks_dataset_type ON data_sinks (dataset_id, data_sink_type);
