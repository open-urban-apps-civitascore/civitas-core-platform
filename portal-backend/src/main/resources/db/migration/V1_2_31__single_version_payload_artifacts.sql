-- Model Forge keeps one version, 1.0.0, of each Mapping, Pipeline, Data source, Data sink and Data
-- set (its migration V3). The pins the portal stores name that version afterwards.
-- The pattern matches a whole version token, so 1.2.0-beta and the legacy 1.0 both become 1.0.0.
DO $$
DECLARE
    pin CONSTANT text := '(urn:core:[^:"[:space:]]+:[^:"[:space:]]+:(?:mapping|pipeline|datasource|datasink|dataset):[^:"[:space:]]+:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}):[0-9]+(?:\.[0-9]+){0,2}(?:[-+][0-9A-Za-z.-]+)?(?![0-9A-Za-z.+-])';
BEGIN
    UPDATE pipelines SET model_urn = regexp_replace(model_urn, pin, '\1:1.0.0')
     WHERE regexp_replace(model_urn, pin, '\1:1.0.0') <> model_urn;
    UPDATE data_sources SET configuration_urn = regexp_replace(configuration_urn, pin, '\1:1.0.0')
     WHERE regexp_replace(configuration_urn, pin, '\1:1.0.0') <> configuration_urn;
    UPDATE data_sinks SET configuration_urn = regexp_replace(configuration_urn, pin, '\1:1.0.0')
     WHERE regexp_replace(configuration_urn, pin, '\1:1.0.0') <> configuration_urn;
END $$;
