-- Phones get no more notifications. After going forward again each registers at its next start.
DROP TRIGGER tr_user_sessions_forget_push_device ON user_sessions;
DROP FUNCTION forget_push_device();
DROP TABLE push_devices;
DELETE FROM flyway_schema_history WHERE version = '15';
