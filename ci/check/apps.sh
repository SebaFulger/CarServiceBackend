#!/usr/bin/env bash
# What the phone apps need: answers that a page of another origin may read, a minimum version, and links that open them.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

expect_status 200 "sign in" send "$SITE/api/v1/auth/login" --data '{"email":"owner@nord.test","password":"cheie-dinamometrica"}'
token=$(sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p' "$ANSWERS/body")
echo "$token" >>"$ANSWERS/private"
signed_in=(--header "Authorization: Bearer $token")
expect_status 200 "a vehicle" ask "$SITE/api/v1/vehicles?size=1" "${signed_in[@]}"
vehicle=$(grep -oE '"id":"[^"]+"' "$ANSWERS/body" | sed -n '1s/.*:"\(.*\)"/\1/p')
plate=$(sed -n 's/.*"licensePlate":"\([^"]*\)".*/\1/p' "$ANSWERS/body")
upload="$SITE/api/v1/uploads/attachments?vehicleId=$vehicle&fileName=app.jpg"
{ printf '\xff\xd8\xff\xe0'; head -c 1000 /dev/zero; } >"$ANSWERS/small-photo"
head -c 70000 /dev/zero >"$ANSWERS/large"
head -c 11000000 /dev/zero >"$ANSWERS/too-large"
photo=("${signed_in[@]}" --header 'Content-Type: image/jpeg' --data-binary "@$ANSWERS/small-photo")
question=(--request OPTIONS --header 'Access-Control-Request-Method: POST'
  --header 'Access-Control-Request-Headers: authorization,content-type,idempotency-key,x-client-version')

# --- Who may read an answer ---

# An empty origin stands for nobody.
expect_readable_for() {
  local origin=$1 what=$2
  expect_header "$what" Access-Control-Allow-Origin "$origin"
  if grep -qi '^Access-Control-Allow-Credentials:' "$ANSWERS/head"; then fail "$what: lets cookies through to another origin"; fi
}
expect_readable_error() {
  local origin=$1 status=$2 code=$3 what="$4, asked from $1" name
  shift 4
  expect_status "$status" "$what" "$@" --header "Origin: $origin"
  expect_code "$what" "$code"
  expect_readable_for "$origin" "$what"
  for name in Date Retry-After X-Request-Id; do
    grep -qiE "^Access-Control-Expose-Headers:.*\b$name\b" "$ANSWERS/head" || fail "$what: the app cannot read $name"
  done
}

for origin in capacitor://localhost https://localhost; do
  for path in vehicles "uploads/attachments?vehicleId=$vehicle&fileName=app.jpg"; do
    what="the question before a request to ${path%%\?*}, asked from $origin"
    expect_status 200 "$what" ask "$SITE/api/v1/$path" "${question[@]}" --header "Origin: $origin"
    expect_readable_for "$origin" "$what"
    for name in authorization content-type idempotency-key x-client-version; do
      grep -qiE "^Access-Control-Allow-Headers:.*\b$name\b" "$ANSWERS/head" || fail "$what: $name is not allowed"
    done
  done
  expect_status 201 "a photo from $origin" ask "$upload" "${photo[@]}" --header "Origin: $origin" --header 'X-Client-Version: ios/1.0.0'
  expect_readable_for "$origin" "a photo from $origin"
  expect_readable_error "$origin" 401 UNAUTHENTICATED "the API without a token" ask "$SITE/api/v1/vehicles"
  expect_readable_error "$origin" 401 UNAUTHENTICATED "an upload without a token" ask "$upload" --data-binary "@$ANSWERS/small-photo"
  expect_readable_error "$origin" 409 LICENSE_PLATE_TAKEN "a plate that is taken" send "$SITE/api/v1/vehicles" "${signed_in[@]}" \
    --data "{\"licensePlate\":\"$plate\",\"brand\":\"Dacia\",\"model\":\"Logan\"}"
  expect_readable_error "$origin" 413 PAYLOAD_TOO_LARGE "a large body" ask "$SITE/api/v1/auth/login" --data-binary "@$ANSWERS/large"
  expect_readable_error "$origin" 413 PAYLOAD_TOO_LARGE "a file of 11 MB" ask "$upload" "${signed_in[@]}" --data-binary "@$ANSWERS/too-large"
  # From the container of nginx, so that this address keeps its requests. nginx tells everyone to wait for one second.
  answers=$(compose exec -T web curl --silent --parallel --parallel-max 50 --output /dev/null --header "Origin: $origin" \
    --write-out '%{http_code} %header{retry-after} %header{access-control-allow-origin}\n' 'http://web:8080/api/v1/auth/csrf?[1-300]')
  grep -qx "429 1 $origin" <<<"$answers" || fail "of 300 requests in a moment from $origin, none was refused so that the app can read it"
  [[ $(grep -c '^429 1 ' <<<"$answers") == $(grep -cx "429 1 $origin" <<<"$answers") ]] || fail "$origin cannot read every 429"
  sleep 5
done
ok "the apps can ask before an upload, send one, and read every refusal"

# All shops share the copies that the API sends at once, so one address must not keep them all.
attack copies 5 capacitor://localhost >"$ANSWERS/copies" &
sleep 4
expect_status 200 "the copy for a phone at another address, meanwhile" ask "$SITE/api/v1/offline-copy" "${signed_in[@]}"
wait $!
read -r _ held _ refused _ other <"$ANSWERS/copies"
[[ $held == 10 && $refused == 20 ]] || fail "of 30 copies for one address, $held are held and $refused refused, instead of 10 and 20"
[[ $other == 204 ]] || fail "an address that waits for copies gets $other for everything else"
sed 1d "$ANSWERS/copies" | tee "$ANSWERS/head" >"$ANSWERS/body"
expect_code "too many copies for one address" RATE_LIMITED
expect_header "too many copies for one address" Retry-After 1
expect_readable_for capacitor://localhost "too many copies for one address"
ok "one address holds 10 copies for phones, and the others get theirs"

for origin in https://evil.example http://localhost https://localhost:8443 capacitor://localhost.evil.example null; do
  ask "$SITE/api/v1/auth/csrf" --header "Origin: $origin" >/dev/null
  expect_readable_for "" "an answer for $origin"
  ask "$SITE/api/v1/uploads/attachments" "${question[@]}" --header "Origin: $origin" >/dev/null
  expect_readable_for "" "the question before an upload from $origin"
  ask "$upload" --data x --header "Origin: $origin" >/dev/null
  expect_readable_for "" "an upload without a token from $origin"
  ask "$SITE/api/v1/auth/login" --data-binary "@$ANSWERS/large" --header "Origin: $origin" >/dev/null
  expect_readable_for "" "a large body from $origin"
done
ask "$SITE/api/v1/admin/shops" "${question[@]}" --header 'Origin: https://localhost' >/dev/null
expect_readable_for "" "the pages of the platform admins, asked from an app"
# Browsers name the origin of the site itself in every POST. Behind nginx the API does not know that it is its own.
expect_status 200 "the web app, which names its own origin" ask "$SITE/api/v1/vehicles" "${signed_in[@]}" --header "Origin: $SITE"
expect_status 201 "a photo from the web app" ask "$upload" "${photo[@]}" --header "Origin: $SITE"
secure=https://carservice.test
over_https() { ask --insecure --connect-to "carservice.test:443:127.0.0.1:$HTTPS_PORT" "$@"; }
# Until nginx has a certificate, which https.sh looks at, it answers nobody.
for _ in $(seq 30); do
  if over_https "$secure/" >/dev/null; then break; fi
  sleep 1
done
expect_status 204 "the web app over HTTPS, which names its own origin" over_https "$secure/api/v1/auth/csrf" --header "Origin: $secure"
ok "no other origin can read an answer, and the web app works as before"

# --- Old apps ---

echo Zmarkversion >>"$ANSWERS/private"
for version in ios/0.9.0 android/0.9.9 ios/1.0 Zmarkversion; do
  old=(--header "X-Client-Version: $version" --header 'Origin: capacitor://localhost')
  for request in "without a token" "with a token" "an upload"; do
    what="$version, $request"
    case $request in
      "without a token") expect_status 426 "$what" ask "$SITE/api/v1/vehicles" "${old[@]}" ;;
      "with a token") expect_status 426 "$what" ask "$SITE/api/v1/vehicles" "${signed_in[@]}" "${old[@]}" ;;
      # nginx asks the API who is there before it takes the file, and must not hear the 426 as an answer to that.
      "an upload") expect_status 426 "$what" ask "$upload" "${photo[@]}" "${old[@]}" ;;
    esac
    expect_code "$what" CLIENT_TOO_OLD
    expect_readable_for capacitor://localhost "$what"
  done
  expect_status 204 "$version signs out" send "$SITE/api/v1/auth/mobile/logout" "${old[@]}" --data '{"refreshToken":"nobody"}'
