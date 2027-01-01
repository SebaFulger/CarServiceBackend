-- Templates, lines, states and warranties are lost. The totals stay, and going forward again makes one line of each.
DROP TABLE job_template_lines;
DROP TABLE job_templates;
DROP TRIGGER tr_service_records_legacy_total ON service_records;
DROP FUNCTION legacy_record_total();
DROP TABLE work_lines;
ALTER TABLE service_records
    DROP COLUMN warranty_note,
    DROP COLUMN status;
DELETE FROM flyway_schema_history WHERE version = '8';
