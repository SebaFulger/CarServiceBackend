#!/usr/bin/env bash
# Starts the whole stack from nothing, checks what every release has to keep, and removes it again.
# It has a project and ports of its own, so it can run next to a stack that is in use.
set -euo pipefail

cd "$(dirname "$0")/.."
export WEB_PORT=29201 MAIL_PORT=29202 STORAGE_PORT=29203 GRAFANA_PORT=29204
project=carservice-check
attacker=$project-attacker
site=http://127.0.0.1:$WEB_PORT

if [[ -n $(docker ps --all --quiet --filter "label=com.docker.compose.project=$project") ]]; then
  echo "Another check is running. If it was killed: docker compose --project-name $project down --volumes" >&2
  exit 1
fi

answers=$(mktemp -d)
compose() { docker compose --project-name "$project" --env-file /dev/null "$@"; }
ok() { echo "ok      $1"; }
fail() { echo "FAILED  $1" >&2; exit 1; }

remove_stack() {
  docker rm --force "$attacker" >/dev/null 2>&1 || true
  compose down --volumes --remove-orphans --timeout 5 >/dev/null 2>&1
}

clean_up() {
  local status=$?
  if [[ $status -ne 0 ]]; then
    compose ps --all || true
    compose logs --no-color --tail 40 || true
  fi
  remove_stack || true
  rm -rf "$answers"
  exit "$status"
}
trap clean_up EXIT

# Leaves the headers in $answers/head, the body in $answers/body, and prints the status.
ask() { curl --silent --max-time 10 --path-as-is --dump-header "$answers/head" --output "$answers/body" --write-out '%{http_code}' "$@"; }
send() { ask --header 'Content-Type: application/json' "$@"; }

expect_status() {
  local expected=$1 what=$2 status
  shift 2
  status=$("$@") || fail "$what: no answer"
  [[ $status == "$expected" ]] || fail "$what: $status instead of $expected"
}

expect_header() {
  local what=$1 name=$2 expected=$3 found
  found=$(tr -d '\r' <"$answers/head" | grep -i "^$name:" || true)
  [[ $found == "$name: $expected" ]] || fail "$what: expected one '$name: $expected', got '$found'"
}

expect_code() { grep -q "\"code\":\"$2\"" "$answers/body" || fail "$1: not the error body with $2"; }

nonce() { sed -n "s/.*'nonce-\([0-9a-f]*\)'.*/\1/p" "$answers/head"; }

expect_security_headers() {
  local what=$1
  expect_header "$what" Content-Security-Policy "default-src 'none'; script-src 'self'; style-src 'self' 'nonce-$(nonce)'; img-src 'self'; font-src 'self'; connect-src 'self'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'"
  expect_header "$what" X-Content-Type-Options nosniff
  expect_header "$what" Referrer-Policy same-origin
  expect_header "$what" Permissions-Policy "camera=(), microphone=(), geolocation=()"
  expect_header "$what" Cross-Origin-Opener-Policy same-origin
  [[ $(grep -ci '^Cache-Control:' "$answers/head") == 1 ]] || fail "$what: not exactly one Cache-Control"
  if grep -qiE '^(Strict-Transport-Security|X-Frame-Options|X-XSS-Protection|Server: nginx/)' "$answers/head"; then
    fail "$what: a header that should not be there"
  fi
}

# --- The start ---

remove_stack
compose up --build --detach --wait --wait-timeout 300
ok "the stack starts from nothing"

# --- What only servers use, so nothing above has loaded it ---

docker run --rm --network none --env SITE_SCHEME=https --env SITE_DOMAIN=carservice.example --env ACME_EMAIL=admin@carservice.example \
  --env WEB_SENTRY_DSN=https://key@errors.example/1 "$project-web" nginx -t >"$answers/nginx" 2>&1 \
  || { cat "$answers/nginx"; fail "nginx refuses its HTTPS configuration"; }

