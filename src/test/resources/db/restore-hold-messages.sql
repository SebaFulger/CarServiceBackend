-- As in deploy/restore.sh, before the API starts. A shop without settings gets the usual ones first, because its owner may
-- have switched messages on after the backup, and will do so again.
INSERT INTO opening_hours (id, shop_id, weekday, opens, closes)
SELECT gen_random_uuid(), shops.id, weekday, '08:00', '17:00' FROM shops, generate_series(1, 5) AS weekday
 WHERE NOT EXISTS (SELECT FROM shop_settings WHERE shop_id = shops.id);
INSERT INTO shop_settings (id, shop_id, version, created_at, updated_at, messages_held)
SELECT gen_random_uuid(), id, 0, now(), now(), true FROM shops
    ON CONFLICT (shop_id) DO UPDATE SET messages_held = true;
UPDATE customer_messages SET status = 'SKIPPED', reason = 'RESTORED' WHERE status = 'WAITING';
