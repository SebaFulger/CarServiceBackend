-- Shops whose messages a platform admin had stopped send again. Suspend them first, if that must not happen.
DROP VIEW shop_usage;
-- The one from V19.
CREATE VIEW shop_usage AS
SELECT shop.id, shop.name, shop.status, shop.closed_at, shop.created_at, shop.version,
       (SELECT count(*) FROM users WHERE shop_id = shop.id AND deleted_at IS NULL) AS users,
       (SELECT count(*) FROM customers WHERE shop_id = shop.id) AS customers,
       (SELECT count(*) FROM vehicles WHERE shop_id = shop.id AND deleted_at IS NULL) AS vehicles,
       (SELECT count(*) FROM service_records WHERE shop_id = shop.id AND deleted_at IS NULL) AS service_records,
       (SELECT coalesce(sum(size_bytes), 0) FROM attachments WHERE shop_id = shop.id) AS stored_bytes,
       (SELECT max(created_at) FROM user_sessions WHERE shop_id = shop.id) AS last_sign_in_at,
       (SELECT coalesce(sum(parts), 0) FROM customer_messages
         WHERE shop_id = shop.id AND created_at > now() - interval '30 days') AS sms_last_30_days
FROM shops shop;
ALTER TABLE shops DROP COLUMN messages_blocked_at;
DELETE FROM flyway_schema_history WHERE version = '24';
