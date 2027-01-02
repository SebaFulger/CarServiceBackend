-- Which types of work a job was, how often each comes back, and what each vehicle needs next are lost. Jobs, templates and
-- the papers of the vehicles stay.
DROP INDEX ix_vehicles_road_tax;
DROP INDEX ix_vehicles_insurance;
DROP INDEX ix_vehicles_inspection;
DROP TABLE maintenance_rules;
DROP TABLE work_types;
ALTER TABLE job_templates
    DROP CONSTRAINT ck_job_templates_interval,
    DROP COLUMN interval_months,
    DROP COLUMN interval_km;
DELETE FROM flyway_schema_history WHERE version = '17';
