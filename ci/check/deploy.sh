#!/usr/bin/env bash
# What deploy.sh says and what it refuses before and after the work itself. Only Compose reads the settings here. Everything else
# that it would start or ask does nothing, so this touches no container.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

home=$ANSWERS/deploys
release=$home/releases/r1-1
mkdir -p "$release" "$home/bin"
cp -R deploy/. "$release"
# Compose waits for the containers that it is told, or for all, and here there is no backup of the last hours and never will be.
cat >"$home/bin/docker" <<SCRIPT
#!/usr/bin/env bash
if [[ -e "$home/no-room" && " \$* " == *" run "* ]]; then
  echo "failed to create network: all predefined address pools have been fully subnetted, see the URL of Docker" >&2
  exit 1
fi
case " \$* " in
  *" config "* | *" run "*" alertmanager check "*) exec "$(type -P docker)" "\$@" ;;
  *State.Health.Status*) cat "$home/health" ;;
  *RestartCount*) cat "$home/states" ;;
  *" logs "*) echo "the plate CJ12ABC" ;;
  *" ps "*" --quiet "*) echo some-id ;;
esac
echo "docker \$*" >>"$home/started"
if [[ " \$* " == *" --wait "* && " \$* " != *" db api " && " \$* " != *" db " ]]; then
  echo "container carservice-backups-1 is unhealthy" >&2
  exit 1
fi
SCRIPT
printf '#!/bin/sh\n' >"$home/bin/curl"
chmod +x "$home/bin/docker" "$home/bin/curl"

export COMPOSE_PROJECT_NAME=$PROJECT-deploys
# The one container that is real leaves a network and a volume.
trap 'cd "$release" && RELEASE=r1-1 docker compose --env-file "$ANSWERS/server/.env" down --volumes >/dev/null 2>&1' EXIT
running='/carservice-web-1 running 0 2999-01-01T00:00:00Z'
echo healthy >"$home/health"
echo "$running" >"$home/states"

# deploys <setting>=<value>...: a server with these besides what every server needs. Of a name that is there twice the last counts.
deploys() {
  sed 's|^COPIES_ENDPOINT=.*|COPIES_ENDPOINT=https://files.example|' "$ANSWERS/server/.env" >"$home/.env"
  cp "$ANSWERS/server/api.env" "$home/api.env"
  rm -f "$home/started"
  local setting
  for setting in "$@"; do
    if [[ $setting == APP_* ]]; then echo "$setting" >>"$home/api.env"; else echo "$setting" >>"$home/.env"; fi
  done
  PATH=$home/bin:$PATH "$release/deploy.sh" r1-1 >"$home/says" 2>&1
}
no_copies=(BACKUP_PUBLIC_KEY= COPIES_ENDPOINT= COPIES_REGION= COPIES_BUCKET= COPIES_ACCESS_KEY= COPIES_SECRET_KEY=)
sentry=WEB_SENTRY_DSN=https://key@errors.example/1

# hints <what it has to say about the legal texts, or nothing> <setting>...
hints() {
  deploys "${@:2}" || fail "deploy.sh refuses ${*:2}: $(cat "$home/says")"
  local found
  found=$(grep '^The legal texts' "$home/says" | grep -o 'APP_LEGAL_[A-Z]*' | paste -s -d ' ' - || true)
  [[ $found == "$1" ]] || fail "with ${*:2} deploy.sh says about the legal texts: $(cat "$home/says")"
}
refuses() {
  if deploys "${@:2}" APP_LEGAL_APPROVED=2027-02-01; then fail "deploy.sh shows approved texts that name other companies, with ${*:2}"; fi
  grep -q "^The legal texts.*$1" "$home/says" || fail "deploy.sh does not say why it refuses ${*:2}: $(cat "$home/says")"
  if [[ -e $home/started ]] || ! grep -q 'before it changed anything' "$home/says"; then fail "deploy.sh looks at the legal texts too late: $(cat "$home/says")"; fi
}

