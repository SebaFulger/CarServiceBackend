-- Loses the intervals of vehicles on which no finished job of that type is left. The release before cannot read such a row.
DELETE FROM maintenance_rules WHERE last_done_on IS NULL;
ALTER TABLE maintenance_rules
    DROP CONSTRAINT ck_maintenance_rules_last,
    ALTER COLUMN last_done_on SET NOT NULL;
DELETE FROM flyway_schema_history WHERE version = '22';