# The folders of a server, with every empty setting of the example filled in.
server=$answers/server
mkdir -p "$server/releases/r1-1"
cp -R deploy/. "$server/releases/r1-1"
sed 's/=$/=x/' deploy/.env.example >"$server/.env"
cp deploy/api.env.example "$server/api.env"
RELEASE=r1-1 docker compose --env-file "$server/.env" --file "$server/releases/r1-1/compose.yaml" config >"$answers/server.yaml" \
  || fail "the compose file for servers does not load"
ok "the configuration for servers loads"

# --- What the containers may do ---

expect_restrictions() {
  local service=$1 user=$2 found
  found=$(compose ps --quiet "$service" | xargs docker inspect \
    --format '{{.Config.User}} {{.HostConfig.ReadonlyRootfs}} {{.HostConfig.CapDrop}} {{.HostConfig.SecurityOpt}}')
  [[ $found == "$user true [ALL] [no-new-privileges:true]" ]] || fail "$service lost a restriction: $found"
}
expect_restrictions web nginx
expect_restrictions api 10001
# The stack of a server does not run here, so this reads its rules. At this depth, a line belongs to a service.
expect_on_server() {
  [[ $(grep -cx -- "$2" "$answers/server.yaml") == "$1" ]] || fail "on a server, a service has lost:$2"
}
expect_on_server 2 '    read_only: true'
expect_on_server 2 '      - ALL'
expect_on_server 2 '      - no-new-privileges:true'
expect_on_server 1 '      SERVER_FORWARDHEADERSSTRATEGY: native'
expect_on_server 1 '      - log_error_verbosity=terse'
expect_on_server 1 '      - log_min_error_statement=panic'
ok "web and api run without rights, with a read-only file system"

# --- A person at work. What they type may not turn up in a log, see the end ---

