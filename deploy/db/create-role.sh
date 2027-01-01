#!/bin/sh
# Runs once, when the database is empty. The API signs in as a role that owns its database and nothing more. The nightly
# backup has a role of its own that can only read, also tables that do not exist yet, so its password changes nothing.
set -eu
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres <<'SQL'
\getenv password DB_PASSWORD
\getenv backup_password BACKUP_PASSWORD
CREATE ROLE carservice LOGIN PASSWORD :'password';
CREATE DATABASE carservice OWNER carservice;
REVOKE CONNECT ON DATABASE carservice FROM PUBLIC;
CREATE ROLE backup LOGIN PASSWORD :'backup_password' IN ROLE pg_read_all_data;
GRANT CONNECT ON DATABASE carservice TO backup;
SQL
