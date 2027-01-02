#!/usr/bin/env bash
# Starts the whole stack from nothing, checks what every release has to keep, and removes it again.
# It has a project and ports of its own, so it can run next to a stack that is in use. Each file in ci/check/ looks at
# one subject.
#   check.sh         everything
#   check.sh stack   without the months in two shops, which take twelve minutes
#   check.sh week    only those
set -euo pipefail

part=${1:-everything}
if [[ ! $part =~ ^(everything|stack|week)$ ]]; then
  echo "Usage: check.sh [stack | week]" >&2
  exit 2
fi

cd "$(dirname "$0")/.."
export PROJECT=carservice-check SITE=http://127.0.0.1:29201
DEPLOY_USER=$(id -u):$(id -g)
export DEPLOY_USER
export WEB_PORT=29201 MAIL_PORT=29202 STORAGE_PORT=29203 GRAFANA_PORT=29204 HTTPS_PORT=29205

# Goes on the images.
VERSION=$(ci/version.sh <CHANGELOG.md)
export VERSION

for project in "$PROJECT" "$PROJECT-server"; do
  if [[ -n $(docker ps --all --quiet --filter "label=com.docker.compose.project=$project") ]]; then
    echo "Another check is running. If it was killed: docker compose --project-name $project down --volumes" >&2
    exit 1
  fi
done

if [[ ! -x "../car-service-frontend l/node_modules/.bin/playwright" ]]; then
  echo "The browser tests need npm ci in the web app, and once: npx playwright install chromium, on Linux webkit too" >&2
  exit 1
fi

ANSWERS=$(mktemp -d "${TMPDIR:-/tmp}/carservice-check.XXXXXX")
export ANSWERS
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

remove_stack() {
  compose --file "../car-service-frontend l/e2e/week/compose.yaml" --profile attack --profile scanner down --volumes --remove-orphans --timeout 5 >/dev/null 2>&1
  server down --volumes --remove-orphans --timeout 5 >/dev/null 2>&1
}

clean_up() {
  local status=$?
  if [[ $status -ne 0 ]]; then
    compose ps --all || true
    compose logs --no-color --tail 40 || true
    server ps --all || true
    server logs --no-color --tail 40 || true
  fi
  remove_stack || true
  rm -rf "$ANSWERS"
  exit "$status"
}
trap clean_up EXIT

# Nobody checks it: whoever agrees to SMS here has nothing due. server.sh and logs.sh look for places where it must not be.
SMS_TOKEN=marker$(openssl rand -hex 16)
export SMS_TOKEN
COPIES_KEY=$(openssl rand -hex 16)
export COPIES_KEY
# The folders of a server, with every setting that a deploy asks for filled in. The proxy with HTTPS is started from them,
# and so is a second stack, with the API, the database and the backups of a server.
server=$ANSWERS/server
mkdir -p "$server/releases/r1-1" "$server/db" "$server/backups" "$server/outgoing/send" "$server/metrics/backups" "$server/metrics/copies"
cp -R deploy/. "$server/releases/r1-1"
sed 's/^\( *for: \).*/\115s/' deploy/alerts.yml >"$server/releases/r1-1/alerts.yml"
cp deploy/db/create-role.sh "$server/db"
sed -e 's/^SITE_DOMAIN=.*/SITE_DOMAIN=carservice.test/' -e 's|^WEB_FILES_ORIGIN=.*|WEB_FILES_ORIGIN=https://files.example|' \
  -e 's/^WEB_APP_ID=.*/WEB_APP_ID=ro.carservice.app.staging/' -e 's/^WEB_APPLE_TEAM=.*/WEB_APPLE_TEAM=TEAM123456/' \
  -e 's/^WEB_ANDROID_CERTIFICATE=.*/WEB_ANDROID_CERTIFICATE=AB:CD:EF/' \
  -e 's|^COPIES_ENDPOINT=.*|COPIES_ENDPOINT=http://elsewhere:7070|' -e 's/^COPIES_REGION=.*/COPIES_REGION=us-east-1/' \
  -e 's/^COPIES_BUCKET=.*/COPIES_BUCKET=copies/' -e "s/^COPIES_SECRET_KEY=.*/COPIES_SECRET_KEY=$COPIES_KEY/" \
  -e 's/^SENTRY_ENVIRONMENT=.*/SENTRY_ENVIRONMENT=check/' \
  -e 's/^ALERTS_TO=.*/ALERTS_TO=alerts@carservice.test/' -e 's/^ALERTS_FROM=.*/ALERTS_FROM=alerts@carservice.test/' \
  -e 's/^ALERTS_SMTP_HOST=.*/ALERTS_SMTP_HOST=mail:587/' \
  -e 's|^ALERTS_HEARTBEAT_URL=.*|ALERTS_HEARTBEAT_URL=http://web:8080/heartbeat|' \
  -e '/_DSN=$/!s/=$/=x/' deploy/.env.example >"$server/.env"
