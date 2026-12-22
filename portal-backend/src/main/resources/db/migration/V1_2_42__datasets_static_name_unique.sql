-- The static name of a dataset is the name of its readable SQL schema (PostGIS views, FROST dataset
-- schema, Trino, dashboard service). OPA and the authz repository map a schema name back to one
-- dataset, so two datasets must never share it.
--
-- Existing static names are live schema names; this migration does not rename them. When two
-- datasets already share a static name, the migration fails and the backend does not start. The
-- operator must then give all of them but one a free static name (column and Model Forge
-- manifest) and move their readable schemas.
DO
$$
    DECLARE
        duplicates TEXT;
    BEGIN
        SELECT string_agg(static_name || ' (datasets ' || dataset_ids || ')', '; ')
        INTO duplicates
        FROM (SELECT static_name, string_agg(id::TEXT, ', ' ORDER BY id) AS dataset_ids
              FROM datasets
              WHERE static_name IS NOT NULL
              GROUP BY static_name
              HAVING COUNT(*) > 1) shared;

        IF duplicates IS NOT NULL THEN
            RAISE EXCEPTION 'Datasets share a static name (readable schema name): %. Give each of them but one a free static name, then start the backend again.',
                duplicates;
        END IF;
    END
$$;

CREATE UNIQUE INDEX uk_datasets_static_name ON datasets (static_name);
