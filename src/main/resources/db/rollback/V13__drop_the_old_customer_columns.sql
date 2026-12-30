-- Name and phone come back onto the vehicles from their customers, and the triggers that keep them there as they were.
ALTER TABLE vehicles
    DROP COLUMN search_text,
    ADD COLUMN customer_name varchar(120) COLLATE "ro-x-icu",
    ADD COLUMN customer_phone varchar(30);
UPDATE vehicles SET customer_name = customers.name, customer_phone = customers.phone
FROM customers WHERE customers.shop_id = vehicles.shop_id AND customers.id = vehicles.customer_id;
ALTER TABLE vehicles ADD COLUMN search_text text GENERATED ALWAYS AS (search_key(
    license_plate || ' ' || coalesce(vin, '') || ' ' || brand || ' ' || model || ' '
        || coalesce(customer_name, '') || ' '
        || regexp_replace(coalesce(customer_phone, ''), '[^0-9]', '', 'g'))) STORED;

ALTER TABLE service_records ALTER COLUMN status SET DEFAULT 'DONE';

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

CREATE FUNCTION legacy_vehicle_mileage() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' AND NEW.mileage_km = OLD.mileage_km AND NEW.service_date = OLD.service_date THEN
        RETURN NULL;
    END IF;
    -- That release holds a shared lock on the vehicle. Two of them would wait for each other here, so both go on instead.
    UPDATE vehicles SET mileage_km = NEW.mileage_km
    WHERE id = (SELECT id FROM vehicles WHERE shop_id = NEW.shop_id AND id = NEW.vehicle_id
                FOR NO KEY UPDATE SKIP LOCKED)
      AND NOT EXISTS (SELECT FROM service_records
                      WHERE shop_id = NEW.shop_id AND vehicle_id = NEW.vehicle_id AND deleted_at IS NULL
                        AND (service_date, id) > (NEW.service_date, NEW.id));
    RETURN NULL;
END $$;
CREATE TRIGGER tr_service_records_legacy_mileage AFTER INSERT OR UPDATE OF mileage_km, service_date ON service_records
    FOR EACH ROW EXECUTE FUNCTION legacy_vehicle_mileage();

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

DELETE FROM flyway_schema_history WHERE version = '13';
