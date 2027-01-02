#!/usr/bin/env bash
# The backups of a server: one is made every four hours, a time without one is noticed, they go after 3 or 30 days, and one that
# is restored brings everything back. Each pause takes a second here.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

backups=$ANSWERS/server/backups
sql() { server exec -T db psql --username postgres --no-align --tuples-only --quiet --set ON_ERROR_STOP=1 carservice --command "$1"; }
restore() { on_server "$ANSWERS/server/releases/r1-1/restore.sh" "$1" >"$ANSWERS/restore" 2>&1; }
days_ago() { date -u -d "-$1 days" "+$2" 2>/dev/null || date -u -v "-$1d" "+$2"; }
# What the workflow does every morning.
look() { PROJECT=$PROJECT-server SSH_TARGET=here SSH_KEY=none SSH_KNOWN_HOSTS=none ci/look-at-backups.sh >"$ANSWERS/look" 2>&1; }

nightly() { find "$backups" -name "*Z-nightly.dump" -newer "$ANSWERS/evening"; }
# Makes the backups there are look like those of earlier nights.
night_falls() {
  local file
  touch "$ANSWERS/evening"
  for file in "$backups"/*Z-nightly.dump; do
    mv "$file" "$backups/$(days_ago 2 %Y%m%dT%H%M%SZ)-nightly.dump"
  done
  # If this check runs over 01, 05, 09, 13, 17 or 21 UTC, there is one of these too.
  find "$backups" -name '*Z-between.dump' -delete
}
wait_for() {
  for _ in $(seq 40); do
    if "$@"; then return; fi
    sleep 0.5
  done
  return 1
}
is_saved() { [[ -n $(nightly) ]]; }
is_missed() { ! look; }

# The files below are named after what happens to them. There is no storage here, so nothing is deleted meanwhile.
shop=00000000-0000-7000-8000-000000000001
photo=$shop/00000000-0000-7000-8000-00000000000a
logo=$shop/00000000-0000-7000-8000-00000000000b
new_photo=$shop/00000000-0000-7000-8000-00000000000c
new_logo=$shop/00000000-0000-7000-8000-00000000000d
half_sent=$shop/00000000-0000-7000-8000-00000000000e
nobodys=$shop/00000000-0000-7000-8000-00000000000f
attach() {
  sql "INSERT INTO attachments (id, shop_id, vehicle_id, kind, file_name, content_type, size_bytes, uploaded_by, created_at)
       VALUES ('${1#*/}', '$shop', '$shop', 'OTHER', 'x', 'image/jpeg', 1, '$shop', now())"
}
waiting() {
  sql "SELECT object_key FROM stored_object_deletions WHERE due_at BETWEEN now() + interval '$1' AND now() + interval '$2' ORDER BY 1"
}
goes_in_30_days() { waiting '29 days 23 hours' '30 days'; }
# Three more shops, named after what happens to them after the backup.
closed=00000000-0000-7000-8000-0000000000c1
opened=00000000-0000-7000-8000-0000000000c2
suspended=00000000-0000-7000-8000-0000000000c3
day=$(days_ago 3 %Y-%m-%d)
states() {
  sql "SELECT string_agg(name || ' ' || status || ' ' || coalesce(to_char(closed_at AT TIME ZONE 'UTC', 'YYYY-MM-DD'), 'open'), ', ' ORDER BY id)
       FROM shops WHERE id <> '$shop'"
}
# comes_tomorrow <digit> <name>: a customer of the shop who agreed to emails and has an appointment tomorrow.
comes_tomorrow() {
  sql "INSERT INTO customers (id, shop_id, name, email, email_consent_at, version, created_at, updated_at)
       VALUES ('00000000-0000-7000-a000-00000000000$1', '$shop', '$2', '$2@customer.test', now(), 0, now(), now());
       INSERT INTO vehicles (id, shop_id, customer_id, license_plate, brand, model, version, created_at, updated_at)
       SELECT id, shop_id, id, 'CJ0$1MSG', 'Dacia', 'Logan', 0, now(), now() FROM customers WHERE name = '$2';
       INSERT INTO appointments (id, shop_id, kind, status, vehicle_id, customer_id, starts_at, ends_at, version, created_at, updated_at)
       SELECT id, shop_id, 'VISIT', 'CONFIRMED', id, id, day + interval '10 hours', day + interval '11 hours', 0, now(), now()
       FROM customers, LATERAL (SELECT date_trunc('day', now(), 'Europe/Bucharest') + interval '1 day' AS day) AS tomorrow WHERE name = '$2'"
}
letters_to() { server exec -T mail wget -q -O - "http://127.0.0.1:8025/api/v1/search?query=to:$1@customer.test" | grep -oE '"messages_count":[0-9]+' | cut -d : -f 2; }
got_one() { [[ $(letters_to "$1") == 1 ]]; }
told() { sql "SELECT status || coalesce(' ' || reason, '') FROM customer_messages JOIN customers ON customers.id = customer_id WHERE name = '$1'"; }
is_sent() { [[ $(told waiting) == SENT && $(told unplanned) == SENT ]]; }
blocked() { sql "SELECT string_agg(name, ', ' ORDER BY name) FROM shops WHERE messages_blocked_at IS NOT NULL"; }
# The kinds of messages that the shop $1 has switched on, and the consents of "moves" and "stays" that are left.
notices() {
  sql "SELECT concat_ws(' ', CASE WHEN notify_appointments THEN 'appointments' END, CASE WHEN notify_insurance THEN 'insurance' END,
                        CASE WHEN notify_road_tax THEN 'road tax' END) FROM shop_settings WHERE shop_id = '$1'"
}
consents() {
  sql "SELECT string_agg(concat_ws(' ', name, CASE WHEN email_consent_at IS NOT NULL THEN 'email' END,
                                   CASE WHEN sms_consent_at IS NOT NULL THEN 'sms' END), ', ' ORDER BY name)
       FROM customers WHERE name IN ('moves', 'stays')"
}
# message <digit> <status> <reason>: one to "refused", under the same id before and after the backup.
message() {
  sql "INSERT INTO customer_messages (id, shop_id, customer_id, vehicle_id, kind, subject_id, occasion, about_on, channel, recipient,
                                      status, reason, due_at, expires_at, attempts, parts, created_at)
       SELECT '00000000-0000-7000-b000-00000000000$1', shop_id, id, id, 'INSPECTION', id, '$1', current_date, 'EMAIL', email,
              '$2', $3, now(), now() + interval '1 day', 1, 0, now() FROM customers WHERE name = 'refused'"
}
refusals() { sql "SELECT count(*) FROM customer_messages WHERE recipient = 'refused@customer.test' AND reason = 'ADDRESS_REFUSED'"; }
said_no() { sql "SELECT email_consent_at IS NULL AND messages_stopped_at IS NOT NULL FROM customers WHERE name = 'refuses'"; }
is_restored() { [[ $(told waiting) == 'SKIPPED RESTORED' && $(told unplanned) == 'SKIPPED RESTORED' ]]; }
# Everybody in the team of the shop $1: address, role, what ended the access, and the password.
team() {
  sql "SELECT string_agg(concat_ws(' ', split_part(email, '@', 1), role, CASE WHEN NOT active THEN 'inactive' END,
                                   CASE WHEN deleted_at IS NOT NULL THEN 'gone' END, password_hash), ', ' ORDER BY id)
       FROM users WHERE shop_id = '$1'"
}
# join <digits> <shop> <role>: a colleague with an address and a password of these digits.
join() {
  sql "INSERT INTO users (id, shop_id, email, full_name, password_hash, role, active, version, created_at, updated_at)
       VALUES ('00000000-0000-7000-c000-0000000000$1', '$2', 'u$1@restore.test', 'x', 'p$1', '$3', true, 0, now(), now())"
}
# made <what> <id>: the entry of the log that the API writes when it makes something.
made() {
  sql "INSERT INTO audit_log (id, shop_id, occurred_at, actor_kind, user_id, action, subject_type, subject)
       VALUES (gen_random_uuid(), '$shop', now(), 'USER', '$shop', 'CREATED', '$1', '$2')"
}
share() {
  sql "INSERT INTO share_links (id, shop_id, vehicle_id, token_hash, created_by, created_at, expires_at)
       VALUES ('00000000-0000-7000-d000-00000000000$1', '$shop', '$shop', '$1', '$shop', now(), now() + interval '30 days')"
  made SHARE_LINK "00000000-0000-7000-d000-00000000000$1"
}
invite() {
  sql "INSERT INTO invitations (id, shop_id, email, role, invited_by, token_hash, created_at, expires_at)
       VALUES ('00000000-0000-7000-e000-00000000000$1', '$shop', 'i$1@restore.test', 'MECHANIC', '$2', '$1', now(), now() + interval '7 days')"
}
ask_for_password() {
  sql "INSERT INTO account_links (id, shop_id, user_id, kind, token_hash, created_at, expires_at)
       VALUES ('$1', '$shop', '$1', 'RESET_PASSWORD', '$1', now(), now() + interval '1 day')"
}
# What works without a password: share links, invitations, and links for a new password, by their last digits.
open_links() {
  sql "SELECT concat_ws(', ', (SELECT string_agg(token_hash, ' ' ORDER BY token_hash) FROM share_links),
                        (SELECT string_agg(token_hash, ' ' ORDER BY token_hash) FROM invitations),
                        (SELECT string_agg(right(token_hash, 2), ' ' ORDER BY token_hash) FROM account_links))"
}
# The accounts of the platform with their passwords.
admins() { sql "SELECT string_agg(split_part(email, '@', 1) || ' ' || password_hash, ', ' ORDER BY email) FROM platform_admins"; }
admin() {
  sql "INSERT INTO platform_admins (id, email, password_hash, created_at)
       VALUES ('00000000-0000-7000-f000-00000000000$1', 'a$1@restore.test', 'p$1', now())"
}
# plan <digit> <colleague> <kind> <days from now>. calendar says whose each of them is.
plan() {
  sql "INSERT INTO appointments (id, shop_id, kind, status, mechanic_id, starts_at, ends_at, version, created_at, updated_at)
       VALUES ('00000000-0000-7000-f100-00000000000$1', '$shop', '$3', 'CONFIRMED', '00000000-0000-7000-c000-0000000000$2',
               now() + interval '$4 days', now() + interval '$4 days 1 hour', 0, now(), now())"
}
calendar() {
  sql "SELECT string_agg(right(id::text, 1) || ' ' || coalesce(right(mechanic_id::text, 2), 'nobody'), ', ' ORDER BY id)
       FROM appointments WHERE id::text LIKE '00000000-0000-7000-f100-%'"
}
# switch <feature> <on>: a platform admin switches it. The reason has what a dump writes in another way.
switch() {
  sql "INSERT INTO feature_changes (id, feature, enabled, reason, admin_id, changed_at)
       VALUES (gen_random_uuid(), '$1', $2, E'A tab\\t and a \\\\ line\\n', gen_random_uuid(), now())"
}
switches() { sql "SELECT string_agg(feature || ' ' || enabled || ' ' || (reason = E'A tab\\t and a \\\\ line\\n'), ', ' ORDER BY changed_at) FROM feature_changes"; }
archived() { sql "SELECT string_agg(name, ' ' ORDER BY name) FROM customers WHERE archived_at IS NOT NULL"; }
discard() { on_server "$ANSWERS/server/releases/r1-1/discard-unknown-files.sh" "$ANSWERS/bucket" >"$ANSWERS/discard" 2>&1; }

