#!/bin/sh
# Creates postgis_trino_reader, the login role Trino uses for the geodata catalog. It reads only the
# readable dataset views: the PostGIS adapter grants USAGE on each readable schema and SELECT on
# each view to it (POSTGIS_TRINO_READER_ROLE). The GeoServer catalog (schema pgconfig) stays closed. The role has no rights on the tables in public or in
# the physical per-dataset schemas, which GeoServer and NiFi use. Same pattern as
# frost_trino_reader (dev-environment/frost/migrations/01-create-scoped-views.sql) and as the
# deployment role trino.
#
# Idempotent. docker-entrypoint-initdb.d runs it on a fresh volume; start-portal-dev.sh runs it at
# each start, so an existing volume gets the role and a changed password too.
set -eu

psql --username "$POSTGRES_USER" --dbname "$GEOSERVER_DB_NAME" \
    --set=ON_ERROR_STOP=1 \
    --set=reader_password="$POSTGIS_TRINO_READER_PASSWORD" \
    --set=database_name="$GEOSERVER_DB_NAME" <<'SQL'
SELECT 'CREATE ROLE postgis_trino_reader LOGIN'
WHERE NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = 'postgis_trino_reader')
\gexec

ALTER ROLE postgis_trino_reader WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE
    PASSWORD :'reader_password';

GRANT CONNECT ON DATABASE :"database_name" TO postgis_trino_reader;
REVOKE CREATE ON SCHEMA public FROM postgis_trino_reader;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM postgis_trino_reader;

-- GeoServer keeps its catalog in schema pgconfig of this database. Remove grants that older
-- versions of this script gave there.
SELECT format('REVOKE ALL ON ALL TABLES IN SCHEMA %I FROM postgis_trino_reader', nspname)
FROM pg_catalog.pg_namespace WHERE nspname = 'pgconfig'
\gexec

SELECT format('REVOKE USAGE ON SCHEMA %I FROM postgis_trino_reader', nspname)
FROM pg_catalog.pg_namespace WHERE nspname = 'pgconfig'
\gexec

-- Views that the adapter created before this role existed. Later views get their grants from the
-- adapter itself (postgis.trino.reader-role). Only the readable Dataset schemas qualify: their
-- name is the static name of the dataset (DatasetSchemaNames, "<name>_<8 hex>"), so the GeoServer
-- catalog (pgconfig) and other schemas stay closed.
CREATE TEMPORARY VIEW readable_dataset_views AS
SELECT schemaname, viewname
FROM pg_catalog.pg_views
WHERE schemaname ~ '^[a-z][a-z0-9_]*_[0-9a-f]{8}$'
  AND length(schemaname) <= 63
  AND schemaname NOT LIKE 'pg\_%'
  AND schemaname NOT IN ('pg_catalog', 'information_schema', 'public', 'pgconfig');

SELECT format('GRANT USAGE ON SCHEMA %I TO postgis_trino_reader', schemaname)
FROM (SELECT DISTINCT schemaname FROM readable_dataset_views) AS readable
\gexec

SELECT format('GRANT SELECT ON %I.%I TO postgis_trino_reader', schemaname, viewname)
FROM readable_dataset_views
\gexec
SQL
