ALTER TABLE shops ADD COLUMN closed_at timestamptz;
-- The release before this one knows only ACTIVE and SUSPENDED, so a closed shop is also a suspended one.
ALTER TABLE shops ADD CONSTRAINT ck_shops_closed CHECK (closed_at IS NULL OR status = 'SUSPENDED');

-- What has been erased, so that it is erased again after a restore. Only random ids. It outlives the shop.
CREATE TABLE erasures (
    subject   uuid        NOT NULL,
    kind      varchar(10) NOT NULL,
    shop_id   uuid        NOT NULL,
    erased_at timestamptz NOT NULL,
    CONSTRAINT pk_erasures PRIMARY KEY (subject),
    CONSTRAINT ck_erasures_kind CHECK (kind IN ('CUSTOMER', 'SHOP'))
);

-- What waits for deletion still takes room, and an erasure has to find it although its row is gone. Two random ids and a
-- number are enough for both. No foreign keys: the shop and the vehicle may be gone first.
ALTER TABLE stored_object_deletions
    ADD COLUMN shop_id    uuid,
    ADD COLUMN vehicle_id uuid,
    ADD COLUMN size_bytes integer NOT NULL DEFAULT 0;
UPDATE stored_object_deletions SET shop_id = split_part(object_key, '/', 1)::uuid;
ALTER TABLE stored_object_deletions
    ALTER COLUMN shop_id SET NOT NULL,
    ALTER COLUMN size_bytes DROP DEFAULT,
    ADD CONSTRAINT ck_stored_object_deletions_size CHECK (size_bytes >= 0);
CREATE INDEX ix_stored_object_deletions_shop ON stored_object_deletions (shop_id, vehicle_id);

-- For objects of a database that a restore has replaced. Schedules only those that nothing knows. An upload has its
-- deletion scheduled before the object exists, and swaps that for the row of the file in one transaction, so this one
-- statement always sees one of the two. Returns how many it has scheduled.
CREATE FUNCTION schedule_unknown_objects(p_keys text[], p_due timestamptz) RETURNS bigint LANGUAGE sql AS $$
    WITH added AS (
        INSERT INTO stored_object_deletions (object_key, due_at, shop_id, size_bytes)
        SELECT DISTINCT key, p_due, split_part(key, '/', 1)::uuid, 0
        FROM unnest(p_keys) AS key
        WHERE NOT EXISTS (SELECT FROM attachments
                          WHERE shop_id = split_part(key, '/', 1)::uuid AND id = split_part(key, '/', 2)::uuid)
          AND NOT EXISTS (SELECT FROM shops WHERE id = split_part(key, '/', 1)::uuid AND logo_key = key)
          -- ON CONFLICT alone would not do: it looks at the present, where an upload may just have swapped its rows.
          AND NOT EXISTS (SELECT FROM stored_object_deletions WHERE object_key = key)
        ON CONFLICT (object_key) DO NOTHING
        RETURNING 1)
    SELECT count(*) FROM added
$$;

CREATE FUNCTION erase_customer(p_shop uuid, p_customer uuid, p_now timestamptz) RETURNS void LANGUAGE plpgsql AS $$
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

CREATE FUNCTION purge_shop(p_shop uuid, p_now timestamptz) RETURNS boolean LANGUAGE plpgsql AS $$
BEGIN
    -- The second case is a restore that brought back a shop which was already gone.
    PERFORM FROM shops WHERE id = p_shop AND (closed_at <= p_now - interval '30 days'
        OR EXISTS (SELECT FROM erasures WHERE subject = p_shop)) FOR UPDATE;
    IF NOT FOUND THEN
        RETURN false;
    END IF;
    PERFORM set_config('carservice.erasing', 'on', true);
    INSERT INTO stored_object_deletions (object_key, due_at, shop_id, size_bytes)
        SELECT shop_id || '/' || id, p_now, shop_id, size_bytes FROM attachments WHERE shop_id = p_shop
        UNION ALL SELECT logo_key, p_now, id, 0 FROM shops WHERE id = p_shop AND logo_key IS NOT NULL
        ON CONFLICT (object_key) DO UPDATE SET due_at = excluded.due_at;
    UPDATE stored_object_deletions SET due_at = p_now WHERE shop_id = p_shop AND due_at > p_now;
    DELETE FROM share_links WHERE shop_id = p_shop;
    DELETE FROM attachments WHERE shop_id = p_shop;
    DELETE FROM service_records WHERE shop_id = p_shop;
    DELETE FROM vehicles WHERE shop_id = p_shop;
    DELETE FROM customers WHERE shop_id = p_shop;
    DELETE FROM job_templates WHERE shop_id = p_shop;
    DELETE FROM audit_log WHERE shop_id = p_shop;
    DELETE FROM invitations WHERE shop_id = p_shop;
    DELETE FROM account_links WHERE shop_id = p_shop;
    DELETE FROM user_sessions WHERE shop_id = p_shop;
    DELETE FROM users WHERE shop_id = p_shop;
    DELETE FROM shops WHERE id = p_shop;
    INSERT INTO erasures (subject, kind, shop_id, erased_at) VALUES (p_shop, 'SHOP', p_shop, p_now)
        ON CONFLICT DO NOTHING;
    PERFORM set_config('carservice.erasing', 'off', true);
    RETURN true;
END $$;
