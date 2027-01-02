-- Loses nothing that anybody has typed.
DROP INDEX ix_customer_messages_refused;
DROP TABLE mail_server;
ALTER TABLE outgoing_emails DROP COLUMN address_refused;
DELETE FROM flyway_schema_history WHERE version = '27';
