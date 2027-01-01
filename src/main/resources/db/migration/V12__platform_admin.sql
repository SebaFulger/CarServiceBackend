CREATE TABLE platform_admins (
    id            uuid         NOT NULL,
    email         varchar(254) NOT NULL,
    password_hash varchar(100) NOT NULL,
    created_at    timestamptz  NOT NULL,
    CONSTRAINT pk_platform_admins PRIMARY KEY (id),
    CONSTRAINT uq_platform_admins_email UNIQUE (email),
    CONSTRAINT ck_platform_admins_email_lowercase CHECK (email = lower(email))
);
CREATE TABLE platform_admin_sessions (
    token_hash varchar(64) NOT NULL,
    admin_id   uuid        NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    CONSTRAINT pk_platform_admin_sessions PRIMARY KEY (token_hash),
    CONSTRAINT fk_platform_admin_sessions_admin FOREIGN KEY (admin_id) REFERENCES platform_admins (id) ON DELETE CASCADE
);
CREATE INDEX ix_platform_admin_sessions_admin ON platform_admin_sessions (admin_id);

-- All that a platform admin may know about a shop: its name, its state and how much it uses.
CREATE VIEW shop_usage AS
SELECT shop.id, shop.name, shop.status, shop.closed_at, shop.created_at, shop.version,
       (SELECT count(*) FROM users WHERE shop_id = shop.id AND deleted_at IS NULL) AS users,
       (SELECT count(*) FROM customers WHERE shop_id = shop.id) AS customers,
       (SELECT count(*) FROM vehicles WHERE shop_id = shop.id AND deleted_at IS NULL) AS vehicles,
       (SELECT count(*) FROM service_records WHERE shop_id = shop.id AND deleted_at IS NULL) AS service_records,
       (SELECT coalesce(sum(size_bytes), 0) FROM attachments WHERE shop_id = shop.id) AS stored_bytes,
       (SELECT max(created_at) FROM user_sessions WHERE shop_id = shop.id) AS last_sign_in_at
FROM shops shop;
