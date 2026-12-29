-- Files to delete from the storage. Not tenant data: the shop may be gone by then.
CREATE TABLE stored_object_deletions (
    object_key varchar(100) NOT NULL,
    due_at     timestamptz  NOT NULL,
    CONSTRAINT pk_stored_object_deletions PRIMARY KEY (object_key)
);
CREATE INDEX ix_stored_object_deletions_due ON stored_object_deletions (due_at);

CREATE TABLE attachments (
    id                uuid         NOT NULL,
    shop_id           uuid         NOT NULL,
    vehicle_id        uuid         NOT NULL,
    service_record_id uuid,
    kind              varchar(10)  NOT NULL,
    file_name         varchar(200) NOT NULL,
    content_type      varchar(50)  NOT NULL,
    size_bytes        integer      NOT NULL,
    uploaded_by       uuid         NOT NULL,
    created_at        timestamptz  NOT NULL,
    CONSTRAINT pk_attachments PRIMARY KEY (id),
    CONSTRAINT uq_attachments_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_attachments_vehicle FOREIGN KEY (shop_id, vehicle_id) REFERENCES vehicles (shop_id, id),
    CONSTRAINT fk_attachments_record FOREIGN KEY (shop_id, service_record_id) REFERENCES service_records (shop_id, id),
    CONSTRAINT fk_attachments_user FOREIGN KEY (shop_id, uploaded_by) REFERENCES users (shop_id, id),
    CONSTRAINT ck_attachments_kind CHECK (kind IN ('BEFORE', 'AFTER', 'OTHER')),
    CONSTRAINT ck_attachments_type CHECK (content_type IN ('image/jpeg', 'image/png', 'application/pdf')),
    CONSTRAINT ck_attachments_size CHECK (size_bytes > 0)
);
CREATE INDEX ix_attachments_vehicle ON attachments (shop_id, vehicle_id, created_at DESC, id DESC);
CREATE INDEX ix_attachments_record ON attachments (shop_id, service_record_id);

ALTER TABLE shops ADD COLUMN logo_key varchar(100);
