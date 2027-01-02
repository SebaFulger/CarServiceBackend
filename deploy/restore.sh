#!/usr/bin/env bash
# Puts a backup in the place of the database: restore.sh <file>. It saves what is there now, ends all sessions, and
# keeps what has to outlive it: who was erased, which shops are closed or suspended, who lost access, every no to messages,
# which features are switched off, and which files there are. No customer gets a message twice. After a failure run it again, also with another file. See docs/runbook.md.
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
  local dropped rows silenced counts said_no moved archived refused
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

  # Who said no, who has another address, and who was archived. A consent is for one address, and the backup brings the old one
  # back: whose it is by now nobody knows. "since" is made first, because each statement moves updated_at to that of the row
  # it takes, and after that a row that was made by an earlier restore would look as new as the one it came from.
  rows=$(in_replaced customers id sms_consent_at email_consent_at marketing_consent_at messages_stopped_at updated_at \
    email phone archived_at)
  counts=$(with_carried 'id uuid, sms_consent_at timestamptz, email_consent_at timestamptz, marketing_consent_at timestamptz,
                         messages_stopped_at timestamptz, updated_at timestamptz, email text, phone text,
                         archived_at timestamptz' "$rows" <<'SQL'
CREATE TEMPORARY TABLE since AS
SELECT newest.* FROM (SELECT DISTINCT ON (id) * FROM carried ORDER BY id, updated_at DESC) AS newest
  JOIN customers ON customers.id = newest.id AND newest.updated_at > customers.updated_at;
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
WITH changed AS (
  UPDATE customers AS kept
     SET email_consent_at = CASE WHEN kept.email IS NOT DISTINCT FROM since.email THEN kept.email_consent_at END,
         sms_consent_at = CASE WHEN phone_key(kept.phone) IS NOT DISTINCT FROM phone_key(since.phone) THEN kept.sms_consent_at END,
         updated_at = since.updated_at, version = version + 1
    FROM since
   WHERE kept.id = since.id
     AND (kept.email_consent_at IS NOT NULL AND kept.email IS DISTINCT FROM since.email
          OR kept.sms_consent_at IS NOT NULL AND phone_key(kept.phone) IS DISTINCT FROM phone_key(since.phone))
  RETURNING 1)
SELECT count(*) FROM changed;
WITH changed AS (
  UPDATE customers AS kept SET archived_at = since.archived_at, updated_at = since.updated_at, version = version + 1
    FROM since WHERE kept.id = since.id AND kept.archived_at IS NULL AND since.archived_at IS NOT NULL
  RETURNING 1)
SELECT count(*) FROM changed;
SQL
  )
  read -r said_no moved archived <<<"$(tr '\n' ' ' <<<"$counts")"
  echo "Customers who said no to messages after the backup, and still do: $said_no."
  echo "Customers with another email or phone since the backup, whose consent for the old one has ended: ${moved:-0}."
  echo "Customers who were archived after the backup, and still are: ${archived:-0}."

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

