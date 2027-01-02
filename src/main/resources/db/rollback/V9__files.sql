-- The files stay in the storage, and nothing names them any more. Empty the bucket by hand, also the logos.
ALTER TABLE shops DROP COLUMN logo_key;
DROP TABLE attachments;
DROP TABLE stored_object_deletions;
DELETE FROM flyway_schema_history WHERE version = '9';
