DROP TABLE service_records;
DROP TABLE vehicles;
DROP FUNCTION search_key(text);
-- The unaccent extension stays: it may have been there before this version.
DELETE FROM flyway_schema_history WHERE version = '2';