# Whoever lost access or rights after the backup does not get them back, and a password or an address that was changed stays
# changed: somebody else may know the old one. Of two roles the one with fewer rights counts. Whoever was erased keeps the old
# address until tonight, because the API goes by it when it erases them again.
#
# If that leaves a shop without an owner, it gets the last one it had, also somebody who joined after the backup.
keep_out() {
  local rows counts out passwords addresses taken owners ownerless
  rows=$(in_replaced users id shop_id email full_name password_hash role active version created_at updated_at deleted_at)
  counts=$(with_carried 'id uuid, shop_id uuid, email text, full_name text, password_hash text, role text, active boolean,
                         version integer, created_at timestamptz, updated_at timestamptz, deleted_at timestamptz' "$rows" <<'SQL'
CREATE TEMPORARY TABLE newest AS SELECT DISTINCT ON (id) * FROM carried ORDER BY id, updated_at DESC;
CREATE TEMPORARY TABLE since AS
SELECT newest.*, newest.password_hash <> kept.password_hash AND newest.deleted_at IS NULL AS has_new_password,
       newest.email <> kept.email AND newest.deleted_at IS NULL AS has_new_email,
       kept.active AND NOT newest.active OR kept.deleted_at IS NULL AND newest.deleted_at IS NOT NULL
         OR array_position(ARRAY['OWNER', 'MECHANIC', 'READ_ONLY'], newest.role)
          > array_position(ARRAY['OWNER', 'MECHANIC', 'READ_ONLY'], kept.role::text) AS has_less
  FROM newest JOIN users AS kept ON kept.id = newest.id AND newest.updated_at > kept.updated_at;
UPDATE users AS kept
   SET role = CASE WHEN array_position(ARRAY['OWNER', 'MECHANIC', 'READ_ONLY'], since.role)
                      > array_position(ARRAY['OWNER', 'MECHANIC', 'READ_ONLY'], kept.role::text) THEN since.role ELSE kept.role END,
       active = kept.active AND since.active, deleted_at = coalesce(kept.deleted_at, since.deleted_at),
       password_hash = since.password_hash, updated_at = since.updated_at, version = kept.version + 1
  FROM since WHERE kept.id = since.id AND (has_less OR has_new_password);
SELECT count(*) FILTER (WHERE has_less), count(*) FILTER (WHERE has_new_password) FROM since;
-- An address belongs to one account. If another one has it in this backup, both stay as they are there.
WITH changed AS (
  UPDATE users AS kept SET email = since.email, updated_at = since.updated_at, version = kept.version + 1
    FROM since
   WHERE kept.id = since.id AND has_new_email
     AND NOT EXISTS (SELECT FROM users AS other WHERE other.email = since.email AND other.id <> kept.id AND other.deleted_at IS NULL)
     AND NOT EXISTS (SELECT FROM since AS other WHERE other.email = since.email AND other.id <> kept.id AND other.has_new_email)
  RETURNING 1)
SELECT count(*), (SELECT count(*) FROM since WHERE has_new_email) - count(*) FROM changed;
WITH changed AS (
  INSERT INTO users AS kept (id, shop_id, email, full_name, password_hash, role, active, version, created_at, updated_at)
  SELECT DISTINCT ON (shop_id) id, shop_id, email, full_name, password_hash, role, active, version, created_at, updated_at
    FROM newest
   WHERE role = 'OWNER' AND active AND deleted_at IS NULL AND shop_id IN (SELECT id FROM shops)
     AND NOT EXISTS (SELECT FROM users AS owner WHERE owner.shop_id = newest.shop_id AND owner.role = 'OWNER'
                        AND owner.active AND owner.deleted_at IS NULL)
     AND NOT EXISTS (SELECT FROM users AS other WHERE other.email = newest.email AND other.id <> newest.id AND other.deleted_at IS NULL)
   ORDER BY shop_id, updated_at DESC
  ON CONFLICT (id) DO UPDATE SET role = excluded.role, active = true, deleted_at = NULL, email = excluded.email,
    password_hash = excluded.password_hash, updated_at = excluded.updated_at, version = kept.version + 1
  RETURNING 1)
SELECT count(*) FROM changed;
DELETE FROM account_links USING users
 WHERE user_id = users.id AND (NOT active OR deleted_at IS NOT NULL
    OR user_id IN (SELECT id FROM since WHERE has_new_password OR has_new_email));
DELETE FROM invitations USING users
 WHERE invited_by = users.id AND (users.role <> 'OWNER' OR NOT users.active OR users.deleted_at IS NOT NULL);
SELECT count(DISTINCT shop_id) FROM users
 WHERE NOT EXISTS (SELECT FROM users AS owner WHERE owner.shop_id = users.shop_id AND owner.role = 'OWNER'
                      AND owner.active AND owner.deleted_at IS NULL);
SQL
  )
  read -r out passwords addresses taken owners ownerless <<<"$(tr '\n|' '  ' <<<"$counts")"
  echo "Accounts that lost access or rights after the backup, and do not get them back: $out."
  echo "Accounts that keep the password they have now: ${passwords:-0}. The email: ${addresses:-0}."
  echo "Shops that have no owner in this backup any more, and got back the last one they had: ${owners:-0}."
  if [[ ${taken:-0} != 0 ]]; then
    echo "Accounts whose new email belongs to another account in this backup, so that they have the old one again: $taken."
  fi
  if [[ ${ownerless:-0} != 0 ]]; then
    echo "Shops without an owner: $ownerless. docs/runbook.md says what to do, under 'A shop has no owner after a restore'."
  fi
}

