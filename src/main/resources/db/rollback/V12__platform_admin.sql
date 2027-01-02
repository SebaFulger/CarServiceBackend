-- The accounts of platform admins go with it. create-admin.sh makes them again.
DROP VIEW shop_usage;
DROP TABLE platform_admin_sessions;
DROP TABLE platform_admins;
DELETE FROM flyway_schema_history WHERE version = '12';
