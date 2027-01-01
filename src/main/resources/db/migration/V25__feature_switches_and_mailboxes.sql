-- What a platform admin has switched off and on again. Only added to: the newest row of a feature is its state, and no row means
-- on. There is no check on the name, because an older release has to live with one that it does not know.
CREATE TABLE feature_changes (
    id         uuid         NOT NULL,
    feature    varchar(30)  NOT NULL,
    enabled    boolean      NOT NULL,
    reason     varchar(500) NOT NULL,
    -- Not a foreign key: who was removed has still done it.
    admin_id   uuid         NOT NULL,
    changed_at timestamptz  NOT NULL,
    CONSTRAINT pk_feature_changes PRIMARY KEY (id)
);
-- The state, and the last ten changes.
CREATE INDEX ix_feature_changes_feature ON feature_changes (feature, changed_at DESC, id DESC);

-- One mailbox has many spellings, and limits, stops and refusals count it once: small letters, nothing after the first +, and for
-- Gmail no dots and one domain. The same as MailboxKey in Java. Only for comparing: messages go to the address as it was typed.
CREATE FUNCTION mailbox_key(address text) RETURNS text
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
    RETURN CASE
        WHEN address !~ '^[^@]+@[^@]+$' THEN address
        WHEN lower(split_part(address, '@', 2)) IN ('gmail.com', 'googlemail.com')
            THEN replace(regexp_replace(lower(split_part(address, '@', 1)), '(.)[+].*$', '\1'), '.', '') || '@gmail.com'
        ELSE regexp_replace(lower(split_part(address, '@', 1)), '(.)[+].*$', '\1') || '@' || lower(split_part(address, '@', 2))
    END;
-- What a mailbox got today, and whether it was refused.
CREATE INDEX ix_customer_messages_mailbox ON customer_messages (shop_id, mailbox_key(recipient));
DROP INDEX ix_customer_messages_recipient;
