-- Everything that was switched off is on again.
CREATE INDEX ix_customer_messages_recipient ON customer_messages (shop_id, recipient);
DROP INDEX ix_customer_messages_mailbox;
DROP FUNCTION mailbox_key(text);
DROP TABLE feature_changes;
DELETE FROM flyway_schema_history WHERE version = '25';
