#!/usr/bin/env bash
# The backups of a server: they go after 30 days, and one that is restored brings everything back.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

backups=$ANSWERS/server/backups
sql() { server exec -T db psql --username postgres --no-align --tuples-only --quiet --set ON_ERROR_STOP=1 carservice --command "$1"; }
restore() { on_server "$ANSWERS/server/releases/r1-1/restore.sh" "$1" >"$ANSWERS/restore" 2>&1; }

# --- Old ones go ---

days_ago() { date -u -d "-$1 days" "+$2" 2>/dev/null || date -u -v "-$1d" "+$2"; }
for days in 29 31; do
  touch -t "$(days_ago "$days" %Y%m%d%H%M)" "$backups/$days days old.dump"
  touch "$backups/$(days_ago "$days" %Y%m%dT%H%M%SZ)-copied-back-after-$days-days.dump"
done
server restart old-backups >/dev/null 2>&1
for _ in $(seq 20); do
  left=$(find "$backups" -type f | sed -e 's/.*Z-//' -e 's|.*/||' | sort | paste -s -d , -)
  if [[ $left != *31* ]]; then break; fi
  sleep 0.5
done
[[ $left == "29 days old.dump,copied-back-after-29-days.dump" ]] || fail "of backups with 29 and 31 days, these stay: $left"
ok "a backup goes after 30 days, also one made by hand or copied back"

# --- One comes back ---

sql "INSERT INTO shops (id, name, currency, time_zone, status, version, created_at, updated_at)
     VALUES ('00000000-0000-7000-8000-000000000001', 'Before', 'RON', 'Europe/Bucharest', 'ACTIVE', 0, now(), now());
     INSERT INTO users (id, shop_id, email, full_name, password_hash, role, active, version, created_at, updated_at)
     SELECT id, id, 'before@restore.test', 'Before', 'x', 'OWNER', true, 0, now(), now() FROM shops;
     INSERT INTO user_sessions (id, shop_id, user_id, client, created_at, expires_at)
     SELECT id, id, id, 'WEB', now(), now() + interval '1 day' FROM shops"
server exec -T db pg_dump --username postgres --format custom carservice >"$backups/good.dump"
head -c $(($(wc -c <"$backups/good.dump") * 9 / 10)) "$backups/good.dump" >"$backups/half.dump"
sql "UPDATE shops SET name = 'After'"

if restore "$backups/half.dump"; then fail "restore.sh accepts half a file"; fi
[[ $(sql "SELECT name FROM shops") == After ]] || fail "restore.sh changed the database before it had read the whole file"
[[ $(server ps --services --status running | grep -cx api) == 1 ]] || fail "restore.sh stopped the API for half a file"

restore "$backups/good.dump" || { cat "$ANSWERS/restore" >&2; fail "restore.sh did not work"; }
[[ $(sql "SELECT name FROM shops") == Before ]] || fail "restore.sh did not bring the data back"
[[ $(sql "SELECT count(*) FROM user_sessions WHERE revoked_at IS NULL") == 0 ]] || fail "sessions from the backup are open again"
replaced=$(find "$backups" -name '*Z-restore.dump')
[[ -n $replaced ]] || fail "restore.sh did not save what it replaced"
grep -q After <<<"$(server exec -T db pg_restore --data-only --table shops --file - <"$replaced")" || fail "restore.sh saved something else than it replaced"
ok "a backup can be restored, half a one is refused, and what was there is saved"
