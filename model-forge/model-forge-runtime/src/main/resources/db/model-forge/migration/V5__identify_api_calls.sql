-- Gives each API call of a DataSource an id, and makes Pipeline source nodes name their API call by that id.
-- A name that matches no API call of the referenced DataSource is dropped, so the node names no API call.
-- Runs after V3, so every DataSource and Pipeline has exactly one version.
DO $$
DECLARE
    uuid_urn CONSTANT text := '^(.*:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})(:[^:]+)?$';
BEGIN
    -- jsonb keeps no key order, so this hash differs from the registry's, and the first unchanged save writes once.
    -- A generated representation would keep the old content, so it is dropped.
    WITH keyed AS (
        SELECT r.id,
               jsonb_set(r.content_jsonb, '{apiCalls}',
                   (SELECT jsonb_agg(CASE WHEN c ? 'id' THEN c
                                          ELSE c || jsonb_build_object('id', gen_random_uuid()::text) END
                                     ORDER BY o)
                      FROM jsonb_array_elements(r.content_jsonb -> 'apiCalls') WITH ORDINALITY AS t(c, o)))::text AS json
          FROM model_forge.artifact_representation r
          JOIN model_forge.artifact_version v ON v.id = r.version_id
          JOIN model_forge.artifact a ON a.id = v.artifact_id
         WHERE a.artifact_type = 'datasource'
           AND r.generation = 'stored'
           AND jsonb_typeof(r.content_jsonb -> 'apiCalls') = 'array'
           AND EXISTS (SELECT 1 FROM jsonb_array_elements(r.content_jsonb -> 'apiCalls') c
                        WHERE jsonb_typeof(c) = 'object' AND NOT c ? 'id')),
    rewritten AS (
        UPDATE model_forge.artifact_representation r
           SET content_jsonb = k.json::jsonb,
               content_hash  = encode(sha256(convert_to(k.json, 'UTF8')), 'hex')
          FROM keyed k
         WHERE r.id = k.id
        RETURNING r.version_id)
    DELETE FROM model_forge.artifact_representation g
     USING rewritten w
     WHERE g.version_id = w.version_id
       AND g.generation = 'generated';

    WITH renamed AS (
        SELECT r.id,
               jsonb_set(r.content_jsonb, '{nodes}',
                   (SELECT jsonb_agg(CASE WHEN n ? 'apiCallName' THEN
                                         (n - 'apiCallName') || COALESCE(
                                             (SELECT jsonb_build_object('apiCallId', c ->> 'id')
                                                FROM model_forge.artifact da
                                                JOIN model_forge.artifact_version dv
                                                  ON dv.artifact_id = da.id AND dv.version = da.current_version
                                                JOIN model_forge.artifact_representation dr
                                                  ON dr.version_id = dv.id AND dr.generation = 'stored'
                                                CROSS JOIN LATERAL jsonb_array_elements(
                                                    CASE WHEN jsonb_typeof(dr.content_jsonb -> 'apiCalls') = 'array'
                                                         THEN dr.content_jsonb -> 'apiCalls' ELSE '[]'::jsonb END) c
                                               WHERE da.artifact_type = 'datasource'
                                                 AND da.logical_urn = regexp_replace(n ->> 'sourceRef', uuid_urn, '\1')
                                                 AND c ->> 'name' = n ->> 'apiCallName'
                                                 AND c ? 'id'
                                               LIMIT 1),
                                             '{}'::jsonb)
                                     ELSE n END
                                     ORDER BY o)
                      FROM jsonb_array_elements(r.content_jsonb -> 'nodes') WITH ORDINALITY AS t(n, o)))::text AS json
          FROM model_forge.artifact_representation r
          JOIN model_forge.artifact_version v ON v.id = r.version_id
          JOIN model_forge.artifact a ON a.id = v.artifact_id
         WHERE a.artifact_type = 'pipeline'
           AND r.generation = 'stored'
           AND jsonb_typeof(r.content_jsonb -> 'nodes') = 'array'
           AND EXISTS (SELECT 1 FROM jsonb_array_elements(r.content_jsonb -> 'nodes') n
                        WHERE jsonb_typeof(n) = 'object' AND n ? 'apiCallName')),
    rewritten AS (
        UPDATE model_forge.artifact_representation r
           SET content_jsonb = p.json::jsonb,
               content_hash  = encode(sha256(convert_to(p.json, 'UTF8')), 'hex')
          FROM renamed p
         WHERE r.id = p.id
        RETURNING r.version_id)
    DELETE FROM model_forge.artifact_representation g
     USING rewritten w
     WHERE g.version_id = w.version_id
       AND g.generation = 'generated';
END $$;
