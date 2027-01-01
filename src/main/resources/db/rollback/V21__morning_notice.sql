-- Colleagues who had their notification this morning can get it once more after going forward again before ten.
ALTER TABLE users DROP COLUMN morning_notice_on;
DELETE FROM flyway_schema_history WHERE version = '21';
