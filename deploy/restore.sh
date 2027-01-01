#!/usr/bin/env bash
# Puts a backup in the place of the database: restore.sh <file>. It saves what is there now, ends all sessions, and
# keeps what has to outlive it: who was erased, which shops are closed or suspended, and which files there are. No customer
# gets a message twice. After a failure run it again, also with another file. See docs/runbook.md.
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
    echo "The restore is not finished. Run it again: until then, people who were erased can be back, and customers can" \
      "get messages twice." >&2
  fi
}
trap finish EXIT

# Reads the file to its end, so that half a file is noticed while the database is still there.
in_database pg_restore --file /dev/null <"$file"
# The first deploy saves the database before the API has made its tables.
if ! grep -q ' TABLE public shops ' <<<"$(in_database pg_restore --list <"$file")"; then
  echo "This backup was made before there were any shops, so there is nothing in it to restore." >&2
  exit 1
fi

changed=yes
# Without the second one, half a database could be saved as the backup of this night.
compose stop api backups
# After a failed try there may be no database.
if [[ $(sql --command "SELECT count(*) FROM pg_database WHERE datname = 'carservice'") == 1 ]]; then
  echo "Saving what is there now"
  in_database pg_dump --username postgres --format custom carservice >"$home/backups/unfinished"
  mv "$home/backups/unfinished" "$home/backups/$(date -u +%Y%m%dT%H%M%SZ)-restore.dump"
fi

