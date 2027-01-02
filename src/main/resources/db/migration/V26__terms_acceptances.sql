-- That an owner has accepted the terms and the processing agreement for the shop: who, which version and when.
CREATE TABLE terms_acceptances (
    id          uuid        NOT NULL,
    shop_id     uuid        NOT NULL,
    user_id     uuid        NOT NULL,
    version     date        NOT NULL,
    accepted_at timestamptz NOT NULL,
    CONSTRAINT pk_terms_acceptances PRIMARY KEY (id),
    CONSTRAINT uq_terms_acceptances_shop_id UNIQUE (shop_id, id),
    -- Once for a shop and a version, and finding it.
    CONSTRAINT uq_terms_acceptances_version UNIQUE (shop_id, version),
    CONSTRAINT fk_terms_acceptances_shop FOREIGN KEY (shop_id) REFERENCES shops (id) ON DELETE CASCADE,
    CONSTRAINT fk_terms_acceptances_user FOREIGN KEY (shop_id, user_id) REFERENCES users (shop_id, id) ON DELETE CASCADE
);
-- Deleting the users of a shop.
CREATE INDEX ix_terms_acceptances_user ON terms_acceptances (shop_id, user_id);
