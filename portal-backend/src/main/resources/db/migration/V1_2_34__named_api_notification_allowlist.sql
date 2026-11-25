-- Allowlist of notification targets of a named API (AC-49, R-49). Before this change each NGSI-LD
-- Data storage had its own allowlist in its configuration in the model registry; the allowlist is
-- now on the named API. The old entries are not moved: an existing named API starts with an empty
-- list (secure default, no subscription possible until the Data Owner adds a target). Only an
-- NGSI_LD API can have entries; the backend enforces that.
ALTER TABLE named_apis
    ADD COLUMN notification_allowlist TEXT[] NOT NULL DEFAULT '{}';
