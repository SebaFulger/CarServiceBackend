-- Someone who has not confirmed the address yet. Not tenant data: there is no shop and no account until then.
CREATE TABLE registrations (
    id            uuid         NOT NULL,
    email         varchar(254) NOT NULL,
    shop_name     varchar(120) NOT NULL,
    full_name     varchar(120) NOT NULL,
    password_hash varchar(100) NOT NULL,
    language      varchar(2)   NOT NULL,
    token_hash    varchar(64),
    created_at    timestamptz  NOT NULL,
    expires_at    timestamptz  NOT NULL,
    CONSTRAINT pk_registrations PRIMARY KEY (id),
    CONSTRAINT uq_registrations_token UNIQUE (token_hash),
    CONSTRAINT ck_registrations_language CHECK (language IN ('RO', 'EN'))
);

ALTER TABLE shops
    -- The default is for the release before this one, which does not know the column.
    ADD COLUMN language      varchar(2) NOT NULL DEFAULT 'RO',
    ADD COLUMN email         varchar(254),
    ADD COLUMN website       varchar(200),
    ADD COLUMN report_footer varchar(500),
    ADD COLUMN labour_rate   numeric(12, 2),
    ADD CONSTRAINT ck_shops_language CHECK (language IN ('RO', 'EN')),
    ADD CONSTRAINT ck_shops_labour_rate CHECK (labour_rate >= 0);

CREATE TABLE invitations (
    id          uuid         NOT NULL,
    shop_id     uuid         NOT NULL,
    email       varchar(254) NOT NULL,
    role        varchar(20)  NOT NULL,
    invited_by  uuid         NOT NULL,
    token_hash  varchar(64),
    created_at  timestamptz  NOT NULL,
    expires_at  timestamptz  NOT NULL,
    CONSTRAINT pk_invitations PRIMARY KEY (id),
    CONSTRAINT uq_invitations_shop_id UNIQUE (shop_id, id),
    CONSTRAINT uq_invitations_email UNIQUE (shop_id, email),
    CONSTRAINT uq_invitations_token UNIQUE (token_hash),
    CONSTRAINT fk_invitations_user FOREIGN KEY (shop_id, invited_by) REFERENCES users (shop_id, id),
    CONSTRAINT ck_invitations_role CHECK (role IN ('OWNER', 'MECHANIC', 'READ_ONLY')),
    CONSTRAINT ck_invitations_email_lowercase CHECK (email = lower(email))
);
CREATE INDEX ix_invitations_user ON invitations (shop_id, invited_by);

CREATE TABLE account_links (
    id         uuid        NOT NULL,
    shop_id    uuid        NOT NULL,
    user_id    uuid        NOT NULL,
    kind       varchar(20) NOT NULL,
    new_email  varchar(254),
    token_hash varchar(64),
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    CONSTRAINT pk_account_links PRIMARY KEY (id),
    CONSTRAINT uq_account_links_shop_id UNIQUE (shop_id, id),
    CONSTRAINT uq_account_links_kind UNIQUE (shop_id, user_id, kind),
    CONSTRAINT uq_account_links_token UNIQUE (token_hash),
    CONSTRAINT fk_account_links_user FOREIGN KEY (shop_id, user_id) REFERENCES users (shop_id, id),
    CONSTRAINT ck_account_links_kind CHECK (kind IN ('RESET_PASSWORD', 'CHANGE_EMAIL')
        AND (kind = 'CHANGE_EMAIL') = (new_email IS NOT NULL))
);

-- What has to be sent, never the text or a link. Not tenant data: a reset may name an address without an account.
CREATE TABLE outgoing_emails (
    id         uuid         NOT NULL,
    kind       varchar(30)  NOT NULL,
    recipient  varchar(254) NOT NULL,
    shop_id    uuid,
    reference  uuid,
    created_at timestamptz  NOT NULL,
    due_at     timestamptz  NOT NULL,
    attempts   integer      NOT NULL DEFAULT 0,
    sent_at    timestamptz,
    CONSTRAINT pk_outgoing_emails PRIMARY KEY (id),
    CONSTRAINT fk_outgoing_emails_shop FOREIGN KEY (shop_id) REFERENCES shops (id) ON DELETE CASCADE
);
CREATE INDEX ix_outgoing_emails_due ON outgoing_emails (due_at) WHERE sent_at IS NULL;
CREATE INDEX ix_outgoing_emails_recipient ON outgoing_emails (recipient, created_at);
CREATE INDEX ix_outgoing_emails_shop ON outgoing_emails (shop_id);
