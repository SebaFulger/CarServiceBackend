#!/usr/bin/env bash
# Starts the whole stack from nothing, checks what every release has to keep, and removes it again.
# It has a project and ports of its own, so it can run next to a stack that is in use.
set -euo pipefail

cd "$(dirname "$0")/.."
export WEB_PORT=29201 MAIL_PORT=29202 STORAGE_PORT=29203 GRAFANA_PORT=29204
project=carservice-check
attacker=$project-attacker
site=http://127.0.0.1:$WEB_PORT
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

expect_status() {
  local expected=$1 what=$2 status
  shift 2
  status=$(ask "$@") || fail "$what: no answer"
  [[ $status == "$expected" ]] || fail "$what: $status instead of $expected"
}

expect_header() {
  local what=$1 name=$2 expected=$3 found
  found=$(tr -d '\r' <"$answers/head" | grep -i "^$name:" || true)
  [[ $found == "$name: $expected" ]] || fail "$what: expected one '$name: $expected', got '$found'"
}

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

remove_stack
compose up --build --detach --wait --wait-timeout 300
ok "the stack starts from nothing"

expect_status 200 "sign in" "$site/api/v1/auth/login" \
  --header 'Content-Type: application/json' --data '{"email":"owner@nord.test","password":"cheie-dinamometrica"}'
token=$(sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p' "$answers/body")
expect_status 200 "vehicles" "$site/api/v1/vehicles" --header "Authorization: Bearer $token"
grep -q '"licensePlate":"CJ' "$answers/body" || fail "vehicles: no demo vehicle in the list"
ok "a demo account signs in and sees its vehicles"

expect_status 200 "the page" "$site/"
expect_security_headers "the page"
expect_header "the page" Cache-Control no-store
grep -q '<app-root' "$answers/body" || fail "the page: not the web app"
if grep -oE '__[A-Z_]+__' "$answers/body"; then fail "the page: a placeholder was not filled in"; fi
first=$(nonce)
[[ $(grep -c "$first" "$answers/body") -ge 1 ]] || fail "the page: does not have the nonce of its header"
script=$(grep -oE '[a-z]+-[A-Z0-9]{8}\.js' "$answers/body" | sed -n 1p)
expect_status 200 "a page inside the app" "$site/vehicles"
[[ $(nonce) != "$first" ]] || fail "the page: the nonce does not change"
ok "the page is complete, with a new nonce each time"

expect_status 200 "a script" "$site/$script"
expect_security_headers "a script"
expect_header "a script" Cache-Control "public, max-age=31536000, immutable"
expect_status 404 "a script of another release" "$site/main-00000000.js"
expect_status 200 "theme.js" "$site/theme.js"
expect_security_headers "theme.js"
expect_status 204 "the API" "$site/api/v1/auth/csrf"
expect_security_headers "the API"
expect_status 401 "the API without a token" "$site/api/v1/vehicles"
expect_security_headers "the API without a token"
head -c 70000 /dev/zero >"$answers/large"
expect_status 413 "a large body" "$site/api/v1/auth/login" --data-binary "@$answers/large"
expect_security_headers "a large body"
grep -q '"code":"PAYLOAD_TOO_LARGE"' "$answers/body" || fail "a large body: not the error form of the API"
maps=$(compose exec -T web find /srv/web -name '*.map')
[[ -z $maps ]] || fail "source maps are in the image"
ok "every kind of answer has each security header once"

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

# Each connection sends a complete head and then one byte of its body every three seconds. On its own, the API
# stops answering anyone: it has 200 threads. The attacker is a container, so it has another address than this script.
docker run --detach --rm --name "$attacker" --network "${project}_front" --memory 256m --entrypoint sh "$project-web" -c '
  for _ in $(seq 200); do
    { printf "POST /api/v1/auth/login HTTP/1.1\r\nHost: web\r\nContent-Type: application/json\r\nContent-Length: 60000\r\n\r\n{"
      for _ in $(seq 10); do sleep 3; printf x; done; } | nc web 8080 >/dev/null &
  done
  wait' >/dev/null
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
