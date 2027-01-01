-- The calendar, time off, opening hours and settings are lost. Jobs that came from an appointment stay.
DROP INDEX ix_service_records_open;
DROP TABLE shop_settings;
DROP TABLE opening_hours;
DROP TABLE appointments;
-- The btree_gist extension stays: it may have been there before this version.
DELETE FROM flyway_schema_history WHERE version = '18';
