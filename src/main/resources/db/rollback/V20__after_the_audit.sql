-- Loses nothing. Time off that was deleted stays deleted, and the release before only marks it again.
-- The one from V16.
CREATE OR REPLACE FUNCTION erase_user(p_shop uuid, p_user uuid, p_name text, p_now timestamptz) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
    PERFORM FROM users WHERE shop_id = p_shop AND id = p_user FOR NO KEY UPDATE;
    IF NOT FOUND THEN
        RETURN;
    END IF;
    DELETE FROM user_sessions WHERE shop_id = p_shop AND user_id = p_user;
    DELETE FROM account_links WHERE shop_id = p_shop AND user_id = p_user;
    DELETE FROM invitations WHERE shop_id = p_shop AND invited_by = p_user;
    UPDATE users
       SET email = p_user || '@deleted.invalid', full_name = p_name, password_hash = '-', active = false,
           deleted_at = coalesce(deleted_at, p_now), updated_at = p_now, version = version + 1
     WHERE shop_id = p_shop AND id = p_user;
    INSERT INTO erasures (subject, kind, shop_id, erased_at) VALUES (p_user, 'USER', p_shop, p_now)
        ON CONFLICT DO NOTHING;
END $$;
DROP TRIGGER tr_appointments_time_off ON appointments;
DROP FUNCTION delete_time_off();
DROP INDEX ix_customer_messages_recipient;
DELETE FROM flyway_schema_history WHERE version = '20';
