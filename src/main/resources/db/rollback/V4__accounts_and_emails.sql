-- Before running this, let the queue drain: whoever still waits for a link has to ask again.
DROP TABLE outgoing_emails;
DROP TABLE account_links;
DROP TABLE invitations;
ALTER TABLE shops
    DROP COLUMN labour_rate,
    DROP COLUMN report_footer,
    DROP COLUMN website,
    DROP COLUMN email,
    DROP COLUMN language;
DROP TABLE registrations;
DELETE FROM flyway_schema_history WHERE version = '4';
