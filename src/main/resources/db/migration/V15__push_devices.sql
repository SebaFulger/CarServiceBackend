-- Where a phone gets its notifications. It belongs to a session and to no shop of its own: two people of two shops can
-- use one phone after each other, and the address then moves to the new session.
CREATE TABLE push_devices (
    session_id uuid          NOT NULL,
    user_id    uuid          NOT NULL,
    platform   varchar(10)   NOT NULL,
    token      varchar(1024) NOT NULL,
    updated_at timestamptz   NOT NULL,
    CONSTRAINT pk_push_devices PRIMARY KEY (session_id),
    -- One phone, one session.
    CONSTRAINT uq_push_devices_token UNIQUE (token),
    CONSTRAINT fk_push_devices_session FOREIGN KEY (session_id) REFERENCES user_sessions (id) ON DELETE CASCADE,
    CONSTRAINT ck_push_devices_platform CHECK (platform IN ('IOS', 'ANDROID'))
);
CREATE INDEX ix_push_devices_user ON push_devices (user_id);

-- A session is first ended and deleted at night. In between, nobody may get a message for it, whoever ended it and why.
CREATE FUNCTION forget_push_device() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    DELETE FROM push_devices WHERE session_id = NEW.id;
    RETURN NULL;
END $$;
CREATE TRIGGER tr_user_sessions_forget_push_device AFTER UPDATE OF revoked_at ON user_sessions
    FOR EACH ROW WHEN (NEW.revoked_at IS NOT NULL) EXECUTE FUNCTION forget_push_device();
