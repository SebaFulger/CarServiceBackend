-- The release that read these is two releases back now (ADR 0014). From here on, nothing in the database repairs a total.
DROP TRIGGER tr_vehicles_legacy_customer ON vehicles;
DROP TRIGGER tr_customers_legacy_copies ON customers;
DROP TRIGGER tr_service_records_legacy_customer ON service_records;
DROP TRIGGER tr_service_records_legacy_mileage ON service_records;
DROP TRIGGER tr_service_records_legacy_total ON service_records;
DROP FUNCTION legacy_vehicle_customer();
DROP FUNCTION legacy_customer_copies();
DROP FUNCTION legacy_record_customer();
DROP FUNCTION legacy_vehicle_mileage();
DROP FUNCTION legacy_record_total();

ALTER TABLE service_records ALTER COLUMN status DROP DEFAULT;

-- The search joins the customer, so their name is found there.
ALTER TABLE vehicles
    DROP COLUMN search_text,
    DROP COLUMN customer_name,
    DROP COLUMN customer_phone,
    ADD COLUMN search_text text GENERATED ALWAYS AS (search_key(
        license_plate || ' ' || coalesce(vin, '') || ' ' || brand || ' ' || model)) STORED;
