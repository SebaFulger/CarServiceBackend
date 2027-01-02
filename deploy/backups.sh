#!/usr/bin/env bash
# Saves the database every four hours, encrypts a copy for elsewhere, and deletes what is too old. compose.yaml keeps this
# running. "backups.sh check" says whether the last ones worked, for the health of the container.
set -euo pipefail

hour=3600 day=86400
time_of() { date -u -d "@$1" +%Y%m%dT%H%M%SZ; }
now() { date +%s; }
# newest <kind>: from the names, because a file that was copied back to this server looks new.
newest() { find /backups -maxdepth 1 -name "*Z-$1.dump" | sort | tail -n 1 | sed 's|.*/||'; }
newest_of_both() { { newest nightly; newest between; } | sort | tail -n 1; }
# For the alert BackupMissing: when the newest one was made.
note() {
  local last
  last=$(newest_of_both)
  if [[ -z $last ]]; then return; fi
  echo "carservice_backup_last_seconds $(date -u -D %Y%m%dT%H%M%SZ -d "${last%%-*}" +%s)" >/metrics/backups.unfinished \
    && mv /metrics/backups.unfinished /metrics/backups.prom
}

if [[ ${1-} == check ]]; then
  # Four hours, and two in which it could be tried again.
  [[ $(newest_of_both) > $(time_of $(($(now) - 6 * hour))) ]]
  exit
fi

# save <kind>. Only a file that is complete, readable and on the disk gets the name of a backup.
save() {
  local unfinished=/backups/unfinished-by-itself name
  name=$(time_of "$(now)")-$1.dump
  pg_dump --format custom --file "$unfinished" carservice \
    && pg_restore --file /dev/null "$unfinished" \
    && sync "$unfinished" \
    && mv "$unfinished" "/backups/$name" \
    && echo "Saved $name"
}

# Puts the newest backup into outgoing/send, encrypted for the key whose other half only the owner has. copies.sh sends it. Nobody
# on this server can know the names of older copies, and so cannot overwrite them: the random part is written down nowhere.
#
# The container for copies sees only outgoing/send. Somebody in it could leave links there that lead to the backups, so nothing is
# written in that folder. What is finished is moved into it.
encrypt() {
  local name kind random unfinished=/outgoing/unfinished
  name=$(newest_of_both)
  # With another key, the newest one is sent once more.
  if [[ -z $name || $(cat /outgoing/encrypted 2>/dev/null) == "$name $BACKUP_PUBLIC_KEY" ]]; then return; fi
  kind=${name##*-}
  kind=${kind%.dump}
  random=$(od -An -N8 -tx1 /dev/urandom | tr -d ' \n')
  age --encrypt --recipient "$BACKUP_PUBLIC_KEY" --output "$unfinished" "/backups/$name" \
    && sync "$unfinished" \
    && find /outgoing/send -maxdepth 1 -name "$kind-*" -delete \
    && mv -T "$unfinished" "/outgoing/send/$kind-${name%%-*}-$random.dump.age" \
    && echo "$name $BACKUP_PUBLIC_KEY" >/outgoing/encrypted
}

umask 077
while :; do
  # Since 01:00 UTC, and since the last of 01, 05, 09, 13, 17 and 21. A new server gets its first backup at once.
  night=$(time_of $(((($(now) - hour) / day) * day + hour)))
  turn=$(time_of $(((($(now) - hour) / (4 * hour)) * 4 * hour + hour)))
  kind=
  if [[ $(newest nightly) < $night ]]; then
    kind=nightly
  elif [[ $(newest_of_both) < $turn ]]; then
    kind=between
  fi
  if [[ -n $kind ]]; then
    save "$kind" || echo "The database is not saved. The next try is in 15 minutes." >&2
  fi
  note || echo "The time of the last backup cannot be written down, so there will be an alert." >&2

  if [[ -n ${BACKUP_PUBLIC_KEY-} ]]; then
    encrypt || echo "There is no encrypted copy of the last backup. The next try is in 15 minutes." >&2
  else
    find /outgoing -type f -delete
  fi

  days=30
  find /backups -type f -mmin +$((days * 24 * 60)) -print -delete
  # Those of the day are only there for the newest state.
  oldest=$(time_of $(($(now) - days * day)))
  oldest_between=$(time_of $(($(now) - 3 * day)))
  find /backups -type f -name '[0-9]*T[0-9]*Z-*' | while read -r file; do
    if [[ ${file##*/} < $oldest || ($file == *Z-between.dump && ${file##*/} < $oldest_between) ]]; then
      echo "$file"
      rm -f -- "$file"
    fi
  done
  sleep 900
done
