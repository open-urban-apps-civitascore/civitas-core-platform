-- The NGSI-LD broker uses one database ("ngb") for all Datasets: the Scorpio default tenant.
-- In production the Operator provides this database; the broker creates no further database.
CREATE EXTENSION IF NOT EXISTS postgis;
