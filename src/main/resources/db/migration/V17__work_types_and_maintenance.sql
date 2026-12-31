-- How often a job of this type comes back, whichever is reached first. Without both nobody is reminded of it.
ALTER TABLE job_templates
    ADD COLUMN interval_km     integer,
    ADD COLUMN interval_months integer,
    ADD CONSTRAINT ck_job_templates_interval CHECK (interval_km BETWEEN 500 AND 500000 AND interval_months BETWEEN 1 AND 240);

-- What was done on which vehicle, by type. Most rows belong to a job and say what its lines cannot: that this was an oil
-- change. One without a job is work that another shop did. done_on is empty until the job is finished, and again after it
-- is deleted, so only what has a day counts.
CREATE TABLE work_types (
    id                uuid    NOT NULL,
    shop_id           uuid    NOT NULL,
    vehicle_id        uuid    NOT NULL,
    job_template_id   uuid    NOT NULL,
    service_record_id uuid,
    done_on           date,
    done_km           integer,
    CONSTRAINT pk_work_types PRIMARY KEY (id),
    CONSTRAINT uq_work_types_shop_id UNIQUE (shop_id, id),
    CONSTRAINT uq_work_types_record UNIQUE (shop_id, service_record_id, job_template_id),
    CONSTRAINT fk_work_types_vehicle FOREIGN KEY (shop_id, vehicle_id) REFERENCES vehicles (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_work_types_template FOREIGN KEY (shop_id, job_template_id)
        REFERENCES job_templates (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_work_types_record FOREIGN KEY (shop_id, service_record_id)
        REFERENCES service_records (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_work_types_km CHECK (done_km >= 0),
    CONSTRAINT ck_work_types_elsewhere CHECK (service_record_id IS NOT NULL OR done_on IS NOT NULL)
);
-- Done elsewhere: one row for each vehicle and type, the last one.
CREATE UNIQUE INDEX uq_work_types_elsewhere ON work_types (shop_id, vehicle_id, job_template_id)
    WHERE service_record_id IS NULL;
-- When was this done last?
CREATE INDEX ix_work_types_last ON work_types (shop_id, vehicle_id, job_template_id, done_on DESC) WHERE done_on IS NOT NULL;
-- The most common work of a period, and deleting a template.
CREATE INDEX ix_work_types_template ON work_types (shop_id, job_template_id);

-- What a vehicle needs again, and when. Made and renewed from work_types whenever work is saved, so a lost row is not lost
-- knowledge, and there is no deleted_at.
CREATE TABLE maintenance_rules (
    id              uuid        NOT NULL,
    shop_id         uuid        NOT NULL,
    vehicle_id      uuid        NOT NULL,
    job_template_id uuid        NOT NULL,
    interval_km     integer,
    interval_months integer,
    -- This vehicle has its own interval. Otherwise the next work takes the one that the template has by then.
    own_interval    boolean     NOT NULL,
    last_done_on    date        NOT NULL,
    last_done_km    integer,
    -- The day on which the vehicle reaches the kilometres, if it goes on as in the last two years. Empty if nobody can know.
    estimated_on    date,
    next_due_km     integer GENERATED ALWAYS AS (last_done_km + interval_km) STORED,
    next_due_on     date GENERATED ALWAYS AS ((last_done_on + make_interval(months => interval_months))::date) STORED,
    -- The one day that lists and messages go by. A generated column cannot read another one.
    due_on          date GENERATED ALWAYS AS (
        least((last_done_on + make_interval(months => interval_months))::date, estimated_on)) STORED,
    version         integer     NOT NULL,
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    CONSTRAINT pk_maintenance_rules PRIMARY KEY (id),
    CONSTRAINT uq_maintenance_rules_shop_id UNIQUE (shop_id, id),
    CONSTRAINT uq_maintenance_rules_type UNIQUE (shop_id, vehicle_id, job_template_id),
    CONSTRAINT fk_maintenance_rules_vehicle FOREIGN KEY (shop_id, vehicle_id)
        REFERENCES vehicles (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_maintenance_rules_template FOREIGN KEY (shop_id, job_template_id)
        REFERENCES job_templates (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_maintenance_rules_interval CHECK (coalesce(interval_km, interval_months) IS NOT NULL
        AND interval_km BETWEEN 500 AND 500000 AND interval_months BETWEEN 1 AND 240),
    CONSTRAINT ck_maintenance_rules_km CHECK (last_done_km >= 0)
);
-- What is due in a shop: the list, the numbers of the day, and the messages.
CREATE INDEX ix_maintenance_rules_due ON maintenance_rules (shop_id, due_on);
CREATE INDEX ix_maintenance_rules_template ON maintenance_rules (shop_id, job_template_id);

-- The three papers of the vehicles of a shop, for the same questions.
CREATE INDEX ix_vehicles_inspection ON vehicles (shop_id, inspection_expires_on) WHERE deleted_at IS NULL;
CREATE INDEX ix_vehicles_insurance ON vehicles (shop_id, insurance_expires_on) WHERE deleted_at IS NULL;
CREATE INDEX ix_vehicles_road_tax ON vehicles (shop_id, road_tax_expires_on) WHERE deleted_at IS NULL;
