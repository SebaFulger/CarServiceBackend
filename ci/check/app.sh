#!/usr/bin/env bash
# What a person gets from the web app, the headers of every kind of answer, and which ways lead in.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

# --- A person at work ---

expect_status 200 "sign in" send "$SITE/api/v1/auth/login" --data '{"email":"owner@nord.test","password":"cheie-dinamometrica"}'
token=$(sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p' "$ANSWERS/body")
signed_in=(--header "Authorization: Bearer $token")
expect_status 200 "vehicles" ask "$SITE/api/v1/vehicles" "${signed_in[@]}"
grep -q '"licensePlate":"CJ' "$ANSWERS/body" || fail "vehicles: no demo vehicle in the list"
ok "a demo account signs in and sees its vehicles"

# logs.sh looks for all of this in the logs.
printf '%s\n' SB77QAX WMARK7700TEST4242 Zefirelu 0799123987 marker-customer@leak.test Zmarkterm cheie-dinamometrica "$token" "$SMS_TOKEN" >"$ANSWERS/private"
customer='{"name":"Zefirelu","phone":"0799123987","email":"marker-customer@leak.test"}'
expect_status 201 "a new customer" send "$SITE/api/v1/customers" "${signed_in[@]}" --data "$customer"
customer=$(sed -n 's/^{"id":"\([^"]*\)".*/\1/p' "$ANSWERS/body")
vehicle='{"licensePlate":"SB77QAX","vin":"WMARK7700TEST4242","brand":"Dacia","model":"Logan","customerId":"'$customer'"}'
expect_status 201 "a new vehicle" send "$SITE/api/v1/vehicles" "${signed_in[@]}" --data "$vehicle"
expect_status 409 "the same vehicle again" send "$SITE/api/v1/vehicles" "${signed_in[@]}" --data "$vehicle"
expect_status 200 "a search" ask "$SITE/api/v1/vehicles?q=Zmarkterm" "${signed_in[@]}"
# An error that the API does not expect. PostgreSQL would describe it with the whole row.
if compose exec -T db psql --username postgres carservice --command "UPDATE vehicles SET year = 1 WHERE license_plate = 'SB77QAX'" >/dev/null 2>&1; then
  fail "the database accepts a vehicle from the year 1"
fi

# --- The page and the headers ---

plain_answer() {
  expect_security_headers "$1"
  if grep -qi '^Strict-Transport-Security' "$ANSWERS/head"; then fail "$1: asks for HTTPS on a site without it"; fi
}
expect_status 200 "the page" ask "$SITE/"
plain_answer "the page"
expect_header "the page" Cache-Control no-store
grep -q '<app-root' "$ANSWERS/body" || fail "the page: not the web app"
if grep -oE '__[A-Z_]+__' "$ANSWERS/body"; then fail "the page: a placeholder was not filled in"; fi
first=$(nonce)
[[ $(grep -c "$first" "$ANSWERS/body") -ge 1 ]] || fail "the page: does not have the nonce of its header"
script=$(grep -oE '[a-z]+-[A-Z0-9]{8}\.js' "$ANSWERS/body" | sed -n 1p)
expect_status 200 "a page inside the app" ask "$SITE/vehicles"
[[ $(nonce) != "$first" ]] || fail "the page: the nonce does not change"
# The pages of customers, who have no account. Whatever follows the # of their links never gets here.
for page in /s /m; do
  expect_status 200 "$page" ask "$SITE$page"
  plain_answer "$page"
  expect_header "$page" Cache-Control no-store
done
expect_status 404 "a link that stops messages, made up" send "$SITE/api/v1/messages/link/lookup" --data '{"token":"AAAAAAAAAAAAAAAAAAAAAA"}'
expect_code "a link that stops messages, made up" LINK_NOT_VALID
maps=$(compose exec -T web find /srv/web -name '*.map')
[[ -z $maps ]] || fail "source maps are in the image"
ok "the page is complete, with a new nonce each time"

head -c 70000 /dev/zero >"$ANSWERS/large"
expect_status 200 "a script" ask "$SITE/$script"
plain_answer "a script"
expect_header "a script" Cache-Control "public, max-age=31536000, immutable"
expect_status 404 "a script of another release" ask "$SITE/main-00000000.js"
plain_answer "a script of another release"
expect_status 404 "the page under its file name" ask "$SITE/index.html"
plain_answer "the page under its file name"
expect_status 405 "data for the page" ask "$SITE/" --data x
plain_answer "data for the page"
expect_status 200 "a part beyond the end of a file" ask "$SITE/theme.js" --range 9999999-
plain_answer "a part beyond the end of a file"
expect_status 413 "a large body for the web app" ask "$SITE/" --data-binary "@$ANSWERS/large"
plain_answer "a large body for the web app"
expect_status 413 "a large body for the API" ask "$SITE/api/v1/auth/login" --data-binary "@$ANSWERS/large"
plain_answer "a large body for the API"
expect_code "a large body for the API" PAYLOAD_TOO_LARGE
expect_status 204 "the API" ask "$SITE/api/v1/auth/csrf"
plain_answer "the API"
expect_status 401 "the API without a token" ask "$SITE/api/v1/vehicles"
plain_answer "the API without a token"
ok "every kind of answer has each security header once"

# --- Ways in ---

for path in /actuator /actuator/health/readiness /actuator/prometheus /api/../actuator/prometheus \
  /api/%2e%2e/actuator/prometheus /api/v1/..%2f..%2factuator/prometheus /api/actuator/prometheus; do
  status=$(ask "$SITE$path") || fail "$path: no answer"
  if grep -qE 'jvm_|"status":"UP"' "$ANSWERS/body"; then fail "$path leads to the metrics"; fi
  [[ $status == 40[0-4] ]] || grep -q '<app-root' "$ANSWERS/body" || fail "$path: $status, and not from the web app"
done
services=$(compose ps --services)
for service in $services; do
  container=$(compose ps --quiet "$service")
  published=$(docker inspect --format '{{range .NetworkSettings.Ports}}{{range .}}{{.HostIp}}:{{.HostPort}} {{end}}{{end}}' "$container")
  case $service in api | db) [[ -z $published ]] || fail "$service can be reached at $published" ;; esac
  for address in $published; do
    [[ $address == 127.0.0.1:* ]] || fail "$service is open to the network at $address"
    if [[ $service != web ]] && ask "http://$address/api/v1/auth/csrf" >/dev/null && grep -qi 'XSRF-TOKEN' "$ANSWERS/head"; then
      fail "$service at $address leads to the API"
    fi
  done
done
ok "only the web port leads to the API, and nothing leads to its metrics"
