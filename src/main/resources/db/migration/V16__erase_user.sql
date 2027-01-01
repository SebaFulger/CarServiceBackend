ALTER TABLE erasures DROP CONSTRAINT ck_erasures_kind;
ALTER TABLE erasures ADD CONSTRAINT ck_erasures_kind CHECK (kind IN ('CUSTOMER', 'SHOP', 'USER'));

-- The row stays, because work, files and the log point to it. Nothing in it says who it was. The caller has locked the
-- shop and knows that another owner is left. p_name is what the history shows from now on.
CREATE FUNCTION erase_user(p_shop uuid, p_user uuid, p_name text, p_now timestamptz) RETURNS void LANGUAGE plpgsql AS $$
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
