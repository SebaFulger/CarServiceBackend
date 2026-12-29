#!/bin/sh
# Runs once, when the database is empty. The API signs in as a role that owns its database and nothing more.
set -eu
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres <<'SQL'
\getenv password DB_PASSWORD
CREATE ROLE carservice LOGIN PASSWORD :'password';
CREATE DATABASE carservice OWNER carservice;
REVOKE CONNECT ON DATABASE carservice FROM PUBLIC;
SQL
