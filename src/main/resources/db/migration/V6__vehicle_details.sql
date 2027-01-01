ALTER TABLE vehicles
    ADD COLUMN engine                varchar(60),
    ADD COLUMN fuel                  varchar(20),
    ADD COLUMN colour                varchar(40),
    ADD COLUMN mileage_km            integer,
    ADD COLUMN notes                 varchar(2000),
    ADD COLUMN inspection_expires_on date,
    ADD COLUMN insurance_expires_on  date,
    ADD COLUMN road_tax_expires_on   date,
    ADD CONSTRAINT ck_vehicles_fuel CHECK (fuel IN ('PETROL', 'DIESEL', 'LPG', 'CNG', 'HYBRID', 'PLUG_IN_HYBRID', 'ELECTRIC', 'OTHER')),
    ADD CONSTRAINT ck_vehicles_mileage CHECK (mileage_km >= 0);
UPDATE vehicles SET mileage_km = latest.mileage_km
FROM (SELECT DISTINCT ON (vehicle_id) vehicle_id, mileage_km FROM service_records
      WHERE deleted_at IS NULL ORDER BY vehicle_id, service_date DESC, id DESC) latest
WHERE latest.vehicle_id = vehicles.id;

-- For the release before this one, whose work says nothing to the vehicle. It goes with the triggers of V5.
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