# --- One is made ---

printf '%s\n' "$photo" >"$ANSWERS/bucket"
if discard; then fail "without any shop in the database, all files of the bucket are taken for unknown"; fi
[[ -z $(goes_in_30_days) ]] || fail "discard-unknown-files.sh refuses an empty database, but only afterwards"

look || fail "a new server has no backup: $(cat "$ANSWERS/look")"
# As on a new server, where the database that is replaced has nothing in it.
restore "$(find "$backups" -name '*Z-nightly.dump')" || { cat "$ANSWERS/restore" >&2; fail "restore.sh does not work on an empty database"; }
grep -q 'create-admin.sh <email>' "$ANSWERS/restore" || fail "nobody can sign in at /admin after a restore, and restore.sh does not say so: $(cat "$ANSWERS/restore")"
grep -q 'There is no .*/removed-admins' "$ANSWERS/restore" || fail "nothing says which accounts of the platform were removed, and restore.sh does not say so: $(cat "$ANSWERS/restore")"
rm "$backups"/*-restore.dump
sql "INSERT INTO shops (id, name, phone, logo_key, currency, time_zone, status, version, created_at, updated_at)
     VALUES ('$shop', 'Before', '0744123456', '$logo', 'RON', 'Europe/Bucharest', 'ACTIVE', 0, now(), now());
     INSERT INTO users (id, shop_id, email, full_name, password_hash, role, active, version, created_at, updated_at)
     SELECT id, id, 'before@restore.test', 'Before', 'x', 'OWNER', true, 0, now(), now() FROM shops;
     INSERT INTO user_sessions (id, shop_id, user_id, client, created_at, expires_at)
     SELECT id, id, id, 'WEB', now(), now() + interval '1 day' FROM shops;
     INSERT INTO vehicles (id, shop_id, license_plate, brand, model, version, created_at, updated_at)
     SELECT id, id, 'CJ01AAA', 'Dacia', 'Logan', 0, now(), now() FROM shops;
     INSERT INTO platform_admins (id, email, password_hash, created_at) SELECT id, 'before@restore.test', 'x', now() FROM shops;
     INSERT INTO platform_admin_sessions (token_hash, admin_id, created_at, expires_at)
     SELECT 'x', id, now(), now() + interval '1 hour' FROM shops"
attach "$photo"
sql "INSERT INTO shops (id, name, currency, time_zone, status, closed_at, version, created_at, updated_at)
     SELECT id::uuid, name, 'RON', 'Europe/Bucharest', status, closed_at::timestamptz, 0, now() - interval '9 days', now() - interval '9 days'
     FROM (VALUES ('$closed', 'closed', 'ACTIVE', NULL), ('$opened', 'opened', 'SUSPENDED', '$(days_ago 9 %Y-%m-%d) 12:00Z'),
                  ('$suspended', 'suspended', 'ACTIVE', NULL)) AS s (id, name, status, closed_at)"
# Two customers hear of their appointment. Then the clock goes back to before that, for the backup: one message waits, and the
# other is not planned yet.
sql "INSERT INTO shop_settings (id, shop_id, notify_appointments, notify_insurance, version, created_at, updated_at)
     VALUES ('$shop', '$shop', true, true, 0, now(), now())"
comes_tomorrow 1 waiting
comes_tomorrow 2 unplanned
sql "INSERT INTO customers (id, shop_id, name, email, email_consent_at, version, created_at, updated_at)
     VALUES ('00000000-0000-7000-a000-000000000009', '$shop', 'refuses', 'refuses@customer.test', now(), 0, now(), now()),
            ('00000000-0000-7000-a000-000000000008', '$shop', 'refused', 'refused@customer.test', now(), 0, now(), now());
     INSERT INTO customers (id, shop_id, name, email, phone, email_consent_at, sms_consent_at, version, created_at, updated_at)
     SELECT id::uuid, '$shop', name, name || '@customer.test', '0744 111 222', now(), now(), 0, now(), now()
     FROM (VALUES ('00000000-0000-7000-a000-000000000006', 'stays'), ('00000000-0000-7000-a000-000000000007', 'moves')) AS c (id, name)"
{ wait_for got_one waiting && wait_for got_one unplanned; } || fail "nobody is told of an appointment tomorrow: $(told waiting), $(told unplanned)"
wait_for is_sent || fail "messages that arrived are $(told waiting), $(told unplanned)"
server stop api >/dev/null 2>&1
sent=$(sql "SELECT jsonb_agg(m) FROM customer_messages m")
sql "DELETE FROM customer_messages WHERE customer_id <> '00000000-0000-7000-a000-000000000001';
     UPDATE customer_messages SET status = 'WAITING', sent_at = NULL, link_hash = NULL, attempts = 0, due_at = now()"
message 1 WAITING NULL
sql "INSERT INTO customers (id, shop_id, name, version, created_at, updated_at, archived_at)
     SELECT id::uuid, '$shop', name, 0, now(), now(), archived::timestamptz
     FROM (VALUES ('00000000-0000-7000-a000-000000000004', 'leaves', NULL), ('00000000-0000-7000-a000-000000000005', 'returns', '2026-01-01Z'))
       AS c (id, name, archived)"
# Two digits for each colleague: 11 is removed after the backup, 12 deactivated, 13 and 14 get fewer rights, 15 more, 16 a new
# password, 17 a new address, and 18 the address that 11 had. 21 and 22 are owner and mechanic of another shop, 31 is the only
# owner of a third one.
join 11 "$shop" MECHANIC
join 12 "$shop" MECHANIC
join 13 "$shop" OWNER
join 14 "$shop" MECHANIC
join 15 "$shop" READ_ONLY
join 16 "$shop" MECHANIC
join 17 "$shop" MECHANIC
join 18 "$shop" MECHANIC
join 21 "$opened" OWNER
join 22 "$opened" MECHANIC
join 31 "$suspended" OWNER
for n in 1 2; do share "$n"; done
for n in 1 2; do
  invite "$n" "$shop"
  made INVITATION "00000000-0000-7000-e000-00000000000$n"
done
# By an owner who is none any more. The log of the replaced database does not know it, as when a restore is undone and the owner
# has lost the role since.
invite 3 00000000-0000-7000-c000-000000000013
for n in 11 12 14 16; do ask_for_password "00000000-0000-7000-c000-0000000000$n"; done
# Visits of tomorrow for 11, 14 and 16, one of yesterday for 11, and a day off for 11 and 16.
plan 1 11 VISIT 1
plan 2 14 VISIT 1
plan 3 16 VISIT 1
plan 4 11 VISIT -1
plan 5 11 TIME_OFF 3
plan 6 16 TIME_OFF 3
admin 1
admin 2
sql "INSERT INTO push_devices (session_id, user_id, platform, token, updated_at) VALUES ('$shop', '$shop', 'IOS', 'x', now())"
sql "UPDATE shops SET messages_blocked_at = now() WHERE id = '$closed'"
# Only as long as no migration makes this table.
sql "CREATE TABLE IF NOT EXISTS feature_changes (id uuid PRIMARY KEY, feature varchar(30) NOT NULL, enabled boolean NOT NULL,
       reason varchar(500) NOT NULL, admin_id uuid NOT NULL, changed_at timestamptz NOT NULL)"
switch SMS true
night_falls
wait_for is_saved || fail "nobody made a backup in the night"
sql "DELETE FROM customer_messages;
     INSERT INTO customer_messages SELECT * FROM jsonb_populate_recordset(NULL::customer_messages, '$sent')"
server up --detach --no-deps --no-recreate --wait api >/dev/null 2>&1
sleep 3
good=$(nightly)
[[ $(wc -l <<<"$good") -eq 1 ]] || fail "one night has several backups: $good"
if server exec -T backups psql carservice --command "DELETE FROM user_sessions" >/dev/null 2>&1; then
  fail "the role that makes backups can change the data"
fi
ok "every night has one backup, made by a role that can only read"

# --- One comes back ---

head -c $(($(wc -c <"$good") * 9 / 10)) "$good" >"$backups/half.dump"
# Since then the photo was deleted, there is a new one and a new logo, an upload broke off, a customer was erased, and one
# has used the link that stops messages. Another one has a new address and a new phone and has agreed again, and the address
# of a third one was refused. The shop has switched off messages about insurance and switched on those about road tax, and
# another one has saved its settings for the first time. One customer was archived and one brought back. In the team everybody
# from 11 to 18 has changed, as said above. The second shop has swapped its owner and mechanic, and the owner of the third has
# deleted the account after 32 had joined as another one. A platform admin has
# stopped the messages of the second shop, and let those of the closed one go again.
sql "UPDATE shops SET name = 'After', logo_key = '$new_logo' WHERE id = '$shop';
     UPDATE shops SET status = 'SUSPENDED', closed_at = '$day 12:00Z', messages_blocked_at = NULL, updated_at = now() WHERE id = '$closed';
     UPDATE shops SET status = 'ACTIVE', closed_at = NULL, messages_blocked_at = now(), updated_at = now() WHERE id = '$opened';
     UPDATE shops SET status = 'SUSPENDED', updated_at = now() WHERE id = '$suspended';
     DELETE FROM attachments;
     INSERT INTO stored_object_deletions (object_key, due_at, shop_id, size_bytes)
     VALUES ('$photo', now() + interval '20 days', '$shop', 1), ('$logo', now() + interval '20 days', '$shop', 1),
            ('$half_sent', now() + interval '1 hour', '$shop', 1);
     UPDATE customers SET email_consent_at = NULL, messages_stopped_at = now(), updated_at = now() WHERE name = 'refuses';
     UPDATE customers SET email = 'moved@customer.test', phone = '0744 333 444', email_consent_at = now(), sms_consent_at = now(),
                          updated_at = now() WHERE name = 'moves';
     UPDATE customers SET phone = '+40744111222', updated_at = now() WHERE name = 'stays';
     UPDATE shop_settings SET notify_insurance = false, notify_road_tax = true, version = version + 1, updated_at = now() WHERE shop_id = '$shop';
     INSERT INTO shop_settings (id, shop_id, notify_road_tax, version, created_at, updated_at) VALUES ('$opened', '$opened', true, 0, now(), now());
     INSERT INTO erasures (subject, kind, shop_id, erased_at) VALUES (gen_random_uuid(), 'CUSTOMER', '$shop', now())"
sql "UPDATE customers SET archived_at = now(), updated_at = now() WHERE name = 'leaves';
     UPDATE customers SET archived_at = NULL, updated_at = now() WHERE name = 'returns';
     UPDATE users SET deleted_at = now(), updated_at = now() WHERE password_hash = 'p11';
     UPDATE users SET active = false, updated_at = now() WHERE password_hash = 'p12';
     UPDATE users SET role = 'MECHANIC', updated_at = now() WHERE password_hash IN ('p13', 'p21');
     UPDATE users SET role = 'READ_ONLY', updated_at = now() WHERE password_hash = 'p14';
     UPDATE users SET role = 'OWNER', updated_at = now() WHERE password_hash IN ('p15', 'p22');
     UPDATE users SET password_hash = 'new', updated_at = now() WHERE password_hash = 'p16';
     UPDATE users SET email = 'moved@restore.test', updated_at = now() WHERE password_hash = 'p17';
     UPDATE users SET email = 'u11@restore.test', updated_at = now() WHERE password_hash = 'p18';
     DELETE FROM share_links WHERE token_hash = '2';
     DELETE FROM invitations WHERE token_hash IN ('2', '3');
     DELETE FROM account_links WHERE right(token_hash, 2) IN ('11', '12', '16')"
sql "DELETE FROM appointments WHERE kind = 'TIME_OFF' AND right(mechanic_id::text, 2) = '11';
     UPDATE appointments SET mechanic_id = NULL WHERE starts_at > now() AND right(mechanic_id::text, 2) IN ('11', '14')"
# Of the accounts of the platform the first is removed, the second gets another password, and the third is new.
on_server "$ANSWERS/server/releases/r1-1/create-admin.sh" --remove a1@restore.test >/dev/null || fail "create-admin.sh cannot remove an account"
# Somebody has edited the list: the id is written in another way, and psql would take the last two lines as its own.
removed=$ANSWERS/server/removed-admins
{
  printf ' %s\r\n\n' "$(tr '[:lower:]' '[:upper:]' <"$removed")"
  printf '%s\n' marker-edited@restore.test '\.' 'delete from platform_admins;'
} >"$removed.edited"
mv "$removed.edited" "$removed"
sql "UPDATE platform_admins SET password_hash = 'new' WHERE email = 'a2@restore.test'"
admin 3
switch SMS false
share 3
invite 4 "$shop"
made INVITATION 00000000-0000-7000-e000-000000000004
join 32 "$suspended" OWNER
sql "SELECT erase_user('$suspended', '00000000-0000-7000-c000-000000000031', 'x', now())"
in_use="$(admins) / $(calendar) / $(team "$shop") / $(team "$opened") / $(team "$suspended") / $(open_links) / $(archived)"
attach "$new_photo"
message 1 FAILED "'ADDRESS_REFUSED'"
message 2 FAILED "'ADDRESS_REFUSED'"

if restore "$backups/half.dump"; then fail "restore.sh accepts half a file"; fi
[[ $(sql "SELECT name FROM shops WHERE id = '$shop'") == After ]] || fail "restore.sh changed the database before it had read the whole file"
server exec -T db pg_dump --username postgres --format custom postgres >"$backups/empty.dump"
if restore "$backups/empty.dump"; then fail "restore.sh accepts a backup without tables"; fi
grep -q 'nothing in it to restore' "$ANSWERS/restore" || fail "restore.sh does not say that a backup is empty: $(cat "$ANSWERS/restore")"
[[ $(sql "SELECT name FROM shops WHERE id = '$shop'") == After ]] || fail "restore.sh changed the database for an empty backup"
[[ $(server ps --services --status running | grep -cx api) == 1 ]] || fail "restore.sh stopped the API for a backup that it refuses"

restore "$good" || { cat "$ANSWERS/restore" >&2; fail "restore.sh did not work"; }
[[ $(sql "SELECT name FROM shops WHERE id = '$shop'") == Before ]] || fail "restore.sh did not bring the data back"
[[ $(sql "SELECT count(*) FROM user_sessions WHERE revoked_at IS NULL") == 0 ]] || fail "sessions from the backup are open again"
[[ $(sql "SELECT count(*) FROM push_devices") == 0 ]] || fail "a phone gets notifications again after a restore"
[[ $(team "$shop") == 'before OWNER x, u11 MECHANIC gone p11, u12 MECHANIC inactive p12, u13 MECHANIC p13, u14 READ_ONLY p14, u15 READ_ONLY p15, u16 MECHANIC new, moved MECHANIC p17, u11 MECHANIC p18' ]] \
  || fail "after the backup colleagues have lost access and rights, or changed password and address, and after a restore they are: $(team "$shop")"
[[ $(team "$opened") == 'u21 MECHANIC p21, u22 OWNER p22' ]] || fail "a shop whose owner has become a mechanic has after a restore: $(team "$opened")"
[[ $(team "$suspended") == 'u31 OWNER inactive gone -, u32 OWNER p32' ]] || fail "a shop whose only owner was erased has after a restore: $(team "$suspended")"
grep -q 'that are no id, and count for nothing: 3' "$ANSWERS/restore" || fail "the list of removed accounts has three lines that are no id, and restore.sh says: $(cat "$ANSWERS/restore")"
if grep -q marker-edited "$ANSWERS/restore"; then fail "restore.sh shows a line of the list of removed accounts that can be an address"; fi
[[ $(admins) == 'a2 new, before x' ]] || fail "one account of the platform was removed after the backup and one has another password, and after a restore there are: $(admins)"
[[ $(calendar) == '1 nobody, 2 nobody, 3 16, 4 11, 6 16' ]] || fail "after a restore the calendar of colleagues who have lost access is: $(calendar)"
[[ $(open_links) == '1, 1, 14' ]] || fail "links, invitations and new passwords that work after a restore: $(open_links)"
[[ $(archived) == 'leaves returns' ]] || fail "one customer was archived after the backup, and after a restore these are: $(archived)"
[[ $(switches) == 'SMS true true, SMS false true' ]] || fail "a feature was switched off after the backup, and after a restore there are: $(switches)"
[[ $(sql "SELECT count(*) FROM platform_admin_sessions") == 0 ]] || fail "sessions of platform admins from the backup are open again"
since_then="closed SUSPENDED $day, opened ACTIVE open, suspended SUSPENDED open"
[[ $(states) == "$since_then" ]] || fail "after a restore the shops are: $(states)"
[[ $(blocked) == opened ]] || fail "after the backup a platform admin has stopped the messages of one shop, and after a restore they are stopped for: $(blocked)"
grep -q 'are so again: 3' "$ANSWERS/restore" || fail "restore.sh does not say how many shops it has changed: $(cat "$ANSWERS/restore")"
[[ $(sql "SELECT version FROM shops WHERE id = '$shop'") == 0 ]] || fail "restore.sh changes a shop that nobody has closed"
replaced=$(find "$backups" -name '*Z-restore.dump')
[[ -n $replaced ]] || fail "restore.sh did not save what it replaced"
grep -q After <<<"$(server exec -T db pg_restore --data-only --table shops --file - <"$replaced")" || fail "restore.sh saved something else than it replaced"
[[ $(sql "SELECT count(*) FROM erasures") == 2 ]] || fail "restore.sh forgot who was erased after the backup"
[[ $(sql "SELECT count(*) FROM stored_object_deletions") == 3 && $(goes_in_30_days) == "$new_photo"$'\n'"$new_logo"$'\n'"$half_sent" ]] \
  || fail "of the files that only the replaced database knew, these are deleted in 30 days: $(goes_in_30_days)"
ok "a backup can be restored, half a one is refused, and nobody who was erased is forgotten"

wait_for is_restored || fail "after a restore, what may have been sent is $(told waiting) and $(told unplanned)"
[[ $(said_no) == t ]] || fail "somebody who stopped the messages after the backup gets them again"
[[ $(notices "$shop") == appointments ]] || fail "insurance was switched off after the backup and road tax on, and after a restore the shop writes about: $(notices "$shop")"
[[ $(consents) == 'moves, stays email sms' ]] || fail "one customer has another address since the backup, and after a restore the consents are: $(consents)"
[[ $(refusals) == 2 ]] || fail "of 2 messages whose address was refused after the backup, a restore knows $(refusals)"
[[ $(sql "SELECT count(*) FROM shops LEFT JOIN shop_settings ON shop_id = shops.id WHERE shop_id IS NULL") == 0 ]] \
  || fail "a shop that may have switched its messages on after the backup was not held"
grep -q 'are not sent: 2\.' "$ANSWERS/restore" || fail "restore.sh does not say how many messages it has dropped: $(cat "$ANSWERS/restore")"
# Only a new message shows that they leave again, and that the ones above had their chance.
comes_tomorrow 3 later
wait_for got_one later || fail "after a restore, no message leaves any more: $(told later)"
{ got_one waiting && got_one unplanned; } || fail "after a restore, customers have $(letters_to waiting) and $(letters_to unplanned) messages instead of one"
ok "after a restore nobody gets a message twice, and new ones leave"

# As after the loss of a server: all that is known of the files is what lies in the bucket.
printf '%s\r\n' "$photo" "$logo" "$new_photo" "$nobodys" "$nobodys" 'logs/today.txt' >"$ANSWERS/bucket"
for _ in 1 2; do discard || fail "the list of a bucket is refused: $(cat "$ANSWERS/discard")"; done
[[ $(goes_in_30_days) == "$new_photo"$'\n'"$new_logo"$'\n'"$half_sent"$'\n'"$nobodys" ]] \
  || fail "of the files in the bucket, these are deleted in 30 days: $(goes_in_30_days)"
echo 'logs/today.txt' >"$ANSWERS/bucket"
if discard; then fail "discard-unknown-files.sh accepts a list without a file of ours"; fi

restore "$replaced" || { cat "$ANSWERS/restore" >&2; fail "a restore cannot be undone"; }
[[ $(sql "SELECT name || count(attachments.id) FROM shops JOIN attachments ON shop_id = shops.id GROUP BY name") == After1 ]] || fail "after undoing a restore, something is missing"
[[ "$(admins) / $(calendar) / $(team "$shop") / $(team "$opened") / $(team "$suspended") / $(open_links) / $(archived)" == "$in_use" ]] \
  || fail "after undoing a restore, teams, links and archived customers are not as before: $(admins) / $(calendar) / $(team "$shop") / $(team "$opened") / $(team "$suspended") / $(open_links) / $(archived)"
[[ $(goes_in_30_days) == "$nobodys" ]] || fail "undoing a restore deletes these files: $(goes_in_30_days)"
[[ $(waiting '0 hours' '1 hour') == "$half_sent" ]] || fail "undoing a restore changes when a broken upload is deleted"
[[ $(notices "$shop") == 'appointments road tax' && $(notices "$opened") == 'road tax' ]] \
  || fail "after undoing a restore, the two shops write about: $(notices "$shop") and $(notices "$opened")"
[[ $(blocked) == opened ]] || fail "after undoing a restore, the messages are stopped for: $(blocked)"
[[ $(consents) == 'moves email sms, stays email sms' ]] || fail "after undoing a restore, the consents are: $(consents)"
ok "a file that the database in use knows stays, all others go after 30 days, also when a restore is undone"

# As if the next restore had stopped half way: the accounts of the platform are those of the backup.
admin 1
sql "UPDATE platform_admins SET password_hash = 'p2' WHERE email = 'a2@restore.test'"
# The files of both restores still say that this shop is closed. Only the newest state counts.
sql "UPDATE shops SET status = 'ACTIVE', closed_at = NULL, updated_at = now() WHERE id = '$closed'"
restore "$good" || { cat "$ANSWERS/restore" >&2; fail "restore.sh does not work a third time"; }
[[ $(admins) == 'a2 new, before x' ]] || fail "when a restore is run again after a failure, the accounts of the platform are: $(admins)"
[[ $(states) == 'closed ACTIVE open, opened ACTIVE open, suspended SUSPENDED open' ]] || fail "after a third restore the shops are: $(states)"
{ got_one waiting && got_one unplanned && got_one later; } || fail "after three restores, customers have $(letters_to waiting), $(letters_to unplanned) and $(letters_to later) messages instead of one"
ok "a shop that was closed, opened or suspended after the backup stays so"

# --- One fails ---

night_falls
{ wait_for is_saved && wait_for look; } || fail "after a restore nobody makes backups"
sql "ALTER ROLE backup PASSWORD 'another'"
night_falls
wait_for is_missed || fail "a night without a backup goes unnoticed"
grep -q 'The database is not saved' "$ANSWERS/look" || fail "nobody says why there is no backup: $(cat "$ANSWERS/look")"
[[ -z $(nightly) ]] || fail "a night that failed left a file that looks like a backup"
sql "ALTER ROLE backup PASSWORD 'x'"
wait_for look || fail "after a night that failed, nobody tries again"
[[ -n $(nightly) ]] || fail "the backups are said to be fine, but there is none"
ok "a time without a backup is noticed, and the next try comes soon"

# --- Every four hours ---

# Puts the clock of the container to <hours> and <minutes> after 01:00 UTC of tomorrow.
tomorrow=$((($(date +%s) / 86400 + 1) * 86400 + 3600))
clock_to() { echo $((tomorrow + $1 * 3600 + $2 * 60 - $(date +%s))) >"$ANSWERS/ahead"; }
day=$(date -u -r "$tomorrow" +%Y%m%d 2>/dev/null || date -u -d "@$tomorrow" +%Y%m%d)
# Hour and kind of all that were made tomorrow, and after that.
made_tomorrow() { find "$backups" -name "$day*" -o -name "*Z-between.dump" | sed 's|.*/||' | sort | sed "s/^${day}T\(..\)....Z-/\1 /; s/\.dump//" | paste -s -d , -; }
has_made() { [[ $(made_tomorrow) == "$1" ]]; }
find "$backups" -name '*Z-between.dump' -delete
clock_to 0 5
wait_for has_made '01 nightly' || fail "after 01:00 there are: $(made_tomorrow)"
clock_to 3 55
sleep 3
has_made '01 nightly' || fail "before 05:00 there are: $(made_tomorrow)"
clock_to 4 5
wait_for has_made '01 nightly,05 between' || fail "after 05:00 there are: $(made_tomorrow)"
clock_to 20 5
wait_for has_made '01 nightly,05 between,21 between' || fail "after a server was away until 21:00 there are: $(made_tomorrow)"
clock_to 76 10
wait_for has_made '01 nightly,21 between' || fail "of those between, the ones of the last three days are: $(made_tomorrow)"
find "$backups" -newer "$ANSWERS/evening" \( -name '*Z-between.dump' -o -name '*Z-nightly.dump' \) -delete
# What was sent tomorrow is not the last one of today.
rm -f "$ANSWERS/server/outgoing/send/sent" "$ANSWERS/server/outgoing/encrypted"
echo 0 >"$ANSWERS/ahead"
wait_for look || fail "with the right clock again, nobody makes backups: $(cat "$ANSWERS/look")"
ok "the database is saved every four hours, the one of the night stays, and the others go after three days"

# --- Old ones go ---

for days in 29 31; do
  touch -t "$(days_ago "$days" %Y%m%d%H%M)" "$backups/$days days old.dump"
  touch "$backups/$(days_ago "$days" %Y%m%dT%H%M%SZ)-copied-back-after-$days-days.dump"
done
for _ in $(seq 20); do
  left=$(find "$backups" -name '* days*' -o -name '*-days*' | sed -e 's/.*Z-//' -e 's|.*/||' | sort | paste -s -d , -)
  if [[ $left != *31* ]]; then break; fi
  sleep 0.5
done
[[ $left == "29 days old.dump,copied-back-after-29-days.dump" ]] || fail "of backups with 29 and 31 days, these stay: $left"
ok "a backup goes after 30 days, also one made by hand or copied back"
