-- Save the table erasures first: without it a restored backup brings back whoever was erased. Closed shops stay
-- suspended, but nothing says any more that they were closed, or when they have to be erased.
DROP FUNCTION purge_shop(uuid, timestamptz);
DROP FUNCTION erase_customer(uuid, uuid, timestamptz);
DROP FUNCTION schedule_unknown_objects(text[], timestamptz);
DROP INDEX ix_stored_object_deletions_shop;
ALTER TABLE stored_object_deletions
    DROP COLUMN size_bytes,
    DROP COLUMN vehicle_id,
    DROP COLUMN shop_id;
DROP TABLE erasures;
ALTER TABLE shops DROP COLUMN closed_at;
DELETE FROM flyway_schema_history WHERE version = '11';
