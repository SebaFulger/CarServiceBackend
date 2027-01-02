#!/usr/bin/env bash
# Measures the whole stack of a server under load, next to whatever else runs on this machine. README.md says what the
# numbers mean.
#   run.sh up      starts the stack and fills it with 500 shops and a million jobs, in some ten minutes
#   run.sh day     the busiest hour, eight minutes of it. Ends with an error if a limit is passed
#   run.sh long    the same for 15 minutes with a backup in them, and then twice as much for 5
#   run.sh ramp    more and more until it breaks, 15 minutes
#   run.sh flood   somebody fills the memory of nginx from 5 addresses, and then from 20, nine minutes
#   run.sh down    removes all of it
# SERVER=small is 2 processors, SERVER=large is 4. RATE is how many screens are opened in a second. With these, up asks
# for another server, and keeps the data that is there: DB_MEMORY=512m, WEB_MEMORY=512m, and DISK_READS=5000 for a disk that
# reads only so many blocks in a second. The one of a laptop is so fast that it hides how often PostgreSQL has to read.
set -euo pipefail
cd "$(dirname "$0")/.."

case ${SERVER:-small} in
  small) SERVER_CPUS=${SERVER_CPUS:-0-1} CLIENT_CPUS=${CLIENT_CPUS:-2-9} ;;
  large) SERVER_CPUS=${SERVER_CPUS:-0-3} CLIENT_CPUS=${CLIENT_CPUS:-4-9} ;;
  *) echo "SERVER is small or large" >&2; exit 2 ;;
esac
# Mounted into the containers, and the same for each command until down.
WORK=${WORK:-${TMPDIR:-/tmp}/carservice-load}
WORK=${WORK%/}
API_IMAGE=${API_IMAGE:-carservice-load-api}
WEB_IMAGE=${WEB_IMAGE:-carservice-load-web}
BACKUPS_IMAGE=${BACKUPS_IMAGE:-carservice-load-backups}
DEPLOY_USER=$(id -u):$(id -g)
export SERVER_CPUS CLIENT_CPUS WORK API_IMAGE WEB_IMAGE BACKUPS_IMAGE DEPLOY_USER

# up writes this file into its folder, and the other commands touch no folder without it.
mark=$WORK/made-by-run.sh
need_own_folder() {
  if [[ -n $WORK && -f $mark ]]; then return; fi
  echo "'$WORK' was not made by run.sh up." >&2
  exit 2
}

compose() {
  RELEASE=load docker compose --project-name carservice-load --env-file "$WORK/.env" \
    --file "$WORK/releases/load/compose.yaml" --file "$WORK/server.yaml" --file load/compose.yaml "$@"
}
psql() { compose exec -T db psql --username carservice --dbname carservice --quiet --set ON_ERROR_STOP=1 "$@"; }