expect_status 200 "sign in" send "$site/api/v1/auth/login" --data '{"email":"owner@nord.test","password":"cheie-dinamometrica"}'
token=$(sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p' "$answers/body")
signed_in=(--header "Authorization: Bearer $token")
expect_status 200 "vehicles" ask "$site/api/v1/vehicles" "${signed_in[@]}"
grep -q '"licensePlate":"CJ' "$answers/body" || fail "vehicles: no demo vehicle in the list"
ok "a demo account signs in and sees its vehicles"

private=(SB77QAX WMARK7700TEST4242 Zefirelu 0799123987 marker@leak.test Zmarkterm cheie-dinamometrica "$token")
vehicle='{"licensePlate":"SB77QAX","vin":"WMARK7700TEST4242","brand":"Dacia","model":"Logan","customerName":"Zefirelu","customerPhone":"0799123987"}'
colleague='{"fullName":"Zefirelu","email":"marker@leak.test","role":"MECHANIC","password":"o-parola-lunga-7391"}'
expect_status 201 "a new vehicle" send "$site/api/v1/vehicles" "${signed_in[@]}" --data "$vehicle"
expect_status 409 "the same vehicle again" send "$site/api/v1/vehicles" "${signed_in[@]}" --data "$vehicle"
expect_status 201 "a new colleague" send "$site/api/v1/users" "${signed_in[@]}" --data "$colleague"
expect_status 409 "the same colleague again" send "$site/api/v1/users" "${signed_in[@]}" --data "$colleague"
expect_status 200 "a search" ask "$site/api/v1/vehicles?q=Zmarkterm" "${signed_in[@]}"
# An error that the API does not expect. PostgreSQL would describe it with the whole row.
if compose exec -T db psql --username postgres carservice --command "UPDATE vehicles SET year = 1 WHERE license_plate = 'SB77QAX'" >/dev/null 2>&1; then
  fail "the database accepts a vehicle from the year 1"
fi

# --- The page and the headers ---

expect_status 200 "the page" ask "$site/"
expect_security_headers "the page"
expect_header "the page" Cache-Control no-store
grep -q '<app-root' "$answers/body" || fail "the page: not the web app"
if grep -oE '__[A-Z_]+__' "$answers/body"; then fail "the page: a placeholder was not filled in"; fi
first=$(nonce)
[[ $(grep -c "$first" "$answers/body") -ge 1 ]] || fail "the page: does not have the nonce of its header"
script=$(grep -oE '[a-z]+-[A-Z0-9]{8}\.js' "$answers/body" | sed -n 1p)
expect_status 200 "a page inside the app" ask "$site/vehicles"
[[ $(nonce) != "$first" ]] || fail "the page: the nonce does not change"
maps=$(compose exec -T web find /srv/web -name '*.map')
[[ -z $maps ]] || fail "source maps are in the image"
ok "the page is complete, with a new nonce each time"

head -c 70000 /dev/zero >"$answers/large"
expect_status 200 "a script" ask "$site/$script"
expect_security_headers "a script"
expect_header "a script" Cache-Control "public, max-age=31536000, immutable"
expect_status 404 "a script of another release" ask "$site/main-00000000.js"
expect_security_headers "a script of another release"
expect_status 200 "a part beyond the end of a file" ask "$site/theme.js" --range 9999999-
expect_security_headers "a part beyond the end of a file"
expect_status 413 "a large body for the web app" ask "$site/" --data-binary "@$answers/large"
expect_security_headers "a large body for the web app"
expect_status 413 "a large body for the API" ask "$site/api/v1/auth/login" --data-binary "@$answers/large"
expect_security_headers "a large body for the API"
expect_code "a large body for the API" PAYLOAD_TOO_LARGE
expect_status 204 "the API" ask "$site/api/v1/auth/csrf"
expect_security_headers "the API"
expect_status 401 "the API without a token" ask "$site/api/v1/vehicles"
expect_security_headers "the API without a token"
ok "every kind of answer has each security header once"

# --- Ways in ---

for path in /actuator /actuator/health/readiness /actuator/prometheus /api/../actuator/prometheus \
  /api/%2e%2e/actuator/prometheus /api/v1/..%2f..%2factuator/prometheus /api/actuator/prometheus; do
  status=$(ask "$site$path") || fail "$path: no answer"
  if grep -qE 'jvm_|"status":"UP"' "$answers/body"; then fail "$path leads to the metrics"; fi
  [[ $status == 40[0-4] ]] || grep -q '<app-root' "$answers/body" || fail "$path: $status, and not from the web app"
done
services=$(compose ps --services)
for service in $services; do
  container=$(compose ps --quiet "$service")
  published=$(docker inspect --format '{{range .NetworkSettings.Ports}}{{range .}}{{.HostIp}}:{{.HostPort}} {{end}}{{end}}' "$container")
  case $service in api | db) [[ -z $published ]] || fail "$service can be reached at $published" ;; esac
  for address in $published; do
    [[ $address == 127.0.0.1:* ]] || fail "$service is open to the network at $address"
    if [[ $service != web ]] && ask "http://$address/api/v1/auth/csrf" >/dev/null && grep -qi 'XSRF-TOKEN' "$answers/head"; then
      fail "$service at $address leads to the API"
    fi
  done
done
ok "only the web port leads to the API, and nothing leads to its metrics"

# --- Slow connections ---

# 200 connections send a complete head and then one byte of the body every three seconds. On its own, the API stops
# answering anyone: it has 200 threads. One more never finishes its head. The attacker is a container, so it has
# another address than this script.
docker run --detach --rm --name "$attacker" --network "${project}_front" --memory 256m --entrypoint sh "$project-web" -c '
  for n in $(seq 200); do
    { printf "POST /api/v1/auth/login HTTP/1.1\r\nHost: web\r\nContent-Type: application/json\r\nContent-Length: 60000\r\n\r\n{"
      for _ in $(seq 10); do sleep 3; printf x; done; } | nc web 8080 >/tmp/answer.$n &
  done
  start=$(date +%s)
  { printf "GET / HTTP/1.1\r\nHost: web\r\n"; for _ in $(seq 40); do sleep 1; printf "X-Slow: 1\r\n"; done; } | nc web 8080 >/dev/null
  echo $(($(date +%s) - start)) >/tmp/head-closed-after
  wait' >/dev/null
