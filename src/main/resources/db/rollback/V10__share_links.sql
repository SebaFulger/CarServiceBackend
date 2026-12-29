-- Every link that somebody has shared stops working, and nothing can bring it back.
DROP TABLE share_links;

DELETE FROM flyway_schema_history WHERE version = '10';
