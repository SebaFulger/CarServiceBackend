-- Trusted since PostgreSQL 13, so the role that owns the database may create it without being a superuser.
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- Visits of customers, and the time in which a mechanic is not there. Both in one table, because only then one constraint
-- keeps a mechanic from being booked on a day off.
CREATE TABLE appointments (
    id                  uuid        NOT NULL,
    shop_id             uuid        NOT NULL,
    kind                varchar(10) NOT NULL,
    status              varchar(10) NOT NULL,
    -- Empty while nobody has been chosen. For time off it means that the whole shop is closed.
    mechanic_id         uuid,
    vehicle_id          uuid,
    -- Who has the appointment. Stays when the vehicle is sold.
    customer_id         uuid,
    -- For somebody whose car is not known yet. Emptied 30 days after the appointment.
    contact_name        varchar(120),
    contact_phone       varchar(30),
    notes               varchar(500),
    starts_at           timestamptz NOT NULL,
    ends_at             timestamptz NOT NULL,
    service_record_id   uuid,
    -- The time the customer was told last. Another one in starts_at means that they have to hear about it.
    announced_starts_at timestamptz,
    version             integer     NOT NULL,
    created_at          timestamptz NOT NULL,
    updated_at          timestamptz NOT NULL,
    deleted_at          timestamptz,
    CONSTRAINT pk_appointments PRIMARY KEY (id),
    CONSTRAINT uq_appointments_shop_id UNIQUE (shop_id, id),
    -- These two delete what is left when a shop is erased: visits without a vehicle, and time off.
    CONSTRAINT fk_appointments_shop FOREIGN KEY (shop_id) REFERENCES shops (id) ON DELETE CASCADE,
    CONSTRAINT fk_appointments_mechanic FOREIGN KEY (shop_id, mechanic_id) REFERENCES users (shop_id, id) ON DELETE CASCADE,
    -- And these two when a customer is erased.
    CONSTRAINT fk_appointments_vehicle FOREIGN KEY (shop_id, vehicle_id) REFERENCES vehicles (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_appointments_customer FOREIGN KEY (shop_id, customer_id) REFERENCES customers (shop_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_appointments_record FOREIGN KEY (shop_id, service_record_id)
        REFERENCES service_records (shop_id, id) ON DELETE SET NULL (service_record_id),
    CONSTRAINT ck_appointments_kind CHECK (kind IN ('VISIT', 'TIME_OFF')),
    CONSTRAINT ck_appointments_status CHECK (status IN ('REQUESTED', 'CONFIRMED', 'IN_SHOP', 'DONE', 'CANCELLED', 'NO_SHOW')),
    CONSTRAINT ck_appointments_time CHECK (ends_at > starts_at),
    CONSTRAINT ck_appointments_time_off CHECK (kind = 'VISIT' OR status = 'CONFIRMED'
        AND num_nonnulls(vehicle_id, customer_id, contact_name, contact_phone, service_record_id, announced_starts_at) = 0),
    -- One mechanic, one car at a time. The end does not belong to the time, so 10:00 to 11:00 and 11:00 to 12:00 fit. Only
    -- asked for, finished, cancelled and missed appointments keep nobody busy.
    CONSTRAINT ex_appointments_mechanic EXCLUDE USING gist (
        shop_id WITH =, mechanic_id WITH =, tstzrange(starts_at, ends_at) WITH &&)
        WHERE (mechanic_id IS NOT NULL AND status IN ('CONFIRMED', 'IN_SHOP') AND deleted_at IS NULL)
);
-- The calendar, and tomorrow's appointments for their reminders.
CREATE INDEX ix_appointments_start ON appointments (shop_id, starts_at) WHERE deleted_at IS NULL;
-- The next one of a vehicle, and deleting a vehicle, a customer, a colleague or a job.
CREATE INDEX ix_appointments_vehicle ON appointments (shop_id, vehicle_id, starts_at);
CREATE INDEX ix_appointments_customer ON appointments (shop_id, customer_id);
CREATE INDEX ix_appointments_mechanic ON appointments (shop_id, mechanic_id);
CREATE INDEX ix_appointments_record ON appointments (shop_id, service_record_id);

-- When the shop is open. No row for a day on which it is not, and none at all until somebody has changed the usual hours.
CREATE TABLE opening_hours (
    id      uuid     NOT NULL,
    shop_id uuid     NOT NULL,
    weekday smallint NOT NULL,
    opens   time(0)  NOT NULL,
    closes  time(0)  NOT NULL,
    CONSTRAINT pk_opening_hours PRIMARY KEY (id),
    CONSTRAINT uq_opening_hours_shop_id UNIQUE (shop_id, id),
    CONSTRAINT uq_opening_hours_day UNIQUE (shop_id, weekday),
    CONSTRAINT fk_opening_hours_shop FOREIGN KEY (shop_id) REFERENCES shops (id) ON DELETE CASCADE,
    CONSTRAINT ck_opening_hours_weekday CHECK (weekday BETWEEN 1 AND 7),
    CONSTRAINT ck_opening_hours_time CHECK (closes > opens)
);

-- Settings that nobody but the owner changes, apart from the row of the shop, which nearly every request locks or reads.
CREATE TABLE shop_settings (
    id         uuid        NOT NULL,
    shop_id    uuid        NOT NULL,
    version    integer     NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT pk_shop_settings PRIMARY KEY (id),
    CONSTRAINT uq_shop_settings_shop_id UNIQUE (shop_id, id),
    CONSTRAINT uq_shop_settings_shop UNIQUE (shop_id),
    CONSTRAINT fk_shop_settings_shop FOREIGN KEY (shop_id) REFERENCES shops (id) ON DELETE CASCADE
);

-- Work that is not finished: the first page of the day, and the copy on a phone.
CREATE INDEX ix_service_records_open ON service_records (shop_id, service_date DESC, id DESC)
    WHERE deleted_at IS NULL AND status IN ('DRAFT', 'IN_PROGRESS');
