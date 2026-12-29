#!/usr/bin/env bash
# Files: who may send one, how large and how many, and that only a signed address opens it.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

expect_status 200 "sign in" send "$SITE/api/v1/auth/login" --data '{"email":"owner@nord.test","password":"cheie-dinamometrica"}'
token=$(sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p' "$ANSWERS/body")
echo "$token" >>"$ANSWERS/private"
signed_in=(--header "Authorization: Bearer $token" --header 'Content-Type: image/jpeg')
expect_status 200 "a vehicle" ask "$SITE/api/v1/vehicles?size=1" "${signed_in[@]}"
vehicle=$(grep -oE '"id":"[^"]+"' "$ANSWERS/body" | sed -n '1s/.*:"\(.*\)"/\1/p')
to="$SITE/api/v1/uploads/attachments?vehicleId=$vehicle&fileName=Zmarkfile.jpg"
echo Zmarkfile >>"$ANSWERS/private"
{ printf '\xff\xd8\xff\xe0'; head -c 8000000 /dev/zero; } >"$ANSWERS/photo"
head -c 11000000 /dev/zero >"$ANSWERS/too-large"

# --- Who and how large ---

answer=$(curl --silent --max-time 10 --dump-header "$ANSWERS/head" --output "$ANSWERS/body" --write-out '%{http_code} %{size_upload}' \
  --header 'Content-Type: image/jpeg' --data-binary "@$ANSWERS/photo" "$to")
[[ ${answer% *} == 401 ]] || fail "an upload without a session: ${answer% *} instead of 401"
[[ ${answer#* } -lt 1000000 ]] || fail "an upload without a session: nginx took ${answer#* } bytes before it said no"
expect_security_headers "an upload without a session"
expect_code "an upload without a session" UNAUTHENTICATED
expect_status 413 "a file of 11 MB" ask "${signed_in[@]}" --data-binary "@$ANSWERS/too-large" "$to"
expect_security_headers "a file of 11 MB"
expect_code "a file of 11 MB" PAYLOAD_TOO_LARGE
ok "only someone who is signed in may send a file, and only up to 10 MB"

# --- Into the storage and out ---

expect_status 201 "a photo of 8 MB" ask "${signed_in[@]}" --data-binary "@$ANSWERS/photo" "$to"
url=$(sed -n 's/.*"url":"\([^"]*\)".*/\1/p' "$ANSWERS/body")
[[ $url == "http://localhost:$STORAGE_PORT/"* ]] || fail "a photo has the address $url, which the page may not show"
expect_status 200 "the photo at its signed address" ask "$url"
cmp -s "$ANSWERS/photo" "$ANSWERS/body" || fail "the photo is not the one that was sent"
expect_status 403 "the photo without a signature" ask "${url%%\?*}"
expect_status 201 "a second photo" ask "${signed_in[@]}" --data-binary "@$ANSWERS/photo" "$to"
other=$(sed -n 's/.*"url":"\([^"]*\)".*/\1/p' "$ANSWERS/body")
expect_status 403 "a photo with the signature of another one" ask "${other%%\?*}?${url#*\?}"
ok "a photo goes into the storage, and only a signed address opens it"

on_server_api() { server exec -T api wget -q -O - "$@" 2>&1; }
answer=$(on_server_api --header 'Content-Type: application/json' http://127.0.0.1:8080/api/v1/auth/login \
  --post-data '{"email":"marker-owner@leak.test","password":"cheie-dinamometrica"}')
answer=$(on_server_api --header 'Content-Type: image/jpeg' --post-data x \
  --header "Authorization: Bearer $(sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p' <<<"$answer")" \
  "http://127.0.0.1:8080/api/v1/uploads/attachments?vehicleId=$vehicle&fileName=x" || true)
[[ $answer == *' 503'* ]] || fail "a server without a storage does not refuse uploads: $answer"
ok "a server without a storage runs and refuses uploads"

# --- As many as nginx lets through, while others work ---

for n in 1 2 3 4; do attack photos 8 "$token" "$vehicle" >"$ANSWERS/photos-$n" & done
slowest=$(slowest_answer "$SITE/api/v1/auth/csrf")
wait
sent=$(cat "$ANSWERS"/photos-* | tr ' ' '\n' | sort | uniq -c | awk '{ print $2 " x" $1 }' | paste -s -d , -)
[[ $sent == "201 x96" ]] || fail "of twelve photos at the same time, the answers are: $sent"
api=$(compose ps --quiet api)
# Its heap is full from the start, see compose.yaml. What it cannot give back, and twelve photos in /tmp.
memory=$(docker exec "$api" awk '$1 == "anon" || $1 == "kernel" { n += $2 } $1 == "slab_reclaimable" { n -= $2 }
  END { print int(n / 1048576) + 120 }' /sys/fs/cgroup/memory.stat)
[[ $memory -ge 820 ]] || fail "the heap of the API is not full, so this says nothing about its memory: $memory MB"
[[ $memory -lt 1000 ]] || fail "with a full heap and twelve photos the API needs $memory of its 1024 MB"
[[ $(docker exec "$api" awk '$1 == "oom_kill" { print $2 }' /sys/fs/cgroup/memory.events) == 0 ]] || fail "the API was killed for its memory"
ok "twelve photos of 10 MB at the same time, eight times: with a full heap the API needs $memory of 1024 MB, slowest answer for others $slowest s"

# --- 90 slow ones, from five addresses ---

for n in 1 2 3 4 5; do attack uploads 14 "$token" >"$ANSWERS/kept-$n" & done
sleep 4
slowest=$(slowest_answer "$SITE/api/v1/auth/csrf")
wait
kept=$(cat "$ANSWERS"/kept-* | sort | paste -s -d ' ' -)
[[ $kept != *[4-9]* && $kept != *1[0-9]* ]] || fail "one address may send more than 3 files at once: $kept"
[[ $(awk '{ n += $1 } END { print n }' "$ANSWERS"/kept-*) == 12 ]] || fail "nginx takes $kept slow uploads from five addresses, instead of 12 in total"
peak=$(($(compose exec -T web cat /sys/fs/cgroup/memory.peak) / 1048576))
[[ $peak -lt 200 ]] || fail "slow uploads cost nginx $peak MB"
ok "90 slow uploads: 12 wait, $peak MB, slowest answer for others $slowest s"
