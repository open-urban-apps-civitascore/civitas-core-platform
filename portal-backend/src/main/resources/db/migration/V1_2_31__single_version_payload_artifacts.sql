-- Mappings, Pipelines, Data sources, Data sinks and Data sets keep exactly one Model Forge version,
-- 1.0.0, which every later save overwrites. Each keeps the content of its current version; every
-- pin to any of its versions, in the registry and in the portal, names 1.0.0 afterwards.
-- The pattern matches a whole version token, so 1.2.0-beta and the legacy 1.0 both become 1.0.0.
DO $$
DECLARE
    pin   CONSTANT text := '(urn:core:[^:"[:space:]]+:[^:"[:space:]]+:(?:mapping|pipeline|datasource|datasink|dataset):[^:"[:space:]]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}):[0-9]+(?:\.[0-9]+){0,2}(?:[-+][0-9A-Za-z.-]+)?(?![0-9A-Za-z.+-])';
    kinds CONSTANT text[] := ARRAY['mapping', 'pipeline', 'datasource', 'datasink', 'dataset'];
    offender text;
BEGIN
    UPDATE pipelines SET model_urn = regexp_replace(model_urn, pin, '\1:1.0.0')
     WHERE regexp_replace(model_urn, pin, '\1:1.0.0') <> model_urn;
    UPDATE data_sources SET configuration_urn = regexp_replace(configuration_urn, pin, '\1:1.0.0')
     WHERE regexp_replace(configuration_urn, pin, '\1:1.0.0') <> configuration_urn;
    UPDATE data_sinks SET configuration_urn = regexp_replace(configuration_urn, pin, '\1:1.0.0')
     WHERE regexp_replace(configuration_urn, pin, '\1:1.0.0') <> configuration_urn;

    IF to_regclass('model_forge.artifact') IS NULL THEN
        RETURN;
    END IF;
    -- Model Forge V2 seeds the retained numbers from the current versions this migration renames.
    IF to_regclass('model_forge.version_high_water') IS NULL THEN
        RAISE EXCEPTION 'Model Forge migration V2 must run before V1_2_31';
    END IF;

    SELECT a.logical_urn INTO offender
      FROM model_forge.artifact a
     WHERE a.artifact_type = ANY (kinds)
       AND EXISTS (SELECT 1 FROM model_forge.artifact_version v WHERE v.artifact_id = a.id)
       AND NOT EXISTS (SELECT 1
                         FROM model_forge.artifact_version v
                         JOIN model_forge.artifact_representation r
                           ON r.version_id = v.id AND r.format = v.primary_format
                        WHERE v.artifact_id = a.id AND v.version = a.current_version)
     ORDER BY a.logical_urn
     LIMIT 1;
    IF offender IS NOT NULL THEN
        RAISE EXCEPTION 'The Model Forge artifact % of a single-version kind has no stored current version', offender;
    END IF;
    SELECT a.logical_urn || ':' || v.version INTO offender
      FROM model_forge.artifact_representation r
      JOIN model_forge.artifact_version v ON v.id = r.version_id
      JOIN model_forge.artifact a ON a.id = v.artifact_id
     WHERE EXISTS (SELECT 1
                     FROM jsonb_path_query(r.content_jsonb, 'lax $.**') o
                    WHERE jsonb_typeof(o) = 'object'
                      AND EXISTS (SELECT 1 FROM jsonb_object_keys(o) k WHERE k ~ pin))
     ORDER BY a.logical_urn, v.version
     LIMIT 1;
    IF offender IS NOT NULL THEN
        RAISE EXCEPTION 'A representation of % uses a pinned URN of a single-version kind as a JSON key, which the rewrite could merge', offender;
    END IF;
    SELECT a.logical_urn || ':' || v.version INTO offender
      FROM model_forge.artifact_representation r
      JOIN model_forge.artifact_version v ON v.id = r.version_id
      JOIN model_forge.artifact a ON a.id = v.artifact_id
     WHERE r.content_text ~ pin
     ORDER BY a.logical_urn, v.version
     LIMIT 1;
    IF offender IS NOT NULL THEN
        RAISE EXCEPTION 'A text representation of % pins an artifact of a single-version kind', offender;
    END IF;

    -- Representations and outgoing references cascade; inbound pins lose their version link here
    -- and are linked to the kept version below.
    DELETE FROM model_forge.artifact_version v
     USING model_forge.artifact a
     WHERE v.artifact_id = a.id
       AND a.artifact_type = ANY (kinds)
       AND v.version <> a.current_version;
    UPDATE model_forge.artifact_version v SET version = '1.0.0'
      FROM model_forge.artifact a
     WHERE v.artifact_id = a.id
       AND a.artifact_type = ANY (kinds)
       AND v.version <> '1.0.0';
    UPDATE model_forge.artifact SET current_version = '1.0.0'
     WHERE artifact_type = ANY (kinds)
       AND current_version <> '1.0.0';

    UPDATE model_forge.artifact_reference SET target_urn = regexp_replace(target_urn, pin, '\1:1.0.0')
     WHERE regexp_replace(target_urn, pin, '\1:1.0.0') <> target_urn;
    UPDATE model_forge.artifact_reference r
       SET target_artifact_id = a.id,
           target_version_id  = v.id
      FROM model_forge.artifact a
      JOIN model_forge.artifact_version v ON v.artifact_id = a.id
     WHERE a.artifact_type = ANY (kinds)
       AND r.target_urn = a.logical_urn || ':' || v.version
       AND r.target_version_id IS DISTINCT FROM v.id;

    -- jsonb keeps no key order, so this hash cannot equal the registry's; the first unchanged save
    -- rewrites the same content once. A generated representation would keep the old pins.
    WITH rewritten AS (
        UPDATE model_forge.artifact_representation r
           SET content_jsonb = x.json::jsonb,
               content_hash  = encode(sha256(convert_to(x.json, 'UTF8')), 'hex')
          FROM (SELECT id, regexp_replace(content_jsonb::text, pin, '\1:1.0.0', 'g') AS json
                  FROM model_forge.artifact_representation
                 WHERE generation = 'stored'
                   AND content_jsonb IS NOT NULL) x
         WHERE r.id = x.id
           AND x.json <> r.content_jsonb::text
        RETURNING r.version_id)
    DELETE FROM model_forge.artifact_representation g
     USING rewritten w
     WHERE g.version_id = w.version_id
       AND g.generation = 'generated';
END $$;