hints '' 'APP_LEGAL_BACKUPS=Copii SRL, Germania'
grep -q '^r1-1 is running' "$home/says" || fail "deploy.sh does not get to its end, so this says nothing: $(cat "$home/says")"
hints APP_LEGAL_BACKUPS
# Quotes, as Compose reads them.
hints APP_LEGAL_BACKUPS 'APP_LEGAL_BACKUPS=""'
hints '' "${no_copies[@]}"
hints APP_LEGAL_BACKUPS "${no_copies[@]}" 'APP_LEGAL_BACKUPS=Copii SRL, Germania'
hints APP_LEGAL_ERRORREPORTS "${no_copies[@]}" "$sentry"
hints '' "${no_copies[@]}" "$sentry" 'APP_LEGAL_ERRORREPORTS=Sentry, Germania'
hints 'APP_LEGAL_BACKUPS APP_LEGAL_ERRORREPORTS' "$sentry"
ok "deploy.sh says when the legal texts name other companies for copies and error reports than the server uses"

refuses APP_LEGAL_BACKUPS
refuses APP_LEGAL_BACKUPS "${no_copies[@]}" 'APP_LEGAL_BACKUPS=Copii SRL, Germania'
refuses APP_LEGAL_ERRORREPORTS "${no_copies[@]}" "$sentry"
hints '' 'APP_LEGAL_BACKUPS=Copii SRL, Germania' "$sentry" 'APP_LEGAL_ERRORREPORTS=Sentry, Germania' APP_LEGAL_APPROVED=2027-02-01
ok "once the texts are approved it refuses that, before it changes anything"

# --- What it waits for, and what it only tells ---

named='APP_LEGAL_BACKUPS=Copii SRL, Germania'
stops_early() {
  if deploys "$named" "$2"; then fail "deploy.sh deploys with $2, and nobody would get an alert"; fi
  grep -qF "$1" "$home/says" || fail "deploy.sh does not say what is wrong with $2: $(cat "$home/says")"
  if grep -q ' up ' "$home/started" || ! grep -q 'before it changed anything' "$home/says"; then fail "deploy.sh finds out too late about $2: $(cat "$home/says")"; fi
  if grep -q geheim "$home/says"; then fail "deploy.sh shows the address of the heartbeat, which is a secret"; fi
}
stops_early 'missing port' ALERTS_SMTP_HOST=smtp.example
stops_early 'does not take ALERTS_HEARTBEAT_URL' ALERTS_HEARTBEAT_URL=beat.example/geheim
stops_early 'does not take ALERTS_HEARTBEAT_URL' 'ALERTS_HEARTBEAT_URL=https://beat .example/geheim'
touch "$home/no-room"
stops_early 'did not run. To see why' ALERTS_SERVER=nothing-wrong
if grep -q 'does not take' "$home/says"; then fail "deploy.sh blames the settings, and the check did not run: $(cat "$home/says")"; fi
rm "$home/no-room"
ok "deploy.sh stops before it changes anything if Alertmanager does not take its settings"

hints '' "$named"
grep -q ' up .*--remove-orphans' "$home/started" || fail "deploy.sh does not start the other containers, so this says nothing"
if grep 'does not keep running' "$home/says"; then fail "deploy.sh says that containers end, and none does"; fi
ok "a backup that is missing does not make a deploy fail"

# One that waits to start again, one that runs for a moment in between, and one that ended once long ago.
cat >"$home/states" <<STATES
$running
/carservice-prometheus-1 restarting 4 2999-01-01T00:00:00Z
/carservice-grafana-1 running 3 2999-01-01T00:00:00Z
/carservice-db-1 running 1 2026-01-01T00:00:00Z
STATES
hints '' "$named"
found=$(sed -n 's/ does not keep running.*//p' "$home/says" | paste -s -d ' ' -)
[[ $found == 'carservice-prometheus-1 carservice-grafana-1' ]] || fail "two containers end again and again, and deploy.sh names: $found"
echo "$running" >"$home/states"
echo starting >"$home/health"
if deploys "$named"; then fail "deploy.sh goes on with an API that is not healthy, because Compose says that all is well"; fi
if grep -q ' up .*--remove-orphans' "$home/started"; then fail "deploy.sh starts the new web app in front of an API that is not healthy"; fi
ok "deploy.sh names what does not keep running, and looks for itself whether the API is healthy"

if grep -q CJ12ABC "$home/says"; then fail "after a failure deploy.sh prints logs, and a workflow shows them to everybody"; fi
grep -q 'docker logs --tail 50 carservice-api-1' "$home/says" || fail "after a failure deploy.sh does not say where the logs are: $(cat "$home/says")"
ok "after a failure no line of a log is in what deploy.sh prints"
