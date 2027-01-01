CREATE TABLE audit_log (
    id           uuid        NOT NULL,
    shop_id      uuid        NOT NULL,
    occurred_at  timestamptz NOT NULL,
    actor_kind   varchar(20) NOT NULL,
    user_id      uuid,
    action       varchar(40) NOT NULL,
    subject_type varchar(30) NOT NULL,
    -- Not a foreign key: it stays when the subject is erased, and then says nothing about anyone.
    subject      uuid        NOT NULL,
    changes      jsonb,
    reason       varchar(500),
    CONSTRAINT pk_audit_log PRIMARY KEY (id),
    CONSTRAINT uq_audit_log_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_audit_log_shop FOREIGN KEY (shop_id) REFERENCES shops (id),
    CONSTRAINT fk_audit_log_user FOREIGN KEY (shop_id, user_id) REFERENCES users (shop_id, id),
    CONSTRAINT ck_audit_log_actor CHECK (actor_kind IN ('USER', 'SYSTEM', 'PLATFORM_ADMIN')
        AND (actor_kind = 'USER') = (user_id IS NOT NULL))
);
CREATE INDEX ix_audit_log_time ON audit_log (shop_id, occurred_at DESC, id DESC);
CREATE INDEX ix_audit_log_subject ON audit_log (shop_id, subject, occurred_at DESC, id DESC);

CREATE FUNCTION refuse_audit_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    -- Set only inside erase_customer() and purge_shop(), and only until their transaction ends.
    IF current_setting('carservice.erasing', true) = 'on' THEN
        RETURN CASE TG_OP WHEN 'DELETE' THEN OLD ELSE NEW END;
    END IF;
    RAISE EXCEPTION 'audit_log is append-only';
END $$;
CREATE TRIGGER tr_audit_log_append_only BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION refuse_audit_change();
CREATE TRIGGER tr_audit_log_no_truncate BEFORE TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_audit_change();
