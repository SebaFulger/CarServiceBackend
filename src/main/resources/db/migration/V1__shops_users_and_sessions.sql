CREATE TABLE shops (
    id         uuid         NOT NULL,
    name       varchar(120) NOT NULL,
    tax_id     varchar(20),
    phone      varchar(30),
    address    varchar(200),
    city       varchar(80),
    currency   varchar(3)   NOT NULL,
    time_zone  varchar(50)  NOT NULL,
    status     varchar(20)  NOT NULL,
    version    integer      NOT NULL,
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL,
    deleted_at timestamptz,
    CONSTRAINT pk_shops PRIMARY KEY (id),
    CONSTRAINT ck_shops_status CHECK (status IN ('ACTIVE', 'SUSPENDED'))
);

CREATE TABLE users (
    id            uuid         NOT NULL,
    shop_id       uuid         NOT NULL,
    email         varchar(254) NOT NULL,
    full_name     varchar(120) COLLATE "ro-x-icu" NOT NULL,
    password_hash varchar(100) NOT NULL,
    role          varchar(20)  NOT NULL,
    active        boolean      NOT NULL,
    version       integer      NOT NULL,
    created_at    timestamptz  NOT NULL,
    updated_at    timestamptz  NOT NULL,
    deleted_at    timestamptz,
    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT uq_users_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_users_shop FOREIGN KEY (shop_id) REFERENCES shops (id),
    CONSTRAINT ck_users_role CHECK (role IN ('OWNER', 'MECHANIC', 'READ_ONLY')),
    CONSTRAINT ck_users_email_lowercase CHECK (email = lower(email))
);

-- One account per email on the whole platform: sign-in has no shop to choose from.
CREATE UNIQUE INDEX uq_users_email ON users (email) WHERE deleted_at IS NULL;

CREATE TABLE user_sessions (
    id         uuid        NOT NULL,
    shop_id    uuid        NOT NULL,
    user_id    uuid        NOT NULL,
    client     varchar(10) NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    CONSTRAINT pk_user_sessions PRIMARY KEY (id),
    CONSTRAINT uq_user_sessions_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_user_sessions_user FOREIGN KEY (shop_id, user_id) REFERENCES users (shop_id, id),
    CONSTRAINT ck_user_sessions_client CHECK (client IN ('WEB', 'MOBILE'))
);

CREATE INDEX ix_user_sessions_user ON user_sessions (shop_id, user_id);
CREATE INDEX ix_user_sessions_expires_at ON user_sessions (expires_at);

CREATE TABLE refresh_tokens (
    id         uuid        NOT NULL,
    shop_id    uuid        NOT NULL,
    session_id uuid        NOT NULL,
    parent_id  uuid,
    token_hash varchar(64) NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    retired_at timestamptz,
    CONSTRAINT pk_refresh_tokens PRIMARY KEY (id),
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash),
    CONSTRAINT uq_refresh_tokens_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_refresh_tokens_session FOREIGN KEY (shop_id, session_id)
        REFERENCES user_sessions (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_refresh_tokens_parent FOREIGN KEY (shop_id, parent_id) REFERENCES refresh_tokens (shop_id, id)
);

-- Deleting a session looks up its tokens, and each token's child.
CREATE INDEX ix_refresh_tokens_session ON refresh_tokens (shop_id, session_id);
CREATE INDEX ix_refresh_tokens_parent ON refresh_tokens (shop_id, parent_id);

-- A session has one usable refresh token at any moment, whatever the application does.
-- Hibernate writes inserts before updates, so flush the old token as used before saving the new one.
CREATE UNIQUE INDEX uq_refresh_tokens_current ON refresh_tokens (session_id)
    WHERE used_at IS NULL AND retired_at IS NULL;

-- Not tenant data: attempts are counted for unknown emails too, so there may be no shop.
CREATE TABLE login_throttles (
    email_hash varchar(64) NOT NULL,
    attempts   integer     NOT NULL,
    resets_at  timestamptz NOT NULL,
    CONSTRAINT pk_login_throttles PRIMARY KEY (email_hash)
);
