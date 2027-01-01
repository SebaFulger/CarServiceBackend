-- A platform admin has stopped the messages of this shop to its customers. Not in shop_settings, which belong to the owner and
-- which not every shop has: in the row that admins change already, and that a restore carries over.
ALTER TABLE shops ADD COLUMN messages_blocked_at timestamptz;

-- What shows that a shop sends rubbish. The log cannot be changed, so whoever ticks a consent again hides no stop.
CREATE OR REPLACE VIEW shop_usage AS
SELECT shop.id, shop.name, shop.status, shop.closed_at, shop.created_at, shop.version,
       (SELECT count(*) FROM users WHERE shop_id = shop.id AND deleted_at IS NULL) AS users,
       (SELECT count(*) FROM customers WHERE shop_id = shop.id) AS customers,
       (SELECT count(*) FROM vehicles WHERE shop_id = shop.id AND deleted_at IS NULL) AS vehicles,
       (SELECT count(*) FROM service_records WHERE shop_id = shop.id AND deleted_at IS NULL) AS service_records,
       (SELECT coalesce(sum(size_bytes), 0) FROM attachments WHERE shop_id = shop.id) AS stored_bytes,
       (SELECT max(created_at) FROM user_sessions WHERE shop_id = shop.id) AS last_sign_in_at,
       (SELECT coalesce(sum(parts), 0) FROM customer_messages
         WHERE shop_id = shop.id AND created_at > now() - interval '30 days') AS sms_last_30_days,
       shop.messages_blocked_at,
       (SELECT count(*) FROM customer_messages
         WHERE shop_id = shop.id AND created_at > now() - interval '30 days'
           AND channel <> 'PHONE' AND status IN ('SENT', 'UNKNOWN')) AS messages_sent_last_30_days,
       -- Only if somebody was asked: a landline that gets no SMS says nothing about the shop.
       (SELECT count(*) FROM customer_messages
         WHERE shop_id = shop.id AND created_at > now() - interval '30 days'
           AND reason = 'ADDRESS_REFUSED' AND attempts > 0) AS messages_refused_last_30_days,
       (SELECT count(*) FROM audit_log
         WHERE shop_id = shop.id AND occurred_at > now() - interval '30 days' AND actor_kind = 'CUSTOMER') AS stops_last_30_days
FROM shops shop;
