-- "+40 744 123 456", "0040744123456" and "0744123456" are one number. Others keep their digits.
CREATE FUNCTION phone_key(value text) RETURNS text
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
    RETURN regexp_replace(regexp_replace(value, '[^0-9]', '', 'g'), '^(00)?40(?=[0-9]{9}$)', '0');

CREATE TABLE customers (
    id                   uuid         NOT NULL,
    shop_id              uuid         NOT NULL,
    name                 varchar(120) COLLATE "ro-x-icu" NOT NULL,
    phone                varchar(30),
    email                varchar(254),
    address              varchar(200),
    notes                varchar(2000),
    preferred_channel    varchar(10),
    sms_consent_at       timestamptz,
    email_consent_at     timestamptz,
    marketing_consent_at timestamptz,
    search_text          text GENERATED ALWAYS AS (search_key(
        name || ' ' || coalesce(email, '') || ' ' || coalesce(phone_key(phone), '') || ' '
            || regexp_replace(coalesce(phone, ''), '[^0-9]', '', 'g'))) STORED,
    version              integer      NOT NULL,
    created_at           timestamptz  NOT NULL,
    updated_at           timestamptz  NOT NULL,
    archived_at          timestamptz,
    CONSTRAINT pk_customers PRIMARY KEY (id),
    CONSTRAINT uq_customers_shop_id UNIQUE (shop_id, id),
    CONSTRAINT fk_customers_shop FOREIGN KEY (shop_id) REFERENCES shops (id),
    CONSTRAINT ck_customers_channel CHECK (preferred_channel IN ('PHONE', 'SMS', 'EMAIL'))
);
CREATE INDEX ix_customers_name ON customers (shop_id, name, id);

ALTER TABLE vehicles ADD COLUMN customer_id uuid;
ALTER TABLE service_records ADD COLUMN customer_id uuid;

-- One customer for each name and phone of a shop. A name without a phone may be two people, so each car keeps its own.
CREATE TEMPORARY TABLE carried ON COMMIT DROP AS
SELECT id AS vehicle_id, shop_id, coalesce(customer_name, customer_phone) AS name, customer_phone AS phone,
       created_at, deleted_at,
       first_value(id) OVER (
           PARTITION BY shop_id, search_key(regexp_replace(btrim(coalesce(customer_name, customer_phone)), '\s+', ' ', 'g')),
                        phone_key(customer_phone), CASE WHEN customer_phone IS NULL THEN id END
           ORDER BY id) AS first_vehicle_id
FROM vehicles
WHERE customer_name IS NOT NULL OR customer_phone IS NOT NULL;

-- The newest car has the spelling that is most likely right.
CREATE TEMPORARY TABLE carried_customers ON COMMIT DROP AS
SELECT first_vehicle_id, shop_id, gen_random_uuid() AS customer_id,
       (array_agg(name ORDER BY deleted_at IS NOT NULL, created_at DESC, vehicle_id))[1] AS name,
       (array_agg(phone ORDER BY deleted_at IS NOT NULL, created_at DESC, vehicle_id))[1] AS phone,
       min(created_at) AS created_at, max(created_at) AS updated_at,
       CASE WHEN bool_and(deleted_at IS NOT NULL) THEN max(deleted_at) END AS archived_at
FROM carried GROUP BY first_vehicle_id, shop_id;

INSERT INTO customers (id, shop_id, name, phone, version, created_at, updated_at, archived_at)
SELECT customer_id, shop_id, name, phone, 0, created_at, updated_at, archived_at FROM carried_customers;

UPDATE vehicles SET customer_id = carried_customers.customer_id
FROM carried JOIN carried_customers USING (first_vehicle_id)
WHERE vehicles.id = carried.vehicle_id;
UPDATE service_records work SET customer_id = vehicle.customer_id
FROM vehicles vehicle WHERE vehicle.id = work.vehicle_id AND vehicle.customer_id IS NOT NULL;

ALTER TABLE vehicles ADD CONSTRAINT fk_vehicles_customer FOREIGN KEY (shop_id, customer_id)
    REFERENCES customers (shop_id, id);
