#!/usr/bin/env bash
# Puts a backup in the place of the database: restore.sh <file>. It saves what is there now, ends all sessions, and
# keeps the list of who was erased. After a failure run it again, also with another file. See docs/runbook.md.
set -euo pipefail

if [[ $# -ne 1 || ! -f $1 ]]; then
  echo "Usage: restore.sh <file>, such as /opt/carservice/backups/<time>-before-r42-1.dump" >&2
  exit 2
fi
file=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")

release=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)
home=$(cd "$release/../.." && pwd -P)
cd "$release"
umask 077

exec 9>>"$home/releases.log"
if ! flock --nonblock 9; then
  echo "A deploy or another restore is running." >&2
  exit 1
fi

export RELEASE=${release##*/}
DEPLOY_USER=$(id -u):$(id -g)
export DEPLOY_USER
compose() { docker compose --env-file "$home/.env" "$@"; }
in_database() { compose exec -T db "$@"; }
sql() { in_database psql --username postgres --no-align --tuples-only --quiet --set ON_ERROR_STOP=1 "$@"; }

changed=
finish() {
  local status=$?
  if [[ $status -eq 0 ]]; then return; fi
  if [[ -z $changed ]]; then
    echo "The restore failed before it changed anything." >&2
  else
    echo "The restore is not finished. Run it again: until then, people who were erased can be back." >&2
  fi
}
trap finish EXIT

# Reads the file to its end, so that half a file is noticed while the database is still there.
in_database pg_restore --file /dev/null <"$file"

changed=yes
# Without the second one, half a database could be saved as the backup of this night.
compose stop api backups
# After a failed try there may be no database.
if [[ $(sql --command "SELECT count(*) FROM pg_database WHERE datname = 'carservice'") == 1 ]]; then
  echo "Saving what is there now"
  in_database pg_dump --username postgres --format custom carservice >"$home/backups/unfinished"
  mv "$home/backups/unfinished" "$home/backups/$(date -u +%Y%m%dT%H%M%SZ)-restore.dump"
fi

echo "Restoring $file"
in_database pg_restore --username postgres --dbname postgres --clean --if-exists --create --exit-on-error <"$file"
sql --dbname carservice --command "UPDATE user_sessions SET revoked_at = now() WHERE revoked_at IS NULL"

# This also adds what the schema of an older backup does not have, such as the table for the next step.
echo "Starting the API"
compose start --wait --wait-timeout 180 api

# From every database that a restore has replaced, because after a failed try the last one may be incomplete.
erased=$(
  for replaced in "$home"/backups/*-restore.dump; do
    if [[ ! -f $replaced ]]; then continue; fi
    in_database pg_restore --data-only --table erasures --file - <"$replaced" \
      | awk '/^\\\.$/ { row = 0 } row; /^COPY public\.erasures / { row = 1 }' || exit 1
  done | sort -u
)
if [[ -n $erased ]]; then
  sql --dbname carservice --single-transaction <<SQL
CREATE TEMPORARY TABLE carried (LIKE erasures);
COPY carried FROM STDIN;
$erased
\.
INSERT INTO erasures SELECT * FROM carried ON CONFLICT DO NOTHING;
SQL
  echo "Carried over: $(wc -l <<<"$erased" | tr -d ' ') erased customers and shops. The API erases them again tonight."
fi

compose start backups
echo "The backup is in place, and the API is running."
