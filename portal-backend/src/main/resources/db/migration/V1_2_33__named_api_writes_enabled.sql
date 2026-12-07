-- "Enable data writes" of a named API (AC-50, AC-51). Only an NGSI_LD API can have it on; the
-- backend enforces that. Off by default, also for the named APIs that exist before this change.
ALTER TABLE named_apis
    ADD COLUMN writes_enabled BOOLEAN NOT NULL DEFAULT FALSE;
