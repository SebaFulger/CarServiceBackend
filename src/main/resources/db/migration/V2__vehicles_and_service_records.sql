CREATE EXTENSION IF NOT EXISTS unaccent;

-- Search ignores case and diacritics: "stefan" finds "Ștefan". unaccent() itself is only STABLE,
-- so generated columns need this wrapper. Names are qualified because a restore runs
-- with an empty search_path.
CREATE FUNCTION search_key(value text) RETURNS text
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
    RETURN lower(public.unaccent('public.unaccent'::regdictionary, value) COLLATE "und-x-icu");

CREATE TABLE vehicles (
    id             uuid         NOT NULL,
    shop_id        uuid         NOT NULL,
    license_plate  varchar(12)  NOT NULL,
    vin            varchar(17),
    brand          varchar(60)  COLLATE "ro-x-icu" NOT NULL,
    model          varchar(60)  COLLATE "ro-x-icu" NOT NULL,
    year           integer,
    customer_name  varchar(120) COLLATE "ro-x-icu",
    customer_phone varchar(30),
    search_text    text GENERATED ALWAYS AS (search_key(
        license_plate || ' ' || coalesce(vin, '') || ' ' || brand || ' ' || model || ' '
            || coalesce(customer_name, '') || ' '
            || regexp_replace(coalesce(customer_phone, ''), '[^0-9]', '', 'g'))) STORED,
    version        integer      NOT NULL,
    created_at     timestamptz  NOT NULL,
    updated_at     timestamptz  NOT NULL,
    deleted_at     timestamptz,
    CONSTRAINT pk_vehicles PRIMARY KEY (id),
    CONSTRAINT uq_vehicles_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_vehicles_shop FOREIGN KEY (shop_id) REFERENCES shops (id),
    CONSTRAINT ck_vehicles_year CHECK (year >= 1900)
);

CREATE UNIQUE INDEX uq_vehicles_license_plate ON vehicles (shop_id, license_plate) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uq_vehicles_vin ON vehicles (shop_id, vin) WHERE deleted_at IS NULL;
CREATE INDEX ix_vehicles_created_at ON vehicles (shop_id, created_at DESC, id DESC) WHERE deleted_at IS NULL;

CREATE TABLE service_records (
    id           uuid          NOT NULL,
    shop_id      uuid          NOT NULL,
    vehicle_id   uuid          NOT NULL,
    mechanic_id  uuid          NOT NULL,
    service_date date          NOT NULL,
    mileage_km   integer       NOT NULL,
    description  varchar(4000) NOT NULL,
    total        numeric(12, 2) NOT NULL,
    search_text  text GENERATED ALWAYS AS (search_key(description)) STORED,
    version      integer       NOT NULL,
    created_at   timestamptz   NOT NULL,
    updated_at   timestamptz   NOT NULL,
    deleted_at   timestamptz,
    CONSTRAINT pk_service_records PRIMARY KEY (id),
    CONSTRAINT uq_service_records_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_service_records_vehicle FOREIGN KEY (shop_id, vehicle_id) REFERENCES vehicles (shop_id, id),
    CONSTRAINT fk_service_records_mechanic FOREIGN KEY (shop_id, mechanic_id) REFERENCES users (shop_id, id),
    CONSTRAINT ck_service_records_mileage CHECK (mileage_km >= 0),
    CONSTRAINT ck_service_records_total CHECK (total >= 0)
);

CREATE INDEX ix_service_records_date ON service_records (shop_id, service_date DESC, id DESC) WHERE deleted_at IS NULL;
CREATE INDEX ix_service_records_vehicle ON service_records (shop_id, vehicle_id, service_date DESC, id DESC) WHERE deleted_at IS NULL;
CREATE INDEX ix_service_records_mechanic ON service_records (shop_id, mechanic_id, service_date DESC, id DESC) WHERE deleted_at IS NULL;
