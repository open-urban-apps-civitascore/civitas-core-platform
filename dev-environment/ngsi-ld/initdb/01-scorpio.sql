-- The NGSI-LD broker keeps each Dataset in its own Scorpio tenant: one schema "ngb_<hash>" in the
-- database "ngb" (scorpio/patches/0002, SCORPIO_TENANT_ISOLATION=schema). Scorpio creates the schemas.
-- Its user owns the database, so it may create and drop schemas; it is no superuser and cannot create
-- databases. "ngb" (POSTGRES_USER) is the administrator of the container only.
-- In production the Operator provides the database and the user.
CREATE ROLE scorpio LOGIN PASSWORD 'scorpio' NOSUPERUSER NOCREATEDB NOCREATEROLE;
ALTER DATABASE ngb OWNER TO scorpio;
\connect ngb
-- PostGIS once in "public"; the tenant schemas use it through the search_path.
CREATE EXTENSION IF NOT EXISTS postgis;
