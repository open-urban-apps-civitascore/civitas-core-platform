-- Payload artifacts in the shape of V1_2_30: every save added a version and repinned its holders.

INSERT INTO datasets (id, name, created_at, manifest_logical_urn)
VALUES ('50000000-0000-4000-8000-000000000001', 'Flows', now(),
        'urn:core:platform:civitas:dataset:common:50000000-0000-4000-8000-000000000001');

INSERT INTO pipelines (id, name, created_at, dataset_id, model_logical_urn, model_urn)
VALUES ('53000000-0000-4000-8000-000000000001', 'Flow', now(), '50000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:pipeline:common:53000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:pipeline:common:53000000-0000-4000-8000-000000000001:1.2.0');

INSERT INTO data_sinks (id, created_at, data_sink_type, dataset_id, provisioned,
                        configuration_logical_urn, configuration_urn)
VALUES ('51000000-0000-4000-8000-000000000001', now(), 'FROST', '50000000-0000-4000-8000-000000000001', false,
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001:1.1.0');

INSERT INTO data_sources (id, name, created_at, configuration_logical_urn, configuration_urn)
VALUES ('52000000-0000-4000-8000-000000000001', 'Sensors', now(),
        'urn:core:platform:civitas:datasource:common:52000000-0000-4000-8000-000000000001',
        'urn:core:platform:civitas:datasource:common:52000000-0000-4000-8000-000000000001:1.2.0');

-- Artifacts: a1 pipeline, a2 sink, a3 source, a4 mapping, a5 manifest, a6 manifest at the legacy
-- version 1.0, a7 a sink already at its only version 1.0.0, a8 a Data Structure, a9 its Element.
INSERT INTO model_forge.artifact (id, logical_urn, artifact_type, name, current_version, created_at, updated_at)
VALUES ('a5000000-0000-4000-8000-000000000001', 'urn:core:platform:civitas:pipeline:common:53000000-0000-4000-8000-000000000001', 'pipeline', 'Flow', '1.2.0', now(), now()),
       ('a5000000-0000-4000-8000-000000000002', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001', 'datasink', 'Archive', '1.1.0', now(), now()),
       ('a5000000-0000-4000-8000-000000000003', 'urn:core:platform:civitas:datasource:common:52000000-0000-4000-8000-000000000001', 'datasource', 'Sensors', '1.2.0', now(), now()),
       ('a5000000-0000-4000-8000-000000000004', 'urn:core:platform:civitas:mapping:common:54000000-0000-4000-8000-000000000001', 'mapping', 'Map', '1.3.0', now(), now()),
       ('a5000000-0000-4000-8000-000000000005', 'urn:core:platform:civitas:dataset:common:50000000-0000-4000-8000-000000000001', 'dataset', 'Flows', '1.2.0', now(), now()),
       ('a5000000-0000-4000-8000-000000000006', 'urn:core:platform:civitas:dataset:common:50000000-0000-4000-8000-000000000002', 'dataset', 'Legacy', '1.0', now(), now()),
       ('a5000000-0000-4000-8000-000000000007', 'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000002', 'datasink', 'Single', '1.0.0', now(), now()),
       ('a5000000-0000-4000-8000-000000000008', 'urn:core:platform:civitas:datastructure:common:55000000-0000-4000-8000-000000000001', 'datastructure', 'Weather', '2.0.0', now(), now()),
       ('a5000000-0000-4000-8000-000000000009', 'urn:core:platform:civitas:element:common:55000000-0000-4000-8000-000000000002', 'element', 'Station', '1.0.0', now(), now());

INSERT INTO model_forge.artifact_version (id, artifact_id, version, primary_format, created_at)
VALUES ('b5000000-0000-4000-8000-000000000011', 'a5000000-0000-4000-8000-000000000001', '1.0.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000012', 'a5000000-0000-4000-8000-000000000001', '1.1.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000013', 'a5000000-0000-4000-8000-000000000001', '1.2.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000021', 'a5000000-0000-4000-8000-000000000002', '1.0.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000022', 'a5000000-0000-4000-8000-000000000002', '1.1.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000031', 'a5000000-0000-4000-8000-000000000003', '1.0.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000032', 'a5000000-0000-4000-8000-000000000003', '1.2.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000041', 'a5000000-0000-4000-8000-000000000004', '1.0.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000042', 'a5000000-0000-4000-8000-000000000004', '1.3.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000051', 'a5000000-0000-4000-8000-000000000005', '1.0.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000052', 'a5000000-0000-4000-8000-000000000005', '1.2.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000061', 'a5000000-0000-4000-8000-000000000006', '1.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000071', 'a5000000-0000-4000-8000-000000000007', '1.0.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000081', 'a5000000-0000-4000-8000-000000000008', '1.0.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000082', 'a5000000-0000-4000-8000-000000000008', '2.0.0', 'core-json', now()),
       ('b5000000-0000-4000-8000-000000000091', 'a5000000-0000-4000-8000-000000000009', '1.0.0', 'jsonschema', now());

INSERT INTO model_forge.artifact_representation (id, version_id, format, content_type, content_jsonb, content_hash, generation, created_at)
VALUES ('c5000000-0000-4000-8000-000000000011', 'b5000000-0000-4000-8000-000000000011', 'core-json', 'application/json', '{"title": "Flow v1", "nodes": [], "edges": []}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000012', 'b5000000-0000-4000-8000-000000000012', 'core-json', 'application/json', '{"title": "Flow v2", "nodes": [], "edges": []}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000013', 'b5000000-0000-4000-8000-000000000013', 'core-json', 'application/json',
        '{"title": "Flow v3",
          "nodes": [{"id": "src", "kind": "source", "sourceRef": "urn:core:platform:civitas:datasource:common:52000000-0000-4000-8000-000000000001:latest"},
                    {"id": "enrich", "kind": "enrich", "lookupSourceRef": "urn:core:platform:civitas:datasource:common:52000000-0000-4000-8000-000000000001:1.0.0"},
                    {"id": "map", "kind": "mapping", "mappingRef": "urn:core:platform:civitas:mapping:common:54000000-0000-4000-8000-000000000001:1.2.0-beta"},
                    {"id": "sink", "kind": "sink", "sinkRef": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001:1.1.0"}],
          "edges": [],
          "x-ui-styles": {"nodes": [{"id": "sink", "data": {"configurationUrn": "urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001:1.0.0#/tableName"}}]}}',
        'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000014', 'b5000000-0000-4000-8000-000000000013', 'jsonschema', 'application/json', '{"generated": true}', 'fixture', 'generated', now()),
       ('c5000000-0000-4000-8000-000000000021', 'b5000000-0000-4000-8000-000000000021', 'core-json', 'application/json', '{"title": "Archive v1", "connectionType": "frost"}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000022', 'b5000000-0000-4000-8000-000000000022', 'core-json', 'application/json', '{"title": "Archive v2", "connectionType": "frost"}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000031', 'b5000000-0000-4000-8000-000000000031', 'core-json', 'application/json', '{"connectionType": "mqtt", "topics": ["old"]}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000032', 'b5000000-0000-4000-8000-000000000032', 'core-json', 'application/json', '{"connectionType": "mqtt", "topics": ["new"]}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000041', 'b5000000-0000-4000-8000-000000000041', 'core-json', 'application/json', '{"fields": {}}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000042', 'b5000000-0000-4000-8000-000000000042', 'core-json', 'application/json',
        '{"source": "urn:core:platform:civitas:datastructure:common:55000000-0000-4000-8000-000000000001:1.0.0", "fields": {}}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000051', 'b5000000-0000-4000-8000-000000000051', 'core-json', 'application/json', '{"title": "Flows"}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000052', 'b5000000-0000-4000-8000-000000000052', 'core-json', 'application/json',
        '{"title": "Flows", "pipelineRefs": ["urn:core:platform:civitas:pipeline:common:53000000-0000-4000-8000-000000000001"]}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000061', 'b5000000-0000-4000-8000-000000000061', 'core-json', 'application/json', '{"title": "Legacy"}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000071', 'b5000000-0000-4000-8000-000000000071', 'core-json', 'application/json', '{"title": "Single", "connectionType": "frost"}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000081', 'b5000000-0000-4000-8000-000000000081', 'core-json', 'application/json', '{"$defs": {}}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000082', 'b5000000-0000-4000-8000-000000000082', 'core-json', 'application/json', '{"$defs": {}}', 'fixture', 'stored', now()),
       ('c5000000-0000-4000-8000-000000000091', 'b5000000-0000-4000-8000-000000000091', 'jsonschema', 'application/json', '{"type": "object"}', 'fixture', 'stored', now());

INSERT INTO model_forge.artifact_reference (id, from_version_id, target_urn, target_artifact_id, target_version_id, reference_type, reference_name, sort_order, created_at)
VALUES ('d5000000-0000-4000-8000-000000000001', 'b5000000-0000-4000-8000-000000000013',
        'urn:core:platform:civitas:datasource:common:52000000-0000-4000-8000-000000000001:latest',
        'a5000000-0000-4000-8000-000000000003', NULL, 'pipeline-node', 'source', 0, now()),
       ('d5000000-0000-4000-8000-000000000002', 'b5000000-0000-4000-8000-000000000013',
        'urn:core:platform:civitas:datasource:common:52000000-0000-4000-8000-000000000001:1.0.0',
        'a5000000-0000-4000-8000-000000000003', 'b5000000-0000-4000-8000-000000000031', 'pipeline-node', 'enrich', 1, now()),
       ('d5000000-0000-4000-8000-000000000003', 'b5000000-0000-4000-8000-000000000013',
        'urn:core:platform:civitas:mapping:common:54000000-0000-4000-8000-000000000001:1.2.0-beta',
        'a5000000-0000-4000-8000-000000000004', NULL, 'pipeline-node', 'mapping', 2, now()),
       ('d5000000-0000-4000-8000-000000000004', 'b5000000-0000-4000-8000-000000000013',
        'urn:core:platform:civitas:datasink:common:51000000-0000-4000-8000-000000000001:1.1.0',
        'a5000000-0000-4000-8000-000000000002', 'b5000000-0000-4000-8000-000000000022', 'pipeline-node', 'sink', 3, now()),
       ('d5000000-0000-4000-8000-000000000005', 'b5000000-0000-4000-8000-000000000042',
        'urn:core:platform:civitas:datastructure:common:55000000-0000-4000-8000-000000000001:1.0.0',
        'a5000000-0000-4000-8000-000000000008', 'b5000000-0000-4000-8000-000000000081', 'mapping-source', NULL, 0, now());

INSERT INTO model_forge.version_high_water (logical_urn, version)
SELECT logical_urn, current_version FROM model_forge.artifact;