sed -e 's/^APP_MAIL_FROM=.*/APP_MAIL_FROM=no-reply@carservice.test/' -e 's/^APP_MAIL_SUPPORT=.*/APP_MAIL_SUPPORT=help@carservice.test/' \
  -e 's/^#APP_SMS_PROVIDER=.*/APP_SMS_PROVIDER=smsapi/' -e "s/^#APP_SMS_TOKEN=.*/APP_SMS_TOKEN=$SMS_TOKEN/" \
  -e 's/^#APP_SMS_SENDER=.*/APP_SMS_SENDER=CarService/' -e 's/^#APP_MESSAGES_FROM=.*/APP_MESSAGES_FROM=messages@carservice.test/' \
  -e 's/^#APP_MESSAGES_FROMHOUR=.*/APP_MESSAGES_FROMHOUR=0/' -e 's/^#APP_MESSAGES_TOHOUR=.*/APP_MESSAGES_TOHOUR=24/' \
  -e 's/^SPRING_MAIL_HOST=.*/SPRING_MAIL_HOST=mail/' -e 's/^#APP_CLIENTS_MINIMUM=.*/APP_CLIENTS_MINIMUM=2.0.0/' \
  -e '/_SECRET=$/!s/=$/=x/' -e "s|_SECRET=\$|&$(openssl rand -base64 32)|" deploy/api.env.example >"$server/api.env"
mkdir "$ANSWERS/bin"
# macOS has no flock, and nobody else deploys here.
if ! command -v flock >/dev/null; then ln -s "$(type -P true)" "$ANSWERS/bin/flock"; fi
# Every pause of backups.sh and copies.sh takes a second here, and the server that look-at-backups.sh asks is this machine.
cat >"$ANSWERS/sleep" <<'SCRIPT'
#!/bin/sh
exec /bin/sleep 1
SCRIPT
cat >"$ANSWERS/bin/ssh" <<'SCRIPT'
#!/usr/bin/env bash
exec bash -c "${!#}"
SCRIPT
# The clock of the container that makes backups, as many seconds ahead as this file says. Like the one it stands for, so that
# nobody has to wait for 05:00.
cat >"$ANSWERS/date" <<'SCRIPT'
#!/bin/sh
if [ "$*" = +%s ]; then echo $(($(/bin/date +%s) + $(cat /ahead))); else exec /bin/date "$@"; fi
SCRIPT
echo 0 >"$ANSWERS/ahead"
chmod +x "$ANSWERS/sleep" "$ANSWERS/date" "$ANSWERS/bin/ssh"
export PATH=$ANSWERS/bin:$PATH

compose config --quiet || fail "the compose files do not load with the settings of deploy/.env.example"
remove_stack
compose build
server build backups
if [[ $part != week ]]; then
  compose up --detach --wait --wait-timeout 300
  ok "the stack starts from nothing"
  # A certificate for the mail server of the second stack, and a list of authorities for Java that knows only this one.
  openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=mail -addext subjectAltName=DNS:mail \
    -keyout "$server/mail.key" -out "$server/mail.pem" 2>/dev/null
  # And one for the site, which ends soon.
  openssl req -x509 -newkey rsa:2048 -nodes -days 5 -subj /CN=carservice.test -addext subjectAltName=DNS:carservice.test \
    -keyout "$server/site.key" -out "$server/site.pem" 2>/dev/null
  # The users in the containers read both.
  chmod 644 "$server/mail.key" "$server/site.key"
  docker run --rm --network none --user "$(id -u)" --volume "$server:/server" --entrypoint keytool "$PROJECT-api" \
    -importcert -noprompt -alias mail -file /server/mail.pem -storetype JKS -keystore /server/cacerts -storepass changeit 2>/dev/null
  ci/check/elsewhere.sh
  server up --detach --wait --wait-timeout 300
  ok "the API starts with the settings of a server"

  ci/check/server.sh
  ci/check/deploy.sh
  ci/check/copies.sh
  ci/check/backups.sh
  ci/check/alerts.sh
  ci/check/admins.sh
  ci/check/app.sh
  ci/check/mail.sh
  ci/check/uploads.sh
  ci/check/apps.sh
  ci/check/limits.sh
  ci/check/https.sh
  ci/check/logs.sh
  ci/check/scanner.sh
  ci/check/browser.sh
fi
if [[ $part != stack ]]; then ci/check/week.sh; fi
