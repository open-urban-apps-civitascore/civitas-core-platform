-- No code ever set a dashboard to inactive, so the column carried a state that never changed.
ALTER TABLE dashboards
    DROP COLUMN active;
