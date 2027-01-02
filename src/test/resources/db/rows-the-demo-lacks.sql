-- One row for every table that the demo leaves empty, all in its first shop. The second shop is closed.
INSERT INTO user_sessions (id, shop_id, user_id, client, created_at, expires_at)
SELECT id, shop_id, id, 'WEB', now(), now() + interval '14 days' FROM users;
INSERT INTO refresh_tokens (id, shop_id, session_id, token_hash, created_at, expires_at)
SELECT id, shop_id, id, 'refresh-' || id, now(), now() + interval '14 days' FROM user_sessions;
INSERT INTO login_throttles (email_hash, attempts, resets_at) VALUES ('hash', 2, now());

INSERT INTO audit_log (id, shop_id, occurred_at, actor_kind, action, subject_type, subject, reason)
SELECT gen_random_uuid(), id, now(), 'PLATFORM_ADMIN', 'SUSPENDED', 'SHOP', id, 'Trimite spam' FROM shops;
-- The release before has to live with what a customer has done.
INSERT INTO audit_log (id, shop_id, occurred_at, actor_kind, action, subject_type, subject, changes)
SELECT gen_random_uuid(), shop_id, now(), 'CUSTOMER', 'UPDATED', 'CUSTOMER', id, '[]' FROM customers;
INSERT INTO registrations (id, email, language, token_hash, created_at, expires_at)
VALUES (gen_random_uuid(), 'asteapta@client.test', 'RO', 'registration', now(), now());
INSERT INTO invitations (id, shop_id, email, role, invited_by, token_hash, created_at, expires_at)
SELECT id, shop_id, 'invitat-' || email, 'MECHANIC', id, 'invitation-' || id, now(), now() FROM users;
INSERT INTO account_links (id, shop_id, user_id, kind, token_hash, created_at, expires_at)
SELECT id, shop_id, id, 'RESET_PASSWORD', 'link-' || id, now(), now() FROM users;
INSERT INTO outgoing_emails (id, kind, recipient, shop_id, created_at, due_at)
SELECT id, 'INVITATION', 'invitat-' || email, shop_id, now(), now() FROM users;

INSERT INTO attachments (id, shop_id, vehicle_id, service_record_id, kind, file_name, content_type, size_bytes,
                         uploaded_by, created_at)
SELECT id, shop_id, vehicle_id, id, 'BEFORE', 'poza.jpg', 'image/jpeg', 1000, mechanic_id, now() FROM service_records;
INSERT INTO share_links (id, shop_id, vehicle_id, service_record_id, token_hash, created_by, created_at, expires_at)
SELECT id, shop_id, vehicle_id, id, 'share-' || id, mechanic_id, now(), now() FROM service_records;
INSERT INTO stored_object_deletions (object_key, due_at, shop_id, size_bytes)
SELECT id || '/' || gen_random_uuid(), now(), id, 1000 FROM shops;
INSERT INTO erasures (subject, kind, shop_id, erased_at)
SELECT gen_random_uuid(), kind, id, now() FROM shops CROSS JOIN (VALUES ('CUSTOMER'), ('USER')) AS kinds (kind);

INSERT INTO platform_admins (id, email, password_hash, created_at)
VALUES (gen_random_uuid(), 'admin@platform.test', 'hash', now());
INSERT INTO platform_admin_sessions (token_hash, admin_id, created_at, expires_at)
SELECT 'admin', id, now(), now() FROM platform_admins;

UPDATE shops SET logo_key = id || '/logo';
UPDATE shops SET status = 'SUSPENDED', closed_at = now() WHERE name <> (SELECT min(name) FROM shops);
UPDATE vehicles SET deleted_at = now() WHERE license_plate = 'CJ12STF';

INSERT INTO request_keys (id, shop_id, key, operation, result, created_at)
SELECT gen_random_uuid(), shop_id, id, 'CREATE_CUSTOMER', id, now() FROM customers;
INSERT INTO push_devices (session_id, user_id, platform, token, updated_at)
SELECT id, user_id, 'IOS', 'phone-' || id, now() FROM user_sessions;

INSERT INTO shop_settings (id, shop_id, version, created_at, updated_at) SELECT id, id, 0, now(), now() FROM shops;
INSERT INTO opening_hours (id, shop_id, weekday, opens, closes) SELECT id, id, 1, '08:30', '18:00' FROM shops;

INSERT INTO feature_changes (id, feature, enabled, reason, admin_id, changed_at)
SELECT gen_random_uuid(), 'SMS', false, 'Furnizorul are probleme', id, now() FROM platform_admins;
INSERT INTO terms_acceptances (id, shop_id, user_id, version, accepted_at)
SELECT gen_random_uuid(), shop_id, (array_agg(id))[1], '2027-02-01', now() FROM users WHERE role = 'OWNER' GROUP BY shop_id;
