#!/usr/bin/env bash
# Starts the whole stack from nothing, checks what every release has to keep, and removes it again.
# It has a project and ports of its own, so it can run next to a stack that is in use. Each file in ci/check/ looks at
# one subject.
set -euo pipefail

cd "$(dirname "$0")/.."
export PROJECT=carservice-check SITE=http://127.0.0.1:29201
export WEB_PORT=29201 MAIL_PORT=29202 STORAGE_PORT=29203 GRAFANA_PORT=29204 HTTPS_PORT=29205

if [[ -n $(docker ps --all --quiet --filter "label=com.docker.compose.project=$PROJECT") ]]; then
  echo "Another check is running. If it was killed: docker compose --project-name $PROJECT down --volumes" >&2
  exit 1
fi

ANSWERS=$(mktemp -d)
export ANSWERS
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

remove_stack() { compose --profile attack down --volumes --remove-orphans --timeout 5 >/dev/null 2>&1; }

clean_up() {
  local status=$?
  if [[ $status -ne 0 ]]; then
    compose ps --all || true
    compose logs --no-color --tail 40 || true
  fi
  remove_stack || true
  rm -rf "$ANSWERS"
  exit "$status"
}
trap clean_up EXIT

# The folders of a server, with every empty setting of the example filled in. The proxy with HTTPS is started from them.
server=$ANSWERS/server
mkdir -p "$server/releases/r1-1"
cp -R deploy/. "$server/releases/r1-1"
sed -e 's/^SITE_DOMAIN=.*/SITE_DOMAIN=carservice.test/' -e 's/=$/=x/' deploy/.env.example >"$server/.env"
cp deploy/api.env.example "$server/api.env"

compose config --quiet || fail "the compose files do not load with the settings of deploy/.env.example"
remove_stack
compose build
compose up --detach --wait --wait-timeout 300
ok "the stack starts from nothing"

ci/check/server.sh
ci/check/app.sh
ci/check/limits.sh
ci/check/https.sh
ci/check/logs.sh