ALTER TABLE service_records ADD CONSTRAINT fk_service_records_customer FOREIGN KEY (shop_id, customer_id)
    REFERENCES customers (shop_id, id) ON DELETE SET NULL (customer_id);
CREATE INDEX ix_vehicles_customer ON vehicles (shop_id, customer_id);
CREATE INDEX ix_service_records_customer ON service_records (shop_id, customer_id, service_date DESC, id DESC);

-- For the release before this one, which knows only customer_name and customer_phone. All of it goes one release later.
CREATE FUNCTION legacy_vehicle_customer() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    owner customers%ROWTYPE;
BEGIN
    IF TG_OP = 'INSERT' AND NEW.customer_id IS NOT NULL
        OR TG_OP = 'UPDATE' AND NEW.customer_id IS DISTINCT FROM OLD.customer_id THEN
        -- The new API has named the customer. The old one reads the copy.
        SELECT * INTO owner FROM customers WHERE shop_id = NEW.shop_id AND id = NEW.customer_id;
        NEW.customer_name := owner.name;
        NEW.customer_phone := owner.phone;
        RETURN NEW;
    END IF;
    IF TG_OP = 'UPDATE' AND NEW.customer_name IS NOT DISTINCT FROM OLD.customer_name
        AND NEW.customer_phone IS NOT DISTINCT FROM OLD.customer_phone THEN
        RETURN NEW;
    END IF;
    IF EXISTS (SELECT FROM customers WHERE shop_id = NEW.shop_id AND id = NEW.customer_id
               AND name IS NOT DISTINCT FROM NEW.customer_name AND phone IS NOT DISTINCT FROM NEW.customer_phone) THEN
        -- The copy follows a customer who has just been renamed.
        RETURN NEW;
    END IF;
    IF NEW.customer_name IS NULL AND NEW.customer_phone IS NULL THEN
        NEW.customer_id := NULL;
        RETURN NEW;
    END IF;
    SELECT * INTO owner FROM customers
    WHERE shop_id = NEW.shop_id
      AND search_key(regexp_replace(btrim(name), '\s+', ' ', 'g'))
          = search_key(regexp_replace(btrim(coalesce(NEW.customer_name, NEW.customer_phone)), '\s+', ' ', 'g'))
      AND phone_key(phone) = phone_key(NEW.customer_phone)
    ORDER BY archived_at IS NOT NULL, created_at, id LIMIT 1;
    IF NOT FOUND THEN
        INSERT INTO customers (id, shop_id, name, phone, version, created_at, updated_at)
        VALUES (gen_random_uuid(), NEW.shop_id, coalesce(NEW.customer_name, NEW.customer_phone), NEW.customer_phone,
                0, NEW.updated_at, NEW.updated_at)
        RETURNING * INTO owner;
    END IF;
    NEW.customer_id := owner.id;
    RETURN NEW;
END $$;
CREATE TRIGGER tr_vehicles_legacy_customer
    BEFORE INSERT OR UPDATE OF customer_id, customer_name, customer_phone ON vehicles
    FOR EACH ROW EXECUTE FUNCTION legacy_vehicle_customer();

CREATE FUNCTION legacy_customer_copies() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE vehicles SET customer_name = NEW.name, customer_phone = NEW.phone
    WHERE shop_id = NEW.shop_id AND customer_id = NEW.id;
    RETURN NULL;
END $$;
CREATE TRIGGER tr_customers_legacy_copies AFTER UPDATE OF name, phone ON customers
    FOR EACH ROW WHEN (OLD.name IS DISTINCT FROM NEW.name OR OLD.phone IS DISTINCT FROM NEW.phone)
    EXECUTE FUNCTION legacy_customer_copies();

CREATE FUNCTION legacy_record_customer() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.customer_id := (SELECT customer_id FROM vehicles WHERE shop_id = NEW.shop_id AND id = NEW.vehicle_id);
    RETURN NEW;
END $$;
CREATE TRIGGER tr_service_records_legacy_customer BEFORE INSERT ON service_records
    FOR EACH ROW WHEN (NEW.customer_id IS NULL) EXECUTE FUNCTION legacy_record_customer();