# The accounts of the platform, which can stop every shop. create-admin.sh notes whom it removes: no replaced database could
# say so for certain, because the last one may be from a restore that failed half way, and have the account again. A password
# is taken from the newest one that has another than this backup and was saved after it.
saved_at() { in_database pg_restore --list <"$1" | grep '^; *Archive created at ' | sed 's/.*created at //'; }
keep_admins() {
  local removed known there id lines others since rows at replaced passwords left
  known=$(sql --dbname carservice --command "SELECT to_regclass('platform_admins') IS NOT NULL")
  if [[ $known != t ]]; then return; fi
  there=
  if [[ -f $home/removed-admins ]]; then
    # Somebody may have edited it, and psql would carry out a line that is a command. Such a line is not shown, because it can
    # be an address.
    id='([0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12})?'
    lines=$(export LC_ALL=C && tr -d ' \t\r' <"$home/removed-admins" | sed '/^$/d' | sort -u)
    there=$(LC_ALL=C grep -Exi "$id" <<<"$lines" || true)
    others=$(LC_ALL=C grep -cvExi "$id" <<<"$lines" || true)
    if [[ $others != 0 ]]; then
      echo "Lines in $home/removed-admins that are no id, and count for nothing: $others. The accounts they stand for can be back."
    fi
  else
    echo "There is no $home/removed-admins. If an account of the platform was ever removed here, or on a server that was lost, it can be back."
  fi
  removed=$(with_carried 'id uuid' "$there" <<'SQL'
WITH gone AS (DELETE FROM platform_admins USING carried WHERE platform_admins.id = carried.id RETURNING 1) SELECT count(*) FROM gone;
SQL
  )
  since=$(saved_at "$file")
  rows=$(
    for replaced in "$home"/backups/*-restore.dump; do
      if [[ ! -f $replaced ]]; then continue; fi
      at=$(saved_at "$replaced") || exit 1
      if [[ $at > $since ]]; then
        columns_in "$replaced" platform_admins id password_hash | awk -v at="$at" '{ print at "\t" $0 }' || exit 1
      fi
    done
  )
  passwords=$(with_carried 'at timestamptz, id uuid, password_hash text' "$rows" <<'SQL'
WITH changed AS (
  UPDATE platform_admins AS kept SET password_hash = newest.password_hash
    FROM (SELECT DISTINCT ON (carried.id) carried.* FROM carried JOIN platform_admins AS old USING (id)
           WHERE carried.password_hash <> old.password_hash ORDER BY carried.id, at DESC) AS newest
   WHERE kept.id = newest.id
  RETURNING 1)
SELECT count(*) FROM changed;
SQL
  )
  echo "Accounts of the platform that were removed after the backup, and stay so: $removed. That keep the password of now: $passwords."
  left=$(sql --dbname carservice --command "SELECT count(*) FROM platform_admins")
  if [[ $left == 0 ]]; then
    echo "Nobody can sign in at /admin. To make an account: $release/create-admin.sh <email>"
  fi
}

# As the API does it when somebody loses access or can only read: what they had ahead of them is for nobody, and their time
# off is deleted, because why they were away is nobody's business any more.
clear_calendars() {
  local known freed
  known=$(sql --dbname carservice --command "SELECT to_regclass('appointments') IS NOT NULL")
  if [[ $known != t ]]; then return; fi
  freed=$(sql --dbname carservice --single-transaction <<'SQL'
CREATE TEMPORARY TABLE away AS SELECT id FROM users WHERE role = 'READ_ONLY' OR NOT active OR deleted_at IS NOT NULL;
DELETE FROM appointments WHERE kind = 'TIME_OFF' AND mechanic_id IN (SELECT id FROM away);
WITH freed AS (
  UPDATE appointments SET mechanic_id = NULL, updated_at = now(), version = version + 1
   WHERE kind = 'VISIT' AND deleted_at IS NULL AND starts_at > now() AND mechanic_id IN (SELECT id FROM away)
  RETURNING 1)
SELECT count(*) FROM freed;
SQL
  )
  echo "Appointments of colleagues who are not there any more, and that are for nobody now: $freed."
}

# ended <table> <its name in the log>: the ids of rows that a replaced database has had and has no more. Only its log proves
# that: a database that was restored from an older backup has never had the newer ones, and that says nothing about them.
ended() {
  local replaced made left
  for replaced in "$home"/backups/*-restore.dump; do
    if [[ ! -f $replaced ]]; then continue; fi
    made=$(columns_in "$replaced" audit_log action subject_type subject \
      | awk -F '\t' -v type="$2" '$1 == "CREATED" && $2 == type { print $3 }' | sort) || exit 1
    left=$(columns_in "$replaced" "$1" id | sort) || exit 1
    if [[ -n $made ]]; then comm -23 <(echo "$made") <(echo "$left"); fi
  done | sort -u
}
# Share links, and invitations that were withdrawn or accepted: whoever joined with one and was removed could use it again.
keep_closed() {
  local rows links invitations
  rows=$(ended share_links SHARE_LINK)
  links=$(with_carried 'id uuid' "$rows" <<'SQL'
WITH closed AS (DELETE FROM share_links USING carried WHERE share_links.id = carried.id RETURNING 1) SELECT count(*) FROM closed;
SQL
  )
  rows=$(ended invitations INVITATION)
  invitations=$(with_carried 'id uuid' "$rows" <<'SQL'
WITH closed AS (DELETE FROM invitations USING carried WHERE invitations.id = carried.id RETURNING 1) SELECT count(*) FROM closed;
SQL
  )
  echo "Share links and invitations that ended after the backup, and do not work again: $links and $invitations."
}

echo "Restoring $file"
in_database pg_restore --username postgres --dbname postgres --clean --if-exists --create --exit-on-error <"$file"
# Before everything else: after a failure, a deploy would start the API.
had_messages=$(has_messages)
if [[ $had_messages == t ]]; then quieten_messages; fi
keep_out
clear_calendars
keep_admins
keep_closed
# This ends the notifications on their phones too.
sql --dbname carservice --command "UPDATE user_sessions SET revoked_at = now() WHERE revoked_at IS NULL"
sql --dbname carservice <<'SQL'
SELECT 'DELETE FROM platform_admin_sessions' WHERE to_regclass('platform_admin_sessions') IS NOT NULL \gexec
SQL

# A platform admin has stopped the messages of a shop, or let them go again. Like its state: the row that was changed last
# counts. The state can have moved updated_at to that of this row already, so the same time counts too.
has_switch() {
  sql --dbname carservice --command "SELECT count(*) > 0 FROM information_schema.columns
    WHERE table_name = 'shops' AND column_name = 'messages_blocked_at'"
}
keep_switch() {
  local rows changed
  rows=$(in_replaced shops id messages_blocked_at updated_at)
  changed=$(with_carried 'id uuid, messages_blocked_at timestamptz, updated_at timestamptz' "$rows" <<'SQL'
WITH changed AS (
  UPDATE shops SET messages_blocked_at = newest.messages_blocked_at, updated_at = newest.updated_at, version = version + 1
    FROM (SELECT DISTINCT ON (id) * FROM carried ORDER BY id, updated_at DESC) AS newest
   WHERE shops.id = newest.id AND newest.updated_at >= shops.updated_at
     AND shops.messages_blocked_at IS DISTINCT FROM newest.messages_blocked_at
  RETURNING 1)
SELECT count(*) FROM changed;
SQL
  )
  echo "Shops whose messages we have stopped or allowed since the backup, and that stay so: $changed."
}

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

had_switch=$(has_switch)
if [[ $had_switch == t ]]; then keep_switch; fi

# This also adds what the schema of an older backup does not have, such as the table for the next step.
echo "Starting the API"
# Not with "start --wait", which an older version of Compose does not have.
compose up --detach --no-deps --no-recreate --wait --wait-timeout 180 api
# Compose has been seen to succeed although the time was over, and the next steps need the tables that the API makes.
if [[ $(docker inspect --format '{{.State.Health.Status}}' "$(compose ps --quiet api)") != healthy ]]; then
  echo "The API is not healthy after three minutes." >&2
  exit 1
fi
# For a backup from before there were messages. That is in time, because every shop has them switched off then.
if [[ $had_messages == f ]]; then
  has_messages=$(has_messages)
  if [[ $has_messages == t ]]; then quieten_messages; fi
fi
# The same for a backup from before the switch. Until their first planning, which comes up to 15 minutes later, all shops are
# held.
if [[ $had_switch == f ]]; then
  has_switch=$(has_switch)
  if [[ $has_switch == t ]]; then keep_switch; fi
fi

# What a platform admin has switched off or on since the backup stays so (ADR 0030). Each change is a row, and the newest one of
# a feature counts. An older backup has this table only since the API has started.
if [[ $(sql --dbname carservice --command "SELECT to_regclass('feature_changes') IS NOT NULL") == t ]]; then
  rows=$(in_replaced feature_changes id feature enabled reason admin_id changed_at)
  switched=$(with_carried 'id uuid, feature text, enabled boolean, reason text, admin_id uuid, changed_at timestamptz' "$rows" <<'SQL'
WITH added AS (
  INSERT INTO feature_changes (id, feature, enabled, reason, admin_id, changed_at)
  SELECT * FROM carried ON CONFLICT DO NOTHING
  RETURNING 1)
SELECT count(*) FROM added;
SQL
  )
  echo "Times that a feature was switched off or on after the backup, and that count again: $switched."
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
