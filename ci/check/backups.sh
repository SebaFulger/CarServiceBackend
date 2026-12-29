#!/usr/bin/env bash
# The backups of a server: they go after 30 days.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

backups=$ANSWERS/server/backups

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
