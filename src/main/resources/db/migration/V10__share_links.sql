CREATE TABLE share_links (
    id                uuid        NOT NULL,
    shop_id           uuid        NOT NULL,
    vehicle_id        uuid        NOT NULL,
    service_record_id uuid,
    token_hash        varchar(64) NOT NULL,
    created_by        uuid        NOT NULL,
    created_at        timestamptz NOT NULL,
    expires_at        timestamptz NOT NULL,
    CONSTRAINT pk_share_links PRIMARY KEY (id),
    CONSTRAINT uq_share_links_shop_id UNIQUE (shop_id, id),
    CONSTRAINT uq_share_links_token UNIQUE (token_hash),
    CONSTRAINT fk_share_links_vehicle FOREIGN KEY (shop_id, vehicle_id) REFERENCES vehicles (shop_id, id),
    CONSTRAINT fk_share_links_record FOREIGN KEY (shop_id, service_record_id) REFERENCES service_records (shop_id, id),
    CONSTRAINT fk_share_links_user FOREIGN KEY (shop_id, created_by) REFERENCES users (shop_id, id)
);
CREATE INDEX ix_share_links_vehicle ON share_links (shop_id, vehicle_id, created_at DESC, id DESC);
CREATE INDEX ix_share_links_record ON share_links (shop_id, service_record_id);
