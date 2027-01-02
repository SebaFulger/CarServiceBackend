-- The limit of a day and a refusal go by address, whichever customers of the shop have it.
CREATE INDEX ix_customer_messages_recipient ON customer_messages (shop_id, recipient);

-- Time off is deleted for good, because why somebody was away is often about their health. The API only marks rows of this
-- table as deleted, so that appointments stay.
DELETE FROM appointments WHERE kind = 'TIME_OFF' AND deleted_at IS NOT NULL;
CREATE FUNCTION delete_time_off() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    DELETE FROM appointments WHERE id = NEW.id;
    RETURN NULL;
END $$;
CREATE TRIGGER tr_appointments_time_off AFTER UPDATE OF deleted_at ON appointments
    FOR EACH ROW WHEN (NEW.kind = 'TIME_OFF' AND NEW.deleted_at IS NOT NULL) EXECUTE FUNCTION delete_time_off();

-- The one from V16 with one statement more, marked below.
CREATE OR REPLACE FUNCTION erase_user(p_shop uuid, p_user uuid, p_name text, p_now timestamptz) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
    PERFORM FROM users WHERE shop_id = p_shop AND id = p_user FOR NO KEY UPDATE;
    IF NOT FOUND THEN
        RETURN;
    END IF;
    DELETE FROM user_sessions WHERE shop_id = p_shop AND user_id = p_user;
    DELETE FROM account_links WHERE shop_id = p_shop AND user_id = p_user;
    DELETE FROM invitations WHERE shop_id = p_shop AND invited_by = p_user;
    -- New in V20.
    DELETE FROM appointments WHERE shop_id = p_shop AND mechanic_id = p_user AND kind = 'TIME_OFF';
    UPDATE users
       SET email = p_user || '@deleted.invalid', full_name = p_name, password_hash = '-', active = false,
           deleted_at = coalesce(deleted_at, p_now), updated_at = p_now, version = version + 1
     WHERE shop_id = p_shop AND id = p_user;
    INSERT INTO erasures (subject, kind, shop_id, erased_at) VALUES (p_user, 'USER', p_shop, p_now)
        ON CONFLICT DO NOTHING;
END $$;
