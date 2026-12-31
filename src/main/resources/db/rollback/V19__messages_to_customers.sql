-- The log of what customers were told is lost, with the links in their messages and the settings. Whoever has stopped the
-- messages has no consent any more, and that stays. After going forward again hold the messages of every shop, as
-- restore.sh does: otherwise customers are told again what they know.
DROP VIEW shop_usage;
CREATE VIEW shop_usage AS
SELECT shop.id, shop.name, shop.status, shop.closed_at, shop.created_at, shop.version,
       (SELECT count(*) FROM users WHERE shop_id = shop.id AND deleted_at IS NULL) AS users,
       (SELECT count(*) FROM customers WHERE shop_id = shop.id) AS customers,
       (SELECT count(*) FROM vehicles WHERE shop_id = shop.id AND deleted_at IS NULL) AS vehicles,
       (SELECT count(*) FROM service_records WHERE shop_id = shop.id AND deleted_at IS NULL) AS service_records,
       (SELECT coalesce(sum(size_bytes), 0) FROM attachments WHERE shop_id = shop.id) AS stored_bytes,
       (SELECT max(created_at) FROM user_sessions WHERE shop_id = shop.id) AS last_sign_in_at
FROM shops shop;
-- The one from V11.
CREATE OR REPLACE FUNCTION erase_customer(p_shop uuid, p_customer uuid, p_now timestamptz) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    cars uuid[];
    work uuid[];
BEGIN
    -- Not FOR UPDATE: a job that is being saved holds its vehicle and still needs the key of the customer, and the two
    -- would wait for each other.
    PERFORM FROM customers WHERE shop_id = p_shop AND id = p_customer FOR NO KEY UPDATE;
    IF NOT FOUND THEN
        RETURN;
    END IF;
    PERFORM set_config('carservice.erasing', 'on', true);
    SELECT coalesce(array_agg(id), '{}') INTO cars FROM (
        SELECT id FROM vehicles WHERE shop_id = p_shop AND customer_id = p_customer ORDER BY id FOR UPDATE) locked;
    SELECT coalesce(array_agg(id), '{}') INTO work FROM service_records
        WHERE shop_id = p_shop AND vehicle_id = ANY (cars);
    INSERT INTO stored_object_deletions (object_key, due_at, shop_id, vehicle_id, size_bytes)
        SELECT shop_id || '/' || id, p_now, shop_id, vehicle_id, size_bytes
        FROM attachments WHERE shop_id = p_shop AND vehicle_id = ANY (cars)
        ON CONFLICT (object_key) DO UPDATE SET due_at = excluded.due_at;
    -- Files that were deleted before, and would otherwise wait for the rest of their 30 days.
    UPDATE stored_object_deletions SET due_at = p_now
        WHERE shop_id = p_shop AND vehicle_id = ANY (cars) AND due_at > p_now;
    UPDATE audit_log SET reason = NULL
        WHERE shop_id = p_shop AND reason IS NOT NULL AND subject = ANY (cars || work || p_customer);
    DELETE FROM share_links WHERE shop_id = p_shop AND vehicle_id = ANY (cars);
    DELETE FROM attachments WHERE shop_id = p_shop AND vehicle_id = ANY (cars);
    DELETE FROM service_records WHERE shop_id = p_shop AND vehicle_id = ANY (cars);
    DELETE FROM vehicles WHERE shop_id = p_shop AND id = ANY (cars);
    DELETE FROM customers WHERE shop_id = p_shop AND id = p_customer;
    INSERT INTO erasures (subject, kind, shop_id, erased_at) VALUES (p_customer, 'CUSTOMER', p_shop, p_now)
        ON CONFLICT DO NOTHING;
    PERFORM set_config('carservice.erasing', 'off', true);
END $$;
DROP TABLE customer_messages;
-- The log of who did what cannot be changed, so what customers did stays in it. The release before can read that.
ALTER TABLE audit_log DROP CONSTRAINT ck_audit_log_actor;
ALTER TABLE audit_log ADD CONSTRAINT ck_audit_log_actor
    CHECK (actor_kind IN ('USER', 'SYSTEM', 'PLATFORM_ADMIN') AND (actor_kind = 'USER') = (user_id IS NOT NULL)) NOT VALID;
DO $$ BEGIN
    IF NOT EXISTS (SELECT FROM audit_log WHERE actor_kind = 'CUSTOMER') THEN
        ALTER TABLE audit_log VALIDATE CONSTRAINT ck_audit_log_actor;
    END IF;
END $$;
ALTER TABLE customers DROP COLUMN messages_stopped_at;
ALTER TABLE shop_settings
    DROP COLUMN messages_held,
    DROP COLUMN notify_maintenance,
    DROP COLUMN notify_road_tax,
    DROP COLUMN notify_insurance,
    DROP COLUMN notify_inspection,
    DROP COLUMN notify_appointments;
DELETE FROM flyway_schema_history WHERE version = '19';
