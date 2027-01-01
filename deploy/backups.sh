#!/usr/bin/env bash
# Saves the database every night and deletes each file that is 30 days old, whoever made it. compose.yaml keeps this
# running. "backups.sh check" says whether last night worked, for the health of the container.
set -euo pipefail

time_of() { date -u -d "@$1" +%Y%m%dT%H%M%SZ; }
now() { date +%s; }
# From the names, because a file that was copied back to this server looks new.
newest() { find /backups -maxdepth 1 -name '*Z-nightly.dump' | sort | tail -n 1 | sed 's|.*/||'; }

if [[ ${1-} == check ]]; then
  # A day, and two hours in which it could be tried again.
  [[ $(newest) > $(time_of $(($(now) - 26 * 3600))) ]]
  exit
fi

# Only a file that is complete, readable and on the disk gets the name of a backup.
save() {
  local unfinished=/backups/unfinished-nightly name
  name=$(time_of "$(now)")-nightly.dump
  pg_dump --format custom --file "$unfinished" carservice \
    && pg_restore --file /dev/null "$unfinished" \
    && sync "$unfinished" \
    && mv "$unfinished" "/backups/$name" \
    && echo "Saved $name"
}

umask 077
while :; do
  # Since the last 01:00 UTC. A new server gets its first backup at once.
  night=$(time_of $(((($(now) - 3600) / 86400) * 86400 + 3600)))
  if [[ $(newest) < $night ]]; then
    save || echo "There is no backup of this night. The next try is in an hour." >&2
  fi

  days=30
  find /backups -type f -mmin +$((days * 24 * 60)) -print -delete
  oldest=$(time_of $(($(now) - days * 24 * 3600)))
  find /backups -type f -name '[0-9]*T[0-9]*Z-*' | while read -r file; do
    if [[ ${file##*/} < $oldest ]]; then
      echo "$file"
      rm -f -- "$file"
    fi
  done
  sleep 3600
done
