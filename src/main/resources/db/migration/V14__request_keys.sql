-- One row for each request that a client may send twice, with what it has made. Only ids, so nothing here is about anyone.
CREATE TABLE request_keys (
    id         uuid        NOT NULL,
    shop_id    uuid        NOT NULL,
    key        uuid        NOT NULL,
    operation  varchar(40) NOT NULL,
    -- Filled in by the transaction that adds the row, so nobody ever sees it empty. Not a foreign key: it may be gone.
    result     uuid,
    created_at timestamptz NOT NULL,
    CONSTRAINT pk_request_keys PRIMARY KEY (id),
    CONSTRAINT uq_request_keys_shop_id UNIQUE (shop_id, id),
    CONSTRAINT uq_request_keys_key UNIQUE (shop_id, key),
    -- So purge_shop() does not have to know this table.
    CONSTRAINT fk_request_keys_shop FOREIGN KEY (shop_id) REFERENCES shops (id) ON DELETE CASCADE
);
-- For deleting what is older than 30 days, every night and in all shops.
CREATE INDEX ix_request_keys_created_at ON request_keys (created_at);
