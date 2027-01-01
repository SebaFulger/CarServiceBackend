-- Whoever still waits for a link has to ask again: there is no name and no password to put back.
DELETE FROM registrations;
ALTER TABLE registrations
    ADD COLUMN shop_name     varchar(120) NOT NULL,
    ADD COLUMN full_name     varchar(120) NOT NULL,
    ADD COLUMN password_hash varchar(100) NOT NULL;
DELETE FROM flyway_schema_history WHERE version = '7';
