#!/usr/bin/env bash
# Proves that a copy of a backup can be restored, from nothing but the copy and the private key of the owner:
#   drill.sh <copy.dump.age> <file with the private key>
# It starts an empty stack of its own, with the images of this commit and without any way out, restores the copy there as on a
# server, compares what the database has with what the file has, and removes everything. See docs/runbook.md.
set -euo pipefail

if [[ $# -ne 2 || ! -f $1 || ! -f $2 ]]; then
  echo "Usage: drill.sh <copy.dump.age> <file with the private key>" >&2
  exit 2
fi
copy=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
key=$(cd "$(dirname "$2")" && pwd)/$(basename "$2")
saved=$(basename "$copy")
saved=${saved%%-*}
if [[ ! $saved =~ ^[0-9]{8}T[0-9]{6}Z$ ]]; then
  echo "The name of a copy begins with its time, such as 20270105T010012Z-9f2c0a7d5e3b1f84.dump.age." >&2
  exit 2
fi
cd "$(dirname "$0")/.."

export COMPOSE_PROJECT_NAME=carservice-drill REPOSITORY=$PWD RELEASE=r0-0
DEPLOY_USER=$(id -u):$(id -g)
export DEPLOY_USER
if [[ -n $(docker ps --all --quiet --filter "label=com.docker.compose.project=$COMPOSE_PROJECT_NAME") ]]; then
  echo "Another drill is running. If it was killed: docker compose --project-name $COMPOSE_PROJECT_NAME down --volumes" >&2
  exit 1
fi
umask 077
server=$(mktemp -d "${TMPDIR:-/tmp}/carservice-drill.XXXXXX")
export COMPOSE_FILE=$server/releases/$RELEASE/compose.yaml:$PWD/ci/drill.yaml
compose() { docker compose --env-file "$server/.env" "$@"; }
clean_up() {
  local status=$?
  if [[ $status -ne 0 ]]; then
    compose logs --no-color --tail 20 >&2 || true
    echo "The drill has failed." >&2
  fi
  compose down --volumes --remove-orphans --timeout 5 >/dev/null 2>&1 || true
  rm -rf "$server"
  exit "$status"
}
trap clean_up EXIT

# The folders of a server, with passwords that die with them.
mkdir -p "$server/releases/$RELEASE" "$server/db" "$server/backups" "$server/outgoing/send" "$server/metrics/backups" \
  "$server/metrics/copies" "$server/bin"
cp -R deploy/. "$server/releases/$RELEASE"
cp deploy/db/create-role.sh "$server/db"
# The role that makes the tables reads this file inside of the container, and not as the user of here.
chmod 755 "$server/db" "$server/db/create-role.sh" "$server/releases/$RELEASE/backups.sh"
sed -e 's/^SITE_DOMAIN=.*/SITE_DOMAIN=drill.invalid/' -e 's/^SENTRY_ENVIRONMENT=.*/SENTRY_ENVIRONMENT=drill/' \
  -e "s/_PASSWORD=\$/&$(openssl rand -hex 24)/" deploy/.env.example >"$server/.env"
cat >"$server/api.env" <<SETTINGS
APP_JWT_KEYS_0_ID=drill
APP_JWT_KEYS_0_SECRET=$(openssl rand -base64 32)
SPRING_MAIL_HOST=mail.invalid
SPRING_MAIL_PORT=587
SPRING_MAIL_USERNAME=drill
SPRING_MAIL_PASSWORD=drill
APP_MAIL_FROM=no-reply@drill.invalid
APP_MAIL_SUPPORT=help@drill.invalid
APP_MESSAGES_SENDCRON=-
APP_ERASURE_CRON=-
SETTINGS
# macOS has no flock, and nobody else restores here.
if ! command -v flock >/dev/null; then ln -s "$(type -P true)" "$server/bin/flock"; fi
export PATH=$PATH:$server/bin

compose build api backups
began=$(date +%s)
compose up --detach --wait --wait-timeout 300 db api backups
ready=$(date +%s)

echo "Decrypting"
# With the time of now, or backups.sh would delete one that is over 30 days old.
dump=$server/backups/$(date -u +%Y%m%dT%H%M%SZ)-copy.dump
docker run --rm --interactive --network none --user "$DEPLOY_USER" --volume "$copy:/copy:ro" --entrypoint age \
  carservice-drill-backups --decrypt --identity - /copy <"$key" >"$dump"
decrypted=$(date +%s)
"$server/releases/$RELEASE/restore.sh" "$dump"
ended=$(date +%s)

# in_file <table>: how many rows the file has, and the newest updated_at of them. Not from the database, so that both can be
# compared. A time is written there with as many digits as it needs, which sorts like the time itself.
in_file() {
  compose exec -T db pg_restore --data-only --table "$1" --file - <"$dump" | LC_ALL=C awk -F '\t' '
    /^\\\.$/ { inside = 0 }
    inside { n++; if ($at > last) last = $at }
    /^COPY public\./ {
      inside = 1
      sub(/^[^(]*\(/, "")
      sub(/\).*$/, "")
      columns = split($0, has, ", ")
      for (i = 1; i <= columns; i++) if (has[i] == "updated_at") at = i
    }
    END { print n + 0, last }'
}
sql() { compose exec -T db psql --username postgres --no-align --tuples-only --set ON_ERROR_STOP=1 carservice --command "$1"; }
report=
for what in "shops shops" "vehicles vehicles" "service_records jobs"; do
  file=$(in_file "${what% *}")
  database=$(sql "SELECT count(*) || ' ' || coalesce(max(updated_at)::text, '') FROM ${what% *}")
  # restore.sh may change the state of a shop. Of the others not a row.
  if [[ ${file%% *} != "${database%% *}" || (${what% *} != shops && $file != "$database") ]]; then
    echo "Of ${what#* } the file has $file, and the database $database." >&2
    exit 1
  fi
  report+="${file%% *} ${what#* }, "
  if [[ ${what#* } == jobs ]]; then last=${file#* }; fi
done
# Nobody who was erased before the copy may be in it. The list of them is.
back=$(sql "SELECT count(*) FROM erasures WHERE kind = 'CUSTOMER' AND subject IN (SELECT id FROM customers)")
erased=$(sql "SELECT count(*) FROM erasures WHERE kind = 'CUSTOMER'")
if [[ $back != 0 ]]; then
  echo "Customers who were erased and are in this copy: $back. That is right only if the server had a restore on the day of the" \
    "copy: they are back then until 00:30 UTC. Take the copy of the next night. If they are in that one too, erasing does" \
    "not work, and that has to be repaired at once." >&2
  exit 1
fi

size=$(($(wc -c <"$copy") / 1000000))
echo
echo "The copy of $saved can be restored. For docs/restore-drills.md:"
echo "| $(date -u +%F) | $saved | $size MB | $((ready - began)) s | $((decrypted - ready)) s | $((ended - decrypted)) s | ${report%, } | $last | $erased, none of them there |"
