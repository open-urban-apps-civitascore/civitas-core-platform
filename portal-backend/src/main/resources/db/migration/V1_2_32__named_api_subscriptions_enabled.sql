-- "Enable subscriptions" of a named API (AC-55, AC-56). Only an NGSI_LD API can have it on; the
-- backend enforces that. Off by default, also for the named APIs that exist before this change.
ALTER TABLE named_apis
    ADD COLUMN subscriptions_enabled BOOLEAN NOT NULL DEFAULT FALSE;
