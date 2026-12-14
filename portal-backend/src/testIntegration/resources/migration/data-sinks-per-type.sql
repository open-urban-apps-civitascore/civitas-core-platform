-- Rows in the shape before V1_2_38: a Dataset can hold several Data sinks of one type, each with its own
-- Model Forge configuration; a POSTGIS sink holds one table.

INSERT INTO model_forge.artifact (id, logical_urn, artifact_type, name, current_version, created_at, updated_at)
VALUES ('a1000000-0000-4000-8000-000000000001', 'urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000001', 'element', 'Weather reading', '1.0.0', now(), now()),
       ('a1000000-0000-4000-8000-000000000002', 'urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000002', 'element', 'Parking spot', '1.0.0', now(), now());

INSERT INTO model_forge.artifact_version (id, artifact_id, version, primary_format, created_at)
VALUES ('b1000000-0000-4000-8000-000000000001', 'a1000000-0000-4000-8000-000000000001', '1.0.0', 'jsonschema', now()),
       ('b1000000-0000-4000-8000-000000000002', 'a1000000-0000-4000-8000-000000000002', '1.0.0', 'jsonschema', now());

INSERT INTO model_forge.artifact_representation (id, version_id, format, content_type, content_jsonb, content_hash, created_at)
VALUES ('c1000000-0000-4000-8000-000000000001', 'b1000000-0000-4000-8000-000000000001', 'jsonschema', 'application/json',
        '{"$id": "urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000001", "type": "object"}', 'fixture', now()),
       ('c1000000-0000-4000-8000-000000000002', 'b1000000-0000-4000-8000-000000000002', 'jsonschema', 'application/json',
        '{"$id": "urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000002", "type": "object"}', 'fixture', now());

-- Dataset A: two active POSTGIS sinks (t1 provisioned, t2 not), one POSTGIS sink that waits for the
-- drop of t0, two FROST sinks and three NGSI_LD sinks, two of them with the same entity type. The
-- oldest active sink of each type survives.
INSERT INTO datasets (id, name, created_at)
VALUES ('50000000-0000-4000-8000-000000000001', 'City sensors', now());

INSERT INTO data_sinks (id, created_at, data_sink_type, dataset_id, provisioned, state,
                        configuration_logical_urn, configuration_urn, unprovision_table_name)
