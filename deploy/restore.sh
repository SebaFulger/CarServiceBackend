#!/usr/bin/env bash
# Puts a backup in the place of the database: restore.sh <file>. It saves what is there now, ends all sessions, and
# keeps what has to outlive it: who was erased, which shops are closed or suspended, every no to messages, and which files
# there are. No customer gets a message twice. After a failure run it again, also with another file. See docs/runbook.md.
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
  if ! in_database pg_dump --username postgres --format custom carservice >"$home/backups/unfinished"; then
    echo "The database that is there cannot be read. docs/runbook.md says what to do, under 'If the old database cannot be read'." >&2
    exit 1
  fi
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

# with_carried <columns> <rows>: runs the statement it reads next to a table "carried" that has these rows. The statement
# prints a number, and without any rows it is 0. An error must not show the row, which can have an address.
with_carried() {
  if [[ -z $2 ]]; then
    cat >/dev/null
    echo 0
    return
  fi
  {
    printf '%s\n' '\set VERBOSITY terse' "CREATE TEMPORARY TABLE carried ($1);" 'COPY carried FROM STDIN;' "$2" '\.'
    cat
  } | sql --dbname carservice --single-transaction
}

# After a restore nobody may be told a second time what they were told after the backup, or again after they said no (ADR
# 0023). So what waits is dropped, and the mark has the API note what is due without sending it. A shop without settings
# gets the usual ones for that, because it may have made them after the backup. RestoredMessagesIT runs the same statements.
has_messages() { sql --dbname carservice --command "SELECT to_regclass('customer_messages') IS NOT NULL"; }
quieten_messages() {
  local dropped rows silenced said_no moved refused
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

  # A restore must not let anything leave that was stopped after the backup. What was allowed after it has to be allowed
  # again: of two states the stricter one counts here. A row with version 0 was saved once and has switched nothing off. It can
  # be from the statement above, and would silence a shop when a restore is undone.
  rows=$(in_replaced shop_settings shop_id notify_appointments notify_inspection notify_insurance notify_road_tax \
    notify_maintenance updated_at version)
  silenced=$(with_carried 'shop_id uuid, appointments boolean, inspection boolean, insurance boolean, road_tax boolean,
                           maintenance boolean, updated_at timestamptz, version integer' "$rows" <<'SQL'
WITH changed AS (
  UPDATE shop_settings AS kept
     SET notify_appointments = notify_appointments AND appointments, notify_inspection = notify_inspection AND inspection,
         notify_insurance = notify_insurance AND insurance, notify_road_tax = notify_road_tax AND road_tax,
         notify_maintenance = notify_maintenance AND maintenance, updated_at = newest.updated_at, version = kept.version + 1
    FROM (SELECT DISTINCT ON (shop_id) * FROM carried WHERE version > 0 ORDER BY shop_id, updated_at DESC) AS newest
   WHERE kept.shop_id = newest.shop_id AND newest.updated_at > kept.updated_at
     AND (notify_appointments AND NOT appointments OR notify_inspection AND NOT inspection
          OR notify_insurance AND NOT insurance OR notify_road_tax AND NOT road_tax
          OR notify_maintenance AND NOT maintenance)
  RETURNING 1)
SELECT count(*) FROM changed;
SQL
  )
  echo "Shops that switched off some of their messages after the backup, and have them off again: $silenced."

  rows=$(in_replaced customers id sms_consent_at email_consent_at marketing_consent_at messages_stopped_at updated_at)
  said_no=$(with_carried 'id uuid, sms_consent_at timestamptz, email_consent_at timestamptz,
                          marketing_consent_at timestamptz, messages_stopped_at timestamptz, updated_at timestamptz' "$rows" <<'SQL'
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
  echo "Customers who said no to messages after the backup, and still do: $said_no."

  # A consent is for one address, and the backup brings the old one back. Whose it is by now nobody knows. The statement
  # above can have moved updated_at to that of the newest row, so here the same time counts too.
  rows=$(in_replaced customers id email phone updated_at)
  moved=$(with_carried 'id uuid, email text, phone text, updated_at timestamptz' "$rows" <<'SQL'
WITH changed AS (
  UPDATE customers
     SET email_consent_at = CASE WHEN customers.email IS NOT DISTINCT FROM newest.email THEN email_consent_at END,
         sms_consent_at = CASE WHEN phone_key(customers.phone) IS NOT DISTINCT FROM phone_key(newest.phone) THEN sms_consent_at END,
         updated_at = newest.updated_at, version = version + 1
    FROM (SELECT DISTINCT ON (id) * FROM carried ORDER BY id, updated_at DESC) AS newest
   WHERE customers.id = newest.id AND newest.updated_at >= customers.updated_at
     AND (email_consent_at IS NOT NULL AND customers.email IS DISTINCT FROM newest.email
          OR sms_consent_at IS NOT NULL AND phone_key(customers.phone) IS DISTINCT FROM phone_key(newest.phone))
  RETURNING 1)
SELECT count(*) FROM changed;
SQL
  )
  echo "Customers with another email or phone since the backup, whose consent for the old one has ended: $moved."

  # That an address was refused is known only from the message. It can be one that waited in the backup.
  rows=$(in_replaced customer_messages reason id shop_id customer_id vehicle_id kind subject_id occasion about_on channel \
    recipient status due_at expires_at attempts parts created_at | awk -F '\t' '$1 == "ADDRESS_REFUSED" && $4 != "\\N"')
  refused=$(with_carried 'reason text, id uuid, shop_id uuid, customer_id uuid, vehicle_id uuid, kind text, subject_id uuid,
                          occasion text, about_on date, channel text, recipient text, status text, due_at timestamptz,
                          expires_at timestamptz, attempts integer, parts smallint, created_at timestamptz' "$rows" <<'SQL'
DELETE FROM carried WHERE NOT EXISTS (SELECT FROM customers WHERE shop_id = carried.shop_id AND id = carried.customer_id);
DELETE FROM customer_messages AS kept USING carried WHERE kept.id = carried.id AND kept.reason IS DISTINCT FROM 'ADDRESS_REFUSED';
WITH added AS (
  INSERT INTO customer_messages (reason, id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on, channel,
                                 recipient, status, due_at, expires_at, attempts, parts, created_at)
  SELECT * FROM carried ON CONFLICT DO NOTHING
  RETURNING 1)
SELECT count(*) FROM added;
SQL
  )
  echo "Messages whose address was refused after the backup, so that nobody writes there again: $refused."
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
  carried=$(with_carried 'id uuid, status text, closed_at timestamptz, updated_at timestamptz' "$states" <<'SQL'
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
