ALTER TABLE service_records
    -- The default is for the release before this one, whose work is always finished. It goes one release later.
    ADD COLUMN status        varchar(20) NOT NULL DEFAULT 'DONE',
    ADD COLUMN warranty_note varchar(200),
    ADD CONSTRAINT ck_service_records_status CHECK (status IN ('DRAFT', 'IN_PROGRESS', 'DONE', 'INVOICED'));

CREATE TABLE work_lines (
    id                uuid           NOT NULL,
    shop_id           uuid           NOT NULL,
    service_record_id uuid           NOT NULL,
    position          integer        NOT NULL,
    kind              varchar(10)    NOT NULL,
    description       varchar(200)   NOT NULL,
    quantity          numeric(9, 3)  NOT NULL,
    unit_price        numeric(12, 2) NOT NULL,
    line_total        numeric(12, 2) NOT NULL GENERATED ALWAYS AS (round(quantity * unit_price, 2)) STORED,
    CONSTRAINT pk_work_lines PRIMARY KEY (id),
    CONSTRAINT uq_work_lines_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_work_lines_record FOREIGN KEY (shop_id, service_record_id)
        REFERENCES service_records (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_work_lines_kind CHECK (kind IN ('LABOR', 'PART')),
    CONSTRAINT ck_work_lines_quantity CHECK (quantity > 0),
    CONSTRAINT ck_work_lines_price CHECK (unit_price >= 0)
);
-- One line for each amount, so that a total is always the sum of its lines. The text is the first line of what the
-- shop wrote itself.
INSERT INTO work_lines (id, shop_id, service_record_id, position, kind, description, quantity, unit_price)
SELECT gen_random_uuid(), shop_id, id, 0, 'LABOR', left(split_part(description, E'\n', 1), 200), 1, total
FROM service_records WHERE total > 0;
CREATE INDEX ix_work_lines_record ON work_lines (shop_id, service_record_id, position);

CREATE FUNCTION legacy_record_total() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    work service_records%ROWTYPE;
BEGIN
    -- At the end of the transaction: the row as it is now, not as it was when the trigger was queued.
    SELECT * INTO work FROM service_records WHERE id = NEW.id;
    IF NOT FOUND OR work.total = (SELECT coalesce(sum(line_total), 0) FROM work_lines
                                  WHERE shop_id = work.shop_id AND service_record_id = work.id) THEN
        RETURN NULL;
    END IF;
    -- Only the release before this one writes a total without lines.
    DELETE FROM work_lines WHERE shop_id = work.shop_id AND service_record_id = work.id;
    INSERT INTO work_lines (id, shop_id, service_record_id, position, kind, description, quantity, unit_price)
    SELECT gen_random_uuid(), work.shop_id, work.id, 0, 'LABOR', left(split_part(work.description, E'\n', 1), 200), 1, work.total
    WHERE work.total > 0;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER tr_service_records_legacy_total AFTER INSERT OR UPDATE OF total ON service_records
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION legacy_record_total();

CREATE TABLE job_templates (
    id            uuid         NOT NULL,
    shop_id       uuid         NOT NULL,
    name          varchar(120) COLLATE "ro-x-icu" NOT NULL,
    description   varchar(4000),
    warranty_note varchar(200),
    version       integer      NOT NULL,
    created_at    timestamptz  NOT NULL,
    updated_at    timestamptz  NOT NULL,
    deleted_at    timestamptz,
    CONSTRAINT pk_job_templates PRIMARY KEY (id),
    CONSTRAINT uq_job_templates_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_job_templates_shop FOREIGN KEY (shop_id) REFERENCES shops (id)
);
CREATE UNIQUE INDEX uq_job_templates_name ON job_templates (shop_id, search_key(name)) WHERE deleted_at IS NULL;

CREATE TABLE job_template_lines (
    id              uuid          NOT NULL,
    shop_id         uuid          NOT NULL,
    job_template_id uuid          NOT NULL,
    position        integer       NOT NULL,
    kind            varchar(10)   NOT NULL,
    description     varchar(200)  NOT NULL,
    quantity        numeric(9, 3) NOT NULL,
    unit_price      numeric(12, 2),
    CONSTRAINT pk_job_template_lines PRIMARY KEY (id),
    CONSTRAINT uq_job_template_lines_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_job_template_lines_template FOREIGN KEY (shop_id, job_template_id)
        REFERENCES job_templates (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_job_template_lines_kind CHECK (kind IN ('LABOR', 'PART')),
    CONSTRAINT ck_job_template_lines_quantity CHECK (quantity > 0),
    CONSTRAINT ck_job_template_lines_price CHECK (unit_price >= 0)
);
CREATE INDEX ix_job_template_lines_template ON job_template_lines (shop_id, job_template_id, position);