# What a container mounts, so that an edited script counts at once.
copy_scripts() {
  mkdir -p "$WORK/load" "$WORK/results"
  rm -f "$WORK/results/messages"
  cp load/*.js load/*.mjs load/*.sh load/*.sql ci/check/pebble.json ci/check/pebble-ca.pem "$WORK/load"
}

# The limits for memory are those of deploy/compose.yaml, which allows no swap either.
describe_server() {
  awk -v cpus="$SERVER_CPUS" -v db="${DB_MEMORY-}" -v web="${WEB_MEMORY-}" -v reads="${DISK_READS-}" -v disk="${DISK:-/dev/vdb}" '
    BEGIN { print "services:" }
    /^[a-z]/ { services = /^services:/ }
    services && /^  [a-z-]+:$/ {
      printf "  %s\n    cpuset: \"%s\"\n", $1, cpus
      if ($1 == "db:" && db != "") printf "    mem_limit: %s\n    memswap_limit: %s\n", db, db
      if ($1 == "web:" && web != "") printf "    mem_limit: %s\n    memswap_limit: %s\n", web, web
      if ($1 == "db:" && reads != "") printf "    blkio_config: { device_read_iops: [{ path: %s, rate: %s }] }\n", disk, reads
    }' deploy/compose.yaml >"$WORK/server.yaml"
}

up() {
  if [[ -z $WORK || ( ! -f $mark && -n $(ls -A "$WORK" 2>/dev/null) ) ]]; then
    echo "'$WORK' has something in it that is not from run.sh. Choose another folder with WORK." >&2
    exit 2
  elif [[ -f $mark && ! -f $WORK/loaded ]]; then
    echo "The last up did not come to its end. First: run.sh down" >&2
    exit 2
  fi
  if [[ -z ${SKIP_BUILD-} ]]; then
    docker build --tag "$API_IMAGE" .
    docker build --tag "$WEB_IMAGE" "../car-service-frontend l"
    docker build --tag "$BACKUPS_IMAGE" deploy/backups
  fi
  if [[ -f $WORK/loaded ]]; then
    describe_server
    copy_scripts
    compose up --detach --wait --wait-timeout 300
    return
  fi
  mkdir -p "$WORK"
  touch "$mark"
  # The folders of a server, see docs/runbook.md. Every password is new and dies with the stack.
  mkdir -p "$WORK/releases/load" "$WORK/db" "$WORK/backups" "$WORK/outgoing/send" "$WORK/metrics/backups" "$WORK/metrics/copies"
  cp -R deploy/. "$WORK/releases/load"
  cp deploy/db/create-role.sh "$WORK/db"
  sed -e 's/^SITE_DOMAIN=.*/SITE_DOMAIN=carservice.test/' -e 's/^SENTRY_ENVIRONMENT=.*/SENTRY_ENVIRONMENT=load/' \
    -e "s/_PASSWORD=\$/&$(openssl rand -hex 24)/" deploy/.env.example >"$WORK/.env"
  cat >"$WORK/api.env" <<SETTINGS
APP_JWT_KEYS_0_ID=load
APP_JWT_KEYS_0_SECRET=$(openssl rand -base64 32)
SPRING_MAIL_HOST=mail
SPRING_MAIL_PORT=1025
APP_MAIL_SECURE=false
APP_MAIL_FROM=no-reply@carservice.test
APP_MAIL_SUPPORT=help@carservice.test
APP_MESSAGES_FROMHOUR=0
APP_MESSAGES_TOHOUR=24
APP_MESSAGES_PLANCRON=0 */5 * * * *
APP_BREACHEDPASSWORDS_ENABLED=false
APP_STORAGE_ENDPOINT=http://storage:7070
APP_STORAGE_REGION=us-east-1
APP_STORAGE_BUCKET=carservice
APP_STORAGE_ACCESS_KEY=carservice
APP_STORAGE_SECRET_KEY=carservice-load
APP_SCANNER=none
SETTINGS
  describe_server
  copy_scripts
  compose up --detach --wait --wait-timeout 300
  # Nobody plans messages or watches while the data comes in, and PostgreSQL may use the whole machine for it.
  compose stop api backups prometheus
  docker update --cpuset-cpus '' --memory 4g --memory-swap 4g "$(compose ps --quiet db)" >/dev/null
  time psql --file /load/volume.sql
  # The one person of the platform. Not in volume.sql, because the password is public: it must not get into any other database.
  psql --command "INSERT INTO platform_admins (id, email, password_hash, created_at)
    SELECT gen_random_uuid(), 'admin@load.test', password_hash, now() FROM users LIMIT 1"
  touch "$WORK/loaded"
  compose up --detach --wait --wait-timeout 300 --force-recreate db api backups prometheus web
}

# Every five seconds: what each container of the server uses, and how many requests wait for a connection to the database.
watch_server() {
  while true; do
    docker stats --no-stream --format "$(date +%T) {{.Name}} {{.CPUPerc}} {{.MemUsage}}" \
      carservice-load-{web,api,db,prometheus,grafana}-1 | sed 's/carservice-load-//' || true
    compose exec -T api wget -q -O - http://127.0.0.1:8081/actuator/prometheus 2>/dev/null \
      | awk -v at="$(date +%T)" '/^hikaricp_connections_(active|pending)\{/ { sub(/\{.*/, "", $1); printf "%s %s %s\n", at, $1, $2 }' || true
    sleep 3
  done
}

# How much PostgreSQL has read from the disk so far, in MB and in reads. Plenty means that it has too little memory.
disk_reads() {
  compose exec -T db cat /sys/fs/cgroup/io.stat \
    | awk '{ for (i = 2; i <= NF; i++) { split($i, n, "="); if (n[1] == "rbytes") mb += n[2] / 1e6; if (n[1] == "rios") reads += n[2] } } END { printf "%d %d", mb, reads }'
}