# columns_in <dump> <table> <column>...: these columns of all rows, with tabs in between. Nothing if the dump has no such
# table or lacks one of the columns, because it can be older than either.
columns_in() {
  in_database pg_restore --data-only --table "$2" --file - <"$1" | awk -F '\t' -v table="$2" -v wanted="${*:3}" '
    /^\\\.$/ { inside = 0 }
    inside {
      line = ""
      for (i = 1; i <= count; i++) line = line (i > 1 ? "\t" : "") $at[names[i]]
      print line
    }
    index($0, "COPY public." table " (") == 1 {
      sub(/^[^(]*\(/, "")
      sub(/\).*$/, "")
      split("", at)
      columns = split($0, has, ", ")
      for (i = 1; i <= columns; i++) at[has[i]] = i
      count = split(wanted, names, " ")
      inside = 1
      for (i = 1; i <= count; i++) if (!(names[i] in at)) inside = 0
    }'
}
# From every database that a restore has replaced, because after a failed try the last one may be incomplete.
in_replaced() {
  local replaced
  for replaced in "$home"/backups/*-restore.dump; do
    if [[ -f $replaced ]]; then columns_in "$replaced" "$@" || exit 1; fi
  done | sort -u
}

# After a restore nobody may be told a second time what they were told after the backup, or again after they said no (ADR
# 0023). So what waits is dropped, and the mark has the API note what is due without sending it. A shop without settings
# gets the usual ones for that, because it may have made them after the backup. RestoredMessagesIT runs the same statements.
has_messages() { sql --dbname carservice --command "SELECT to_regclass('customer_messages') IS NOT NULL"; }
quieten_messages() {
  local dropped consents refused
  dropped=$(sql --dbname carservice --single-transaction <<'SQL'
INSERT INTO opening_hours (id, shop_id, weekday, opens, closes)
SELECT gen_random_uuid(), shops.id, weekday, '08:00', '17:00' FROM shops, generate_series(1, 5) AS weekday
 WHERE NOT EXISTS (SELECT FROM shop_settings WHERE shop_id = shops.id);
INSERT INTO shop_settings (id, shop_id, version, created_at, updated_at, messages_held)
SELECT gen_random_uuid(), id, 0, now(), now(), true FROM shops
    ON CONFLICT (shop_id) DO UPDATE SET messages_held = true;
WITH dropped AS (
  UPDATE customer_messages SET status = 'SKIPPED', reason = 'RESTORED' WHERE status = 'WAITING' RETURNING 1)
SELECT count(*) FROM dropped;
SQL
  )
  echo "Messages to customers that waited and are not sent: $dropped. The shops find whom to call on their list."

  consents=$(in_replaced customers id sms_consent_at email_consent_at marketing_consent_at messages_stopped_at updated_at)
  if [[ -z $consents ]]; then return; fi
  refused=$(sql --dbname carservice --single-transaction <<SQL
CREATE TEMPORARY TABLE carried (id uuid, sms_consent_at timestamptz, email_consent_at timestamptz,
                                marketing_consent_at timestamptz, messages_stopped_at timestamptz, updated_at timestamptz);
COPY carried FROM STDIN;
$consents
\.
WITH changed AS (
  UPDATE customers
     SET sms_consent_at = CASE WHEN newest.sms_consent_at IS NOT NULL THEN customers.sms_consent_at END,
         email_consent_at = CASE WHEN newest.email_consent_at IS NOT NULL THEN customers.email_consent_at END,
         marketing_consent_at = CASE WHEN newest.marketing_consent_at IS NOT NULL THEN customers.marketing_consent_at END,
         messages_stopped_at = coalesce(newest.messages_stopped_at, customers.messages_stopped_at),
         updated_at = newest.updated_at, version = version + 1
    FROM (SELECT DISTINCT ON (id) * FROM carried ORDER BY id, updated_at DESC) AS newest
   WHERE customers.id = newest.id AND newest.updated_at > customers.updated_at
     AND (customers.sms_consent_at IS NOT NULL AND newest.sms_consent_at IS NULL
          OR customers.email_consent_at IS NOT NULL AND newest.email_consent_at IS NULL
          OR customers.marketing_consent_at IS NOT NULL AND newest.marketing_consent_at IS NULL
          OR newest.messages_stopped_at IS NOT NULL
             AND newest.messages_stopped_at IS DISTINCT FROM customers.messages_stopped_at)
  RETURNING 1)
SELECT count(*) FROM changed;
SQL
  )
  echo "Customers who said no to messages after the backup, and still do: $refused."
}

echo "Restoring $file"
in_database pg_restore --username postgres --dbname postgres --clean --if-exists --create --exit-on-error <"$file"
# Before everything else: after a failure, a deploy would start the API.
had_messages=$(has_messages)
if [[ $had_messages == t ]]; then quieten_messages; fi
sql --dbname carservice --command "UPDATE user_sessions SET revoked_at = now() WHERE revoked_at IS NULL"
sql --dbname carservice <<'SQL'
SELECT 'DELETE FROM platform_admin_sessions' WHERE to_regclass('platform_admin_sessions') IS NOT NULL \gexec
SQL

# Before the API starts, because a shop that was opened again after the backup must not be erased as a closed one. Its owners
# know the day on which a closed shop goes, so that stays too. For each shop the row that was changed last counts.
states=$(in_replaced shops id status closed_at updated_at)
if [[ $(sql --dbname carservice --command "SELECT count(*) FROM information_schema.columns
         WHERE table_name = 'shops' AND column_name = 'closed_at'") == 0 ]]; then
  echo "This backup is from before shops could be closed. Look yourself which of them should be closed or suspended."
elif [[ -n $states ]]; then
  carried=$(sql --dbname carservice --single-transaction <<SQL
CREATE TEMPORARY TABLE carried (id uuid, status text, closed_at timestamptz, updated_at timestamptz);
COPY carried FROM STDIN;
$states
\.
WITH changed AS (
  UPDATE shops SET status = newest.status, closed_at = newest.closed_at, updated_at = newest.updated_at, version = version + 1
    FROM (SELECT DISTINCT ON (id) * FROM carried ORDER BY id, updated_at DESC) AS newest
   WHERE shops.id = newest.id AND newest.updated_at > shops.updated_at
     AND (shops.status, shops.closed_at) IS DISTINCT FROM (newest.status, newest.closed_at)
  RETURNING 1)
SELECT count(*) FROM changed;
SQL
  )
  echo "Shops that were closed, suspended or opened after the backup, and are so again: $carried."
fi

# This also adds what the schema of an older backup does not have, such as the table for the next step.
echo "Starting the API"
# Not with "start --wait", which an older version of Compose does not have.
compose up --detach --no-deps --no-recreate --wait --wait-timeout 180 api
# For a backup from before there were messages. That is in time, because every shop has them switched off then.
if [[ $had_messages == f ]]; then
  has_messages=$(has_messages)
  if [[ $has_messages == t ]]; then quieten_messages; fi
fi

erased=$(in_replaced erasures subject kind shop_id erased_at)
if [[ -n $erased ]]; then
  sql --dbname carservice --single-transaction <<SQL
CREATE TEMPORARY TABLE carried (LIKE erasures);
COPY carried (subject, kind, shop_id, erased_at) FROM STDIN;
$erased
\.
INSERT INTO erasures SELECT * FROM carried ON CONFLICT DO NOTHING;
SQL
  echo "Carried over: $(wc -l <<<"$erased" | tr -d ' ') erased customers, accounts and shops. The API erases them again tonight."
fi

files=$(
  in_replaced attachments shop_id id | tr '\t' / \
    && in_replaced shops logo_key | sed '/^\\N$/d' \
    && in_replaced stored_object_deletions object_key
)
if [[ -n $files ]]; then
  unknown=$(sort -u <<<"$files" | discard_unknown_files)
  echo "Files that the backup does not know: $unknown. They are deleted in 30 days, unless this restore is undone."
fi

compose start backups
echo "The backup is in place, and the API is running."
