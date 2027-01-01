-- Loses nothing.
DROP INDEX ix_customer_messages_appointment;
DELETE FROM flyway_schema_history WHERE version = '23';
