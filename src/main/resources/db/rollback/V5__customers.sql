-- Names and phones stay on the vehicles, where the triggers have kept them. Customers without a vehicle, and whatever else
-- is known about the others, are lost.
DROP TRIGGER tr_service_records_legacy_customer ON service_records;
DROP FUNCTION legacy_record_customer();
DROP TRIGGER tr_vehicles_legacy_customer ON vehicles;
DROP FUNCTION legacy_vehicle_customer();
ALTER TABLE service_records DROP COLUMN customer_id;
ALTER TABLE vehicles DROP COLUMN customer_id;
DROP TABLE customers;
DROP FUNCTION legacy_customer_copies();
DROP FUNCTION phone_key(text);
DELETE FROM flyway_schema_history WHERE version = '5';
