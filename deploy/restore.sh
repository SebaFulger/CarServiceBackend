#!/usr/bin/env bash
# Puts a backup in the place of the database: restore.sh <file>. It saves what is there now, ends all sessions, and
# keeps the list of who was erased, and of files that the backup does not know. After a failure run it again, also with
# another file. See docs/runbook.md.
set -euo pipefail

if [[ $# -ne 1 || ! -f $1 ]]; then
  echo "Usage: restore.sh <file>, such as /opt/carservice/backups/<time>-before-r42-1.dump" >&2
  exit 2
fi
file=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")

# shellcheck source=deploy/database.sh
source "$(dirname "${BASH_SOURCE[0]}")/database.sh"
umask 077
work_alone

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
sql --dbname carservice <<'SQL'
SELECT 'DELETE FROM platform_admin_sessions' WHERE to_regclass('platform_admin_sessions') IS NOT NULL \gexec
SQL

# This also adds what the schema of an older backup does not have, such as the table for the next step.
echo "Starting the API"
compose start --wait --wait-timeout 180 api

# erased_in <dump>: the rows of the table erasures.
erased_in() {
  in_database pg_restore --data-only --table erasures --file - <"$1" \
    | awk '/^\\\.$/ { row = 0 } row; /^COPY public\.erasures / { row = 1 }'
}
# files_in <dump>: the keys of files, also of those that wait for their deletion. A backup of an older release may have
# other columns, or none of them.
files_in() {
  in_database pg_restore --data-only --table attachments --table shops --table stored_object_deletions --file - <"$1" \
    | awk -F '\t' '
        /^\\\.$/ { table = "" }
        table == "attachments" { print $at["shop_id"] "/" $at["id"] }
        table == "shops" && ("logo_key" in at) && $at["logo_key"] != "\\N" { print $at["logo_key"] }
        table == "stored_object_deletions" { print $at["object_key"] }
        /^COPY public\./ {
          split($0, words, /[ .]/)
          table = words[3]
          sub(/^[^(]*\(/, "")
          sub(/\).*$/, "")
          count = split($0, names, ", ")
          split("", at)
          for (i = 1; i <= count; i++) at[names[i]] = i
        }'
}
# From every database that a restore has replaced, because after a failed try the last one may be incomplete.
in_replaced() {
  local replaced
  for replaced in "$home"/backups/*-restore.dump; do
    if [[ -f $replaced ]]; then "$1" "$replaced" || exit 1; fi
  done | sort -u
}

erased=$(in_replaced erased_in)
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

files=$(in_replaced files_in)
if [[ -n $files ]]; then
  unknown=$(discard_unknown_files <<<"$files")
  echo "Files that the backup does not know: $unknown. They are deleted in 30 days, unless this restore is undone."
fi

compose start backups
echo "The backup is in place, and the API is running."
