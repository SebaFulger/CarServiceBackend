DROP TABLE audit_log;
DROP FUNCTION refuse_audit_change();
DELETE FROM flyway_schema_history WHERE version = '3';
