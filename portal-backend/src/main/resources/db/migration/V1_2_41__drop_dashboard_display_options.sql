-- The display options of a dashboard are only in its Dashboard model in Model Forge. The row keeps
-- what authorization and the engine binding need.
ALTER TABLE dashboards
    DROP COLUMN standalone_mode,
    DROP COLUMN show_filters,
    DROP COLUMN filter_expansion;
