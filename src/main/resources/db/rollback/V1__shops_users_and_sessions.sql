DROP TABLE login_throttles;
DROP TABLE refresh_tokens;
DROP TABLE user_sessions;
DROP TABLE users;
DROP TABLE shops;
DELETE FROM flyway_schema_history WHERE version = '1';
