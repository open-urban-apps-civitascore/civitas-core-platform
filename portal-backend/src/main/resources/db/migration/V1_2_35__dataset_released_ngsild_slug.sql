-- The slug of the NGSI_LD named API at the last release; the next release compares it to tell
-- that the API path changed.
ALTER TABLE datasets
    ADD COLUMN released_ngsild_slug VARCHAR(32);
