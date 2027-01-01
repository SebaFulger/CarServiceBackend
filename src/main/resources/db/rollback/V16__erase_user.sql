-- Save the table erasures first: without its rows of the kind USER, a restored backup brings back whoever has deleted
-- their account. Those who are erased already stay erased.
DROP FUNCTION erase_user(uuid, uuid, text, timestamptz);
DELETE FROM erasures WHERE kind = 'USER';
ALTER TABLE erasures DROP CONSTRAINT ck_erasures_kind;
ALTER TABLE erasures ADD CONSTRAINT ck_erasures_kind CHECK (kind IN ('CUSTOMER', 'SHOP'));
DELETE FROM flyway_schema_history WHERE version = '16';
