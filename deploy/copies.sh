#!/usr/bin/env bash
# Sends the encrypted backups out of outgoing to a bucket elsewhere (ADR 0028). compose.yaml keeps this running, next to
# backups.sh and not in it, because whoever reaches the internet must not reach the database. "copies.sh check" says whether
# the last one has arrived.
set -euo pipefail

time_of() { date -u -d "@$1" +%Y%m%dT%H%M%SZ; }

if [[ ${1-} == check ]]; then
  # The time of the last backup that is elsewhere, and not when it was sent.
  [[ -z ${COPIES_BUCKET-} || $(cat /outgoing/sent 2>/dev/null) > $(time_of $(($(date +%s) - 6 * 3600))) ]]
  exit
fi

# For the alert CopyMissing: when the backup was made that arrived last, and 0 before the first.
note() {
  local last seconds=0
  last=$(cat /outgoing/sent 2>/dev/null) || true
  if [[ -n $last ]]; then seconds=$(date -u -D %Y%m%dT%H%M%SZ -d "$last" +%s); fi
  echo "carservice_copy_last_seconds $seconds" >/metrics/copies.unfinished && mv /metrics/copies.unfinished /metrics/copies.prom
}

if [[ -z ${COPIES_BUCKET-} ]]; then
  # Without this number there is no alert.
  rm -f /metrics/copies.prom
  echo "There are no copies of the backups elsewhere, see docs/runbook.md."
  while :; do sleep 3600; done
fi

# One request, with the hash of the file in its signature, so that the storage refuses half a file. The key goes through a pipe,
# because everybody on the server can read the arguments of a program.
send() {
  local file=$1 kind=$2 hash status
  hash=$(sha256sum "$file" | cut -d ' ' -f 1)
  # Nobody waits for a storage that says nothing for a minute.
  status=$(printf 'user = "%s:%s"\n' "$COPIES_ACCESS_KEY" "$COPIES_SECRET_KEY" \
    | curl --config - --aws-sigv4 "aws:amz:$COPIES_REGION:s3" --header "x-amz-content-sha256: $hash" --upload-file "$file" \
      --silent --connect-timeout 10 --speed-limit 1000 --speed-time 60 --output /dev/null --write-out '%{http_code}' \
      "${COPIES_ENDPOINT%/}/$COPIES_BUCKET/$kind/${file##*/"$kind"-}") || true
  if [[ $status != 200 ]]; then
    # Without the name: whoever knows it could overwrite a copy.
    echo "The storage did not take the last $kind backup: ${status/000/no answer}. The next try is in 15 minutes." >&2
    return 1
  fi
}

umask 077
while :; do
  pause=60
  for file in /outgoing/nightly-*.dump.age /outgoing/between-*.dump.age; do
    if [[ ! -f $file ]]; then continue; fi
    kind=${file##*/}
    kind=${kind%%-*}
    saved=${file##*/"$kind"-}
    saved=${saved%%-*}
    if send "$file" "$kind"; then
      rm -f -- "$file"
      # An older one can come later, if it was refused before.
      if [[ $saved > $(cat /outgoing/sent 2>/dev/null) ]]; then echo "$saved" >/outgoing/sent; fi
      echo "The $kind backup of $saved is elsewhere too."
    else
      pause=900
    fi
  done
  note || echo "The time of the last copy cannot be written down, so there will be an alert." >&2
  sleep "$pause"
done
