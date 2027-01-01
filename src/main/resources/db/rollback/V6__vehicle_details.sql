DROP TRIGGER tr_service_records_legacy_mileage ON service_records;
DROP FUNCTION legacy_vehicle_mileage();
ALTER TABLE vehicles
    DROP COLUMN road_tax_expires_on,
    DROP COLUMN insurance_expires_on,
    DROP COLUMN inspection_expires_on,
    DROP COLUMN notes,
    DROP COLUMN mileage_km,
    DROP COLUMN colour,
    DROP COLUMN fuel,
    DROP COLUMN engine;
DELETE FROM flyway_schema_history WHERE version = '6';
