-- Databases of the CI API-test stack on the one central PostgreSQL server (postgis-dev-env),
-- as in the local dev environment (dev-environment/postgres). Runs once on an empty volume.
CREATE DATABASE flowable OWNER admin;

CREATE ROLE keycloak LOGIN PASSWORD 'keycloak';
CREATE DATABASE keycloak OWNER keycloak;

CREATE ROLE sensorthings LOGIN PASSWORD 'frost-ci-password';
CREATE DATABASE sensorthings OWNER sensorthings;

-- Data database of the PostGIS sinks (NiFi writes, GeoServer and Trino read).
CREATE ROLE geosink LOGIN PASSWORD 'geosink';
CREATE DATABASE geosink OWNER geosink;

-- Trino reads PostGIS with this role. It can read only the readable dataset views: the PostGIS
-- adapter grants USAGE on each readable schema and SELECT on each view to it
-- (POSTGIS_TRINO_READER_ROLE). As the deployment role trino and as frost_trino_reader.
CREATE ROLE postgis_trino_reader LOGIN PASSWORD 'postgis-ci-trino-reader';
GRANT CONNECT ON DATABASE geosink TO postgis_trino_reader;

-- GeoServer Cloud catalog (pgconfig).
CREATE ROLE geoserver LOGIN PASSWORD 'geoserver';
CREATE DATABASE geoserver OWNER geoserver;

-- Superset metadata.
CREATE ROLE superset LOGIN PASSWORD 'superset';
CREATE DATABASE superset OWNER superset;

-- NGSI-LD broker Scorpio (docker-compose.api-test.ngsild.yml): one schema per Dataset (tenant).
-- The user owns the database, so it may create and drop schemas; it is no superuser.
CREATE ROLE scorpio LOGIN PASSWORD 'scorpio' NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE DATABASE ngb OWNER scorpio;

\connect sensorthings
CREATE EXTENSION IF NOT EXISTS postgis;
\connect geosink
CREATE EXTENSION IF NOT EXISTS postgis;
REVOKE CREATE ON SCHEMA public FROM postgis_trino_reader;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM postgis_trino_reader;
\connect geoserver
CREATE EXTENSION IF NOT EXISTS postgis;
-- PostGIS once in "public"; the Scorpio tenant schemas use it through the search_path.
\connect ngb
CREATE EXTENSION IF NOT EXISTS postgis;
