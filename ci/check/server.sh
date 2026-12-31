#!/usr/bin/env bash
# The compose file of a server, most of which does not run here, and what the containers may do.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

server=$ANSWERS/server
RELEASE=r1-1 docker compose --env-file "$server/.env" --file "$server/releases/r1-1/compose.yaml" config >"$server/config.yaml" \
  || fail "the compose file for servers does not load"

# At this depth, a line belongs to a service.
expect_on_server() {
  [[ $(grep -cx -- "$2" "$server/config.yaml") == "$1" ]] || fail "on a server, a service has lost:$2"
}
expect_on_server 3 '    read_only: true'
expect_on_server 3 '      - ALL'
expect_on_server 3 '      - no-new-privileges:true'
expect_on_server 1 '      SERVER_FORWARDHEADERSSTRATEGY: native'
expect_on_server 1 '      - log_error_verbosity=terse'
expect_on_server 1 '      - log_min_error_statement=panic'
expect_on_server 1 '      APP_SITE_URL: https://carservice.test'
if grep -q APP_SESSION_SECURECOOKIES "$server/config.yaml"; then fail "on a server, a setting decides whether cookies need HTTPS"; fi
if grep -q APP_MAIL_SECURE "$server/config.yaml"; then fail "on a server, a setting decides whether emails need TLS"; fi
# Everything a server opens. Only nginx is open to the internet.
ports=$(awk '$1 == "host_ip:" { ip = $2 } $1 == "target:" { target = $2 } $1 == "published:" { gsub(/"/, ""); print ip ":" $2 ":" target; ip = "" }' \
  "$server/config.yaml" | sort | paste -s -d ' ' -)
[[ $ports == "0.0.0.0:443:8443 0.0.0.0:80:8080 127.0.0.1:8430:3000" ]] || fail "a server opens other ports: $ports"
ok "the compose file for servers loads and has its protections"

# Whoever has the token of the SMS provider can send at our cost.
for container in $(docker ps --all --quiet --filter "label=com.docker.compose.project=$PROJECT-server") $(compose ps --all --quiet); do
  if grep -q "$SMS_TOKEN" <<<"$(docker inspect "$container")"; then holders+=$(docker inspect "$container" --format '{{.Name}} '); fi
done
[[ ${holders-} == "/$PROJECT-server-api-1 " ]] || fail "the token of the SMS provider is known to: ${holders:-nobody, not even the API}"
ok "only the API has the token of the SMS provider"

expect_restrictions() {
  local service=$1 user=$2 found
  found=$(compose ps --quiet "$service" | xargs docker inspect \
    --format '{{.Config.User}} {{.HostConfig.ReadonlyRootfs}} {{.HostConfig.CapDrop}} {{.HostConfig.SecurityOpt}}')
  [[ $found == "$user true [ALL] [no-new-privileges:true]" ]] || fail "$service lost a restriction: $found"
}
expect_restrictions web nginx
expect_restrictions https nginx
expect_restrictions api 10001
ok "nginx and the API run without rights, with a read-only file system"