# What Prometheus thought of it, by the rules of deploy/alerts.yml: what would have been an email, and how near two others came.
ask_prometheus() { compose exec -T prometheus promtool query instant http://127.0.0.1:9090 "$1" </dev/null; }
alerts_of() {
  local seconds=$1 normal="job='api',uri!~'/actuator.*|.*/(uploads|exports|auth|admin)/.*|.*[.]pdf|.*/export'"
  echo "The worst share of answers over 300 ms (an alert is above 0.05), and the most requests that waited for a connection:"
  ask_prometheus "max_over_time((1 - sum(increase(http_server_requests_seconds_bucket{$normal,le='0.3'}[10m])) / sum(increase(http_server_requests_seconds_count{$normal}[10m])))[${seconds}s:15s])"
  ask_prometheus "max_over_time(hikaricp_connections_pending{job='api'}[${seconds}s])"
  echo "Alerts that fired meanwhile:"
  ask_prometheus "count by (alertname) (count_over_time(ALERTS{alertstate='firing',alertname!='Heartbeat'}[${seconds}s]))" | tee "$WORK/results/alerts"
  echo "Alerts that only began:"
  ask_prometheus "count by (alertname) (count_over_time(ALERTS{alertstate='pending'}[${seconds}s]))"
}

press() {
  copy_scripts
  psql --file /load/people.sql >"$WORK/results/people.json"
  watch_server >"$WORK/results/server.txt" &
  local watcher=$! status=0 run saved stored before after
  disown
  run=$(date +%s)
  before=$(disk_reads)
  PROFILE=$1 RUN=$run compose run --rm --no-TTY k6 2> >(tee "$WORK/results/messages" >&2) &
  local people=$!
  "during_$1"
  wait "$people" || status=$?
  kill "$watcher"
  echo "The most that each container used at once, in percent of one processor, and of memory. Then connections to the database."
  sort -k2,2 -k3,3gr "$WORK/results/server.txt" | awk '!seen[$2]++ { $1 = ""; print " " $0 }'
  after=$(disk_reads)
  echo "PostgreSQL read $(((${after% *} - ${before% *}) / 1000)) GB from the disk, in $((${after#* } - ${before#* })) reads."
  alerts_of "$(($(date +%s) - run))"
  if [[ ($1 == day || $1 == long) && $(cat "$WORK/results/alerts") == *alertname* ]]; then
    echo "An alert fired in the busiest hour." >&2
    status=1
  fi
  saved=$(cat "$WORK/results/jobs")
  stored=$(psql --tuples-only --no-align --command \
    "SELECT count(*) || ' ' || count(DISTINCT description) FROM service_records WHERE description LIKE '%(load $run %' AND created_at > now() - interval '1 day'")
  echo "Jobs that people saved: $saved. In the database: ${stored% *}, and ${stored#* } different ones."
  # While it breaks, an answer may be lost after the job was saved.
  if [[ $1 != ramp && $1 != flood && $stored != "$saved $saved" ]]; then
    echo "A job is missing or there twice." >&2
    status=1
  fi
  return "$status"
}

begun() { until grep -q 'people begin' "$WORK/results/messages" 2>/dev/null; do sleep 0.2; done; }
during_day() { :; }
during_ramp() { :; }
# What deploy/backups.sh does for one, ten minutes after everybody has signed in.
during_long() {
  begun
  sleep 780
  echo "A backup begins at $(date +%T)"
  compose exec -T backups sh -c 'pg_dump --format custom --file /backups/load.dump carservice && pg_restore --file /dev/null /backups/load.dump && ls -l /backups/load.dump && rm /backups/load.dump'
  echo "and is done at $(date +%T)"
}
during_flood() {
  begun
  sleep 120
  attack 5 88
  sleep 62
  attack 20 118
}
attack() {
  local peak
  echo "$1 addresses begin at $(date +%T)"
  compose run --rm --no-TTY attacker "$1" "$2"
  echo "and end at $(date +%T). Of nginx since it started:"
  compose exec -T web cat /sys/fs/cgroup/memory.events | paste -s -d ' ' -
  peak=$(compose exec -T web cat /sys/fs/cgroup/memory.peak)
  echo "The most memory it had since then: $((peak / 1048576)) MB"
  docker inspect --format '{{.Name}}: started {{.State.StartedAt}}, restarted {{.RestartCount}} times' carservice-load-{web,api,db}-1
}

command=${1-}
case $command in
  up) up ;;
  day | long | ramp | flood) need_own_folder; press "$command" ;;
  down)
    need_own_folder
    if [[ -f $WORK/.env ]]; then compose --profile clients down --volumes --remove-orphans --timeout 5; fi
    rm -rf "$WORK"
    ;;
  sql) need_own_folder; shift; psql "$@" ;;
  *) sed -n '2,14s/^# //p' "$0" >&2; exit 2 ;;
esac