private+=("$(docker inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$attacker")")
sleep 5
open=$(docker exec "$attacker" sh -c 'grep -c ":1F90 01 " /proc/net/tcp' || true)
# 50 is what nginx lets one address have. With fewer there was no attack.
[[ $open -ge 50 ]] || fail "only $open slow connections are open"
slowest=0
for _ in $(seq 10); do
  time=$(curl --silent --max-time 10 --output /dev/null --write-out '%{http_code} %{time_total}' "$site/api/v1/auth/csrf") || true
  [[ $time == 204\ * ]] || fail "during the slow connections: $time"
  slowest=$(printf '%s\n%s\n' "$slowest" "${time#* }" | sort -g | tail -n 1)
  sleep 1
done
awk -v slowest="$slowest" 'BEGIN { exit slowest >= 1 }' || fail "during the slow connections: one answer took $slowest s"
ok "slow connections do not slow down others: $open open, slowest answer $slowest s"

# nginx gives a head 10 seconds. By now 15 have passed, and a slow machine gets a few more.
for _ in $(seq 8); do
  closed=$(docker exec "$attacker" cat /tmp/head-closed-after 2>/dev/null) && break
  sleep 1
done
[[ -n $closed ]] || fail "an unfinished head is still open"
ok "an unfinished head is closed after $closed s"

# --- Limits per address ---

refused=$(docker exec "$attacker" sh -c 'grep -l "^HTTP/1.1 429" /tmp/answer.*' || true)
[[ $(grep -c . <<<"$refused") -ge 100 ]] || fail "one address may have more than 50 requests at the same time"
docker exec "$attacker" cat "$(sed -n 1p <<<"$refused")" >"$answers/head"
cp "$answers/head" "$answers/body"
expect_security_headers "too many requests at the same time"
expect_code "too many requests at the same time" RATE_LIMITED
docker rm --force "$attacker" >/dev/null

# The API allows 20 sign-ins a minute for one address, and it has to be the address that nginx saw.
for n in $(seq 40); do
  status=$(send "$site/api/v1/auth/login" --header "X-Forwarded-For: 203.0.113.$n" --data "{\"email\":\"nobody$n@nord.test\",\"password\":\"wrong\"}")
  if [[ $status == 429 ]]; then break; fi
done
[[ $status == 429 ]] || fail "a forged address gets around the limit for sign-ins"
expect_code "too many sign-ins" RATE_LIMITED

# From here on the container of nginx is the client, so these requests have another address again.
from_web=(compose exec -T web curl --silent --max-time 30 --output /dev/null --write-out '%{http_code}\n')
status=$("${from_web[@]}" http://web:8080/api/v1/auth/login \
  --header 'Content-Type: application/json' --data '{"email":"owner@sud.test","password":"cheie-dinamometrica"}')
[[ $status == 200 ]] || fail "after one address used up its sign-ins, another gets $status"

# nginx allows 50 a second and a burst of 200. The API itself would allow 600 in a minute.
refused=$("${from_web[@]}" --parallel --parallel-max 20 'http://web:8080/api/v1/auth/csrf?[1-450]' | grep -c 429 || true)
[[ $refused -ge 1 ]] || fail "one address may send 450 requests in a moment"
ok "the limits hold for one address, also a forged one, and leave others alone"

# --- The API is gone ---

compose stop --timeout 5 api >/dev/null 2>&1
status=$(ask "$site/api/v1/auth/csrf") || fail "without the API: no answer"
[[ $status == 50[24] ]] || fail "without the API: $status instead of 502 or 504"
expect_security_headers "without the API"
ok "nginx answers for a missing API, with the same headers"

# --- The logs of all this ---

compose logs --no-color >"$answers/logs" 2>&1
grep -q '"path":"/api/v1/vehicles"' "$answers/logs" || fail "the logs do not show the requests of this check"
for value in "${private[@]}"; do
  if grep -iF -- "$value" "$answers/logs" | sed -n 1p | cut -c1-300 | grep .; then fail "a log contains $value"; fi
done
ok "no log contains a name, plate, email, phone, search, password, token or full address"
