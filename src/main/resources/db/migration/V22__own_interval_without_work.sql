-- A vehicle keeps an interval of its own also while no finished job of that type is left: one was opened again, or deleted.
-- Then there is no last time, so nothing is due, and the columns that the database works out are empty by themselves. A rule
-- that follows its template has nothing to keep and is deleted, as before.
ALTER TABLE maintenance_rules
    ALTER COLUMN last_done_on DROP NOT NULL,
    ADD CONSTRAINT ck_maintenance_rules_last CHECK (
        last_done_on IS NOT NULL OR (own_interval AND num_nonnulls(last_done_km, estimated_on) = 0));