done
expect_status 200 "ios/1.0.0" ask "$SITE/api/v1/vehicles" "${signed_in[@]}" --header 'X-Client-Version: ios/1.0.0'
ok "an app under the minimum gets 426 for everything but signing out"

# check.sh has put 2.0.0 into the settings of the server.
on_server_api() { server exec -T api wget -q -O /dev/null --header "X-Client-Version: $1" http://127.0.0.1:8080/api/v1/auth/csrf 2>&1; }
answer=$(on_server_api android/1.9.9 || true)
[[ $answer == *' 426'* ]] || fail "APP_CLIENTS_MINIMUM in api.env does not raise the minimum: $answer"
answer=$(on_server_api android/2.0.0) || fail "APP_CLIENTS_MINIMUM refuses its own version: $answer"
ok "one setting on the server ends old apps"

# --- Links that open the apps ---

apple=/.well-known/apple-app-site-association google=/.well-known/assetlinks.json
for path in "$apple" "$google"; do
  expect_status 404 "$path without the apps" ask "$SITE$path"
  expect_security_headers "$path without the apps"
done
expect_file() {
  expect_status 200 "$1" over_https "$secure$1"
  expect_header "$1" Content-Type application/json
  expect_header "$1" Cache-Control "public, max-age=3600"
  [[ $(cat "$ANSWERS/body") == "$2" ]] || fail "$1 is not what the systems expect: $(cat "$ANSWERS/body")"
}
# Not /s and /m: whoever opens a share link or stops messages is a customer (ADR 0019).
expect_file "$apple" '{"applinks":{"details":[{"appIDs":["TEAM123456.ro.carservice.app.staging"],"components":[{"/":"/confirm-registration"},{"/":"/accept-invitation"},{"/":"/reset-password"},{"/":"/confirm-email"},{"/":"/vehicles/*"},{"/":"/service-records/*"}]}]}}'
expect_file "$google" '[{"relation":["delegate_permission/common.handle_all_urls"],"target":{"namespace":"android_app","package_name":"ro.carservice.app.staging","sha256_cert_fingerprints":["AB:CD:EF"]}}]'
ok "links open the apps that the settings name, and none without them"