VALUES ('51000000-0000-4000-8000-000000000003', now() - interval '10 hours', 'POSTGIS',
        '50000000-0000-4000-8000-000000000001', true, 'PENDING_UNPROVISION', NULL, NULL, 't0'),
       ('51000000-0000-4000-8000-000000000001', now() - interval '6 hours', 'POSTGIS',
        '50000000-0000-4000-8000-000000000001', true, 'ACTIVE',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001:1.0.0', NULL),
       ('51000000-0000-4000-8000-000000000002', now() - interval '5 hours', 'POSTGIS',
        '50000000-0000-4000-8000-000000000001', false, 'ACTIVE',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002', NULL),
       ('51000000-0000-4000-8000-000000000004', now() - interval '6 hours', 'FROST',
        '50000000-0000-4000-8000-000000000001', false, 'ACTIVE',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000004',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000004:1.0.0', NULL),
       ('51000000-0000-4000-8000-000000000005', now() - interval '5 hours', 'FROST',
        '50000000-0000-4000-8000-000000000001', true, 'ACTIVE',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000005',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000005:1.0.0', NULL),
       ('51000000-0000-4000-8000-000000000006', now() - interval '6 hours', 'NGSI_LD',
        '50000000-0000-4000-8000-000000000001', false, 'ACTIVE',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000006',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000006:1.0.0', NULL),
       ('51000000-0000-4000-8000-000000000007', now() - interval '5 hours', 'NGSI_LD',
        '50000000-0000-4000-8000-000000000001', false, 'ACTIVE',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000007',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000007:1.0.0', NULL),
       ('51000000-0000-4000-8000-000000000009', now() - interval '4 hours', 'NGSI_LD',
        '50000000-0000-4000-8000-000000000001', true, 'ACTIVE',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000009',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000009:1.0.0', NULL);

INSERT INTO layers (id, created_at, dataset_id, datasink_id, layer_name)
VALUES ('53000000-0000-4000-8000-000000000001', now(), '50000000-0000-4000-8000-000000000001',
        '51000000-0000-4000-8000-000000000001', 'layer_t1'),
       ('53000000-0000-4000-8000-000000000002', now(), '50000000-0000-4000-8000-000000000001',
        '51000000-0000-4000-8000-000000000002', 'layer_t2');

INSERT INTO pipelines (id, name, created_at, dataset_id, model_logical_urn)
VALUES ('52000000-0000-4000-8000-000000000001', 'Weather import', now(), '50000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:pipeline:common:52000000-0000-4000-8000-000000000001'),
       ('52000000-0000-4000-8000-000000000002', 'Parking import', now(), '50000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:pipeline:common:52000000-0000-4000-8000-000000000002');

INSERT INTO pipeline_data_sinks (pipeline_id, data_sink_id)
VALUES ('52000000-0000-4000-8000-000000000001', '51000000-0000-4000-8000-000000000001'),
       ('52000000-0000-4000-8000-000000000001', '51000000-0000-4000-8000-000000000002'),
       ('52000000-0000-4000-8000-000000000001', '51000000-0000-4000-8000-000000000005'),
       ('52000000-0000-4000-8000-000000000001', '51000000-0000-4000-8000-000000000006'),
       ('52000000-0000-4000-8000-000000000002', '51000000-0000-4000-8000-000000000002'),
       ('52000000-0000-4000-8000-000000000002', '51000000-0000-4000-8000-000000000004'),
       ('52000000-0000-4000-8000-000000000002', '51000000-0000-4000-8000-000000000007');

-- Dataset B: one POSTGIS sink.
INSERT INTO datasets (id, name, created_at)
VALUES ('60000000-0000-4000-8000-000000000001', 'Roads', now());

INSERT INTO data_sinks (id, created_at, data_sink_type, dataset_id, provisioned, state,
                        configuration_logical_urn, configuration_urn)
VALUES ('61000000-0000-4000-8000-000000000001', now(), 'POSTGIS',
        '60000000-0000-4000-8000-000000000001', true, 'ACTIVE',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000008',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000008:1.0.0');

INSERT INTO layers (id, created_at, dataset_id, datasink_id, layer_name)
VALUES ('63000000-0000-4000-8000-000000000001', now(), '60000000-0000-4000-8000-000000000001',
        '61000000-0000-4000-8000-000000000001', 'roads_layer');

-- Data sink configurations.
INSERT INTO model_forge.artifact (id, logical_urn, artifact_type, name, current_version, created_at, updated_at)
VALUES ('a2000000-0000-4000-8000-000000000001', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001', 'datasink', 'pg1', '1.0.0', now(), now()),
       ('a2000000-0000-4000-8000-000000000002', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002', 'datasink', 'pg2', '1.0.0', now(), now()),
       ('a2000000-0000-4000-8000-000000000004', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000004', 'datasink', 'fr1', '1.0.0', now(), now()),
       ('a2000000-0000-4000-8000-000000000005', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000005', 'datasink', 'fr2', '1.0.0', now(), now()),
       ('a2000000-0000-4000-8000-000000000006', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000006', 'datasink', 'ng1', '1.0.0', now(), now()),
       ('a2000000-0000-4000-8000-000000000007', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000007', 'datasink', 'ng2', '1.0.0', now(), now()),
       ('a2000000-0000-4000-8000-000000000008', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000008', 'datasink', 'roads', '1.0.0', now(), now()),
       ('a2000000-0000-4000-8000-000000000009', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000009', 'datasink', 'ng3', '1.0.0', now(), now()),
       -- The definition of the removed sink stays because a sink node still names it.
       ('a2000000-0000-4000-8000-000000000003', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000003', 'datasink', 't0', '1.0.0', now(), now());

INSERT INTO model_forge.artifact_version (id, artifact_id, version, primary_format, created_at)
VALUES ('b2000000-0000-4000-8000-000000000001', 'a2000000-0000-4000-8000-000000000001', '1.0.0', 'core-json', now()),
       ('b2000000-0000-4000-8000-000000000002', 'a2000000-0000-4000-8000-000000000002', '1.0.0', 'core-json', now()),
       ('b2000000-0000-4000-8000-000000000004', 'a2000000-0000-4000-8000-000000000004', '1.0.0', 'core-json', now()),
       ('b2000000-0000-4000-8000-000000000005', 'a2000000-0000-4000-8000-000000000005', '1.0.0', 'core-json', now()),
       ('b2000000-0000-4000-8000-000000000006', 'a2000000-0000-4000-8000-000000000006', '1.0.0', 'core-json', now()),
       ('b2000000-0000-4000-8000-000000000007', 'a2000000-0000-4000-8000-000000000007', '1.0.0', 'core-json', now()),
       ('b2000000-0000-4000-8000-000000000008', 'a2000000-0000-4000-8000-000000000008', '1.0.0', 'core-json', now()),
       ('b2000000-0000-4000-8000-000000000009', 'a2000000-0000-4000-8000-000000000009', '1.0.0', 'core-json', now()),
       ('b2000000-0000-4000-8000-000000000003', 'a2000000-0000-4000-8000-000000000003', '1.0.0', 'core-json', now());

INSERT INTO model_forge.artifact_representation (id, version_id, format, content_type, content_jsonb, content_hash, created_at)
VALUES ('c2000000-0000-4000-8000-000000000001', 'b2000000-0000-4000-8000-000000000001', 'core-json', 'application/json',
        '{"$schema": "https://civitasconnect.digital/core/datasink/v1", "connectionType": "postgis", "tableName": "t1", "element": "urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000001:1.0.0"}',
        'fixture', now()),
       ('c2000000-0000-4000-8000-000000000002', 'b2000000-0000-4000-8000-000000000002', 'core-json', 'application/json',
        '{"connectionType": "postgis", "tableName": "t2", "element": "urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000002:1.0.0"}',
        'fixture', now()),
       ('c2000000-0000-4000-8000-000000000004', 'b2000000-0000-4000-8000-000000000004', 'core-json', 'application/json',
        '{"connectionType": "frost", "port": "Things"}',
        'fixture', now()),
       ('c2000000-0000-4000-8000-000000000005', 'b2000000-0000-4000-8000-000000000005', 'core-json', 'application/json',
        '{"connectionType": "frost", "port": "Observations", "element": "urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000001:1.0.0"}',
        'fixture', now()),
       ('c2000000-0000-4000-8000-000000000006', 'b2000000-0000-4000-8000-000000000006', 'core-json', 'application/json',
        '{"connectionType": "ngsi_ld", "element": "urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000001:1.0.0", "entityType": "WeatherObserved"}',
        'fixture', now()),
       ('c2000000-0000-4000-8000-000000000007', 'b2000000-0000-4000-8000-000000000007', 'core-json', 'application/json',
        '{"connectionType": "ngsi_ld", "element": "urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000002:1.0.0", "entityType": "ParkingSpot"}',
        'fixture', now()),
       ('c2000000-0000-4000-8000-000000000008', 'b2000000-0000-4000-8000-000000000008', 'core-json', 'application/json',
        '{"connectionType": "postgis", "tableName": "roads", "element": "urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000001:1.0.0"}',
        'fixture', now()),
       ('c2000000-0000-4000-8000-000000000009', 'b2000000-0000-4000-8000-000000000009', 'core-json', 'application/json',
        '{"connectionType": "ngsi_ld", "element": "urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000001:1.0.0", "entityType": "WeatherObserved"}',
        'fixture', now());

INSERT INTO model_forge.artifact_reference (id, from_version_id, target_urn, target_artifact_id, target_version_id, reference_type, reference_name, sort_order, created_at)
VALUES ('d2000000-0000-4000-8000-000000000001', 'b2000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:element:common:70000000-0000-4000-8000-000000000001:1.0.0',
        'a1000000-0000-4000-8000-000000000001', 'b1000000-0000-4000-8000-000000000001',
        'datasink-element', NULL, 0, now());

-- Pipelines that pin the sinks of Dataset A. Both write into t2.
INSERT INTO model_forge.artifact (id, logical_urn, artifact_type, name, current_version, created_at, updated_at)
VALUES ('a3000000-0000-4000-8000-000000000001', 'urn:core:platform:civitas:pipeline:common:52000000-0000-4000-8000-000000000001', 'pipeline', 'Weather import', '1.0.0', now(), now()),
       ('a3000000-0000-4000-8000-000000000002', 'urn:core:platform:civitas:pipeline:common:52000000-0000-4000-8000-000000000002', 'pipeline', 'Parking import', '1.0.0', now(), now());

INSERT INTO model_forge.artifact_version (id, artifact_id, version, primary_format, created_at)
VALUES ('b3000000-0000-4000-8000-000000000001', 'a3000000-0000-4000-8000-000000000001', '1.0.0', 'core-json', now()),
       ('b3000000-0000-4000-8000-000000000002', 'a3000000-0000-4000-8000-000000000002', '1.0.0', 'core-json', now());

INSERT INTO model_forge.artifact_representation (id, version_id, format, content_type, content_jsonb, content_hash, created_at)
VALUES ('c3000000-0000-4000-8000-000000000001', 'b3000000-0000-4000-8000-000000000001', 'core-json', 'application/json',
        '{"nodes": [{"id": "src", "kind": "source", "sourceRef": "urn:core:platform:civitas:datasource:common:80000000-0000-4000-8000-000000000001:latest"},
                    {"id": "toT1", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001:1.0.0"},
                    {"id": "toT2", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002:1.0.0"},
                    {"id": "toT0", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000003:1.0.0"},
                    {"id": "toObs", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000005:1.0.0"},
                    {"id": "toWeather", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000006:1.0.0"}],
          "edges": []}',
        'fixture', now()),
       ('c3000000-0000-4000-8000-000000000002', 'b3000000-0000-4000-8000-000000000002', 'core-json', 'application/json',
        '{"nodes": [{"id": "toThings", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000004:1.0.0"},
                    {"id": "toParking", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000007:1.0.0"},
                    {"id": "toT2", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002:1.0.0"}],
          "edges": []}',
        'fixture', now());

INSERT INTO model_forge.artifact_reference (id, from_version_id, target_urn, target_artifact_id, target_version_id, reference_type, reference_name, sort_order, created_at)
VALUES ('d3000000-0000-4000-8000-000000000001', 'b3000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:datasource:common:80000000-0000-4000-8000-000000000001:latest', NULL, NULL,
        'pipeline-node', 'source', 0, now()),
       ('d3000000-0000-4000-8000-000000000002', 'b3000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001:1.0.0',
        'a2000000-0000-4000-8000-000000000001', 'b2000000-0000-4000-8000-000000000001',
        'pipeline-node', 'sink', 1, now()),
       ('d3000000-0000-4000-8000-000000000003', 'b3000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002',
        'a2000000-0000-4000-8000-000000000002', 'b2000000-0000-4000-8000-000000000002',
        'pipeline-node', 'sink', 2, now()),
       ('d3000000-0000-4000-8000-000000000004', 'b3000000-0000-4000-8000-000000000002',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000004:1.0.0',
        'a2000000-0000-4000-8000-000000000004', 'b2000000-0000-4000-8000-000000000004',
        'pipeline-node', 'sink', 0, now());

-- The DataSet manifest of Dataset A lists every sink.
INSERT INTO model_forge.artifact (id, logical_urn, artifact_type, name, current_version, created_at, updated_at)
VALUES ('a4000000-0000-4000-8000-000000000001', 'urn:core:platform:civitas:dataset:common:50000000-0000-4000-8000-000000000001', 'dataset', 'City sensors', '1.0.0', now(), now());

INSERT INTO model_forge.artifact_version (id, artifact_id, version, primary_format, created_at)
VALUES ('b4000000-0000-4000-8000-000000000001', 'a4000000-0000-4000-8000-000000000001', '1.0.0', 'core-json', now());

INSERT INTO model_forge.artifact_representation (id, version_id, format, content_type, content_jsonb, content_hash, created_at)
VALUES ('c4000000-0000-4000-8000-000000000001', 'b4000000-0000-4000-8000-000000000001', 'core-json', 'application/json',
        '{"pipelineRefs": ["urn:core:platform:civitas:pipeline:common:52000000-0000-4000-8000-000000000001:1.0.0"],
          "dataSinkRefs": ["urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001",
                           "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002",
                           "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000004",
                           "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000005",
                           "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000006",
                           "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000007"]}',
        'fixture', now());

INSERT INTO model_forge.artifact_reference (id, from_version_id, target_urn, target_artifact_id, target_version_id, reference_type, reference_name, sort_order, created_at)
VALUES ('d4000000-0000-4000-8000-000000000001', 'b4000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:pipeline:common:52000000-0000-4000-8000-000000000001:1.0.0',
        'a3000000-0000-4000-8000-000000000001', 'b3000000-0000-4000-8000-000000000001',
        'dataset-ref', 'pipeline', 0, now()),
       ('d4000000-0000-4000-8000-000000000002', 'b4000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002',
        'a2000000-0000-4000-8000-000000000002', NULL,
        'dataset-ref', 'datasink', 1, now());

-- Dataset C: a FROST sink that waits for its removal and an active FROST sink with a Layer, and a
-- POSTGIS sink whose configuration is lost, with a Layer and a sink node that names it.
INSERT INTO datasets (id, name, created_at)
VALUES ('90000000-0000-4000-8000-000000000001', 'Lost configuration', now());

INSERT INTO data_sinks (id, created_at, data_sink_type, dataset_id, provisioned, state,
                        configuration_logical_urn, configuration_urn)
VALUES ('91000000-0000-4000-8000-000000000001', now() - interval '10 hours', 'FROST',
        '90000000-0000-4000-8000-000000000001', true, 'PENDING_UNPROVISION', NULL, NULL),
       ('91000000-0000-4000-8000-000000000002', now() - interval '5 hours', 'FROST',
        '90000000-0000-4000-8000-000000000001', false, 'ACTIVE', NULL, NULL),
       ('91000000-0000-4000-8000-000000000003', now(), 'POSTGIS',
        '90000000-0000-4000-8000-000000000001', false, 'ACTIVE',
        'urn:core:platform:civitas:datasink:common:91000000-0000-4000-8000-000000000003',
        'urn:core:platform:civitas:datasink:common:91000000-0000-4000-8000-000000000003:1.0.0');

INSERT INTO styles (id, created_at, dataset_id, name, sld_content)
VALUES ('94000000-0000-4000-8000-000000000001', now(), '90000000-0000-4000-8000-000000000001',
        'frost_style', '<StyledLayerDescriptor/>');

INSERT INTO layers (id, created_at, dataset_id, datasink_id, layer_name)
VALUES ('93000000-0000-4000-8000-000000000001', now(), '90000000-0000-4000-8000-000000000001',
        '91000000-0000-4000-8000-000000000002', 'frost_layer'),
       ('93000000-0000-4000-8000-000000000002', now(), '90000000-0000-4000-8000-000000000001',
        '91000000-0000-4000-8000-000000000003', 'lost_layer');

INSERT INTO layer_alternative_styles (layer_id, style_id)
VALUES ('93000000-0000-4000-8000-000000000001', '94000000-0000-4000-8000-000000000001');

INSERT INTO pipelines (id, name, created_at, dataset_id, model_logical_urn)
VALUES ('92000000-0000-4000-8000-000000000001', 'Lost import', now(), '90000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:pipeline:common:92000000-0000-4000-8000-000000000001');

INSERT INTO pipeline_data_sinks (pipeline_id, data_sink_id)
VALUES ('92000000-0000-4000-8000-000000000001', '91000000-0000-4000-8000-000000000003');

INSERT INTO model_forge.artifact (id, logical_urn, artifact_type, name, current_version, created_at, updated_at)
VALUES ('a5000000-0000-4000-8000-000000000001', 'urn:core:platform:civitas:pipeline:common:92000000-0000-4000-8000-000000000001', 'pipeline', 'Lost import', '1.0.0', now(), now());

INSERT INTO model_forge.artifact_version (id, artifact_id, version, primary_format, created_at)
VALUES ('b5000000-0000-4000-8000-000000000001', 'a5000000-0000-4000-8000-000000000001', '1.0.0', 'core-json', now());

INSERT INTO model_forge.artifact_representation (id, version_id, format, content_type, content_jsonb, content_hash, created_at)
VALUES ('c5000000-0000-4000-8000-000000000001', 'b5000000-0000-4000-8000-000000000001', 'core-json', 'application/json',
        '{"nodes": [{"id": "toLost", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:91000000-0000-4000-8000-000000000003:1.0.0"}],
          "edges": []}',
        'fixture', now());

-- Dataset D: both NGSI_LD sinks wait for their removal. The storage waits too and has no entity
-- type, so the next release removes the data of the Dataset in the context broker.
INSERT INTO datasets (id, name, created_at)
VALUES ('a0000000-0000-4000-8000-000000000001', 'Removed context', now());

INSERT INTO data_sinks (id, created_at, data_sink_type, dataset_id, provisioned, state,
                        configuration_logical_urn, configuration_urn, unprovision_table_name)
VALUES ('ab000000-0000-4000-8000-000000000001', now() - interval '2 hours', 'NGSI_LD',
        'a0000000-0000-4000-8000-000000000001', true, 'PENDING_UNPROVISION', NULL, NULL, NULL),
       ('ab000000-0000-4000-8000-000000000002', now() - interval '1 hours', 'NGSI_LD',
        'a0000000-0000-4000-8000-000000000001', true, 'PENDING_UNPROVISION', NULL, NULL, NULL);

-- A Pipeline of Dataset B whose sink node names a merged sink of Dataset A.
INSERT INTO pipelines (id, name, created_at, dataset_id, model_logical_urn)
VALUES ('62000000-0000-4000-8000-000000000001', 'Foreign import', now(), '60000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:pipeline:common:62000000-0000-4000-8000-000000000001');

INSERT INTO model_forge.artifact (id, logical_urn, artifact_type, name, current_version, created_at, updated_at)
VALUES ('a6000000-0000-4000-8000-000000000001', 'urn:core:platform:civitas:pipeline:common:62000000-0000-4000-8000-000000000001', 'pipeline', 'Foreign import', '1.0.0', now(), now());

INSERT INTO model_forge.artifact_version (id, artifact_id, version, primary_format, created_at)
VALUES ('b6000000-0000-4000-8000-000000000001', 'a6000000-0000-4000-8000-000000000001', '1.0.0', 'core-json', now());

INSERT INTO model_forge.artifact_representation (id, version_id, format, content_type, content_jsonb, content_hash, created_at)
VALUES ('c6000000-0000-4000-8000-000000000001', 'b6000000-0000-4000-8000-000000000001', 'core-json', 'application/json',
        '{"nodes": [{"id": "toForeign", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002:1.0.0"}],
          "edges": []}',
        'fixture', now());
