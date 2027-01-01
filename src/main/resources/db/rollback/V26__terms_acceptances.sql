-- Loses who has accepted what. Save the table first, if any shop has: it is the proof of a contract.
DROP TABLE terms_acceptances;
DELETE FROM flyway_schema_history WHERE version = '26';
