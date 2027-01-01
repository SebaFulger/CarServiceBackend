#!/usr/bin/env bash
# What one address may do, and that the others do not notice.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

# On its own, the API stops answering anyone with 200 slow requests: it has 200 threads. nginx keeps 100 connections of
# one address, and of those 50 requests to the API. The attacker is a container, so it has another address than this.
attack slow 14 >"$ANSWERS/slow" &
sleep 2
slowest=$(slowest_answer "$SITE/api/v1/auth/csrf")
wait $!
read -r _ held _ refused _ closed _ head <"$ANSWERS/slow"
[[ $held -ge 40 && $held -le 50 ]] || fail "$held requests of one address wait at the same time, instead of 50"
[[ $refused -ge 40 ]] || fail "only $refused requests of one address were refused"
[[ $closed -ge 90 ]] || fail "one address keeps $((200 - closed)) connections"
ok "200 slow requests: $held wait, $refused refused, $closed closed at once, slowest answer for others $slowest s"

[[ $head != open && $head -ge 8 ]] || fail "unfinished headers: closed after '$head' seconds instead of 10"
ok "unfinished headers are closed after $head s"

sed 1d "$ANSWERS/slow" >"$ANSWERS/head"
cp "$ANSWERS/head" "$ANSWERS/body"
expect_security_headers "too many requests at the same time"
expect_code "too many requests at the same time" RATE_LIMITED

# The API allows 20 sign-ins a minute for one address, and it has to be the address that nginx saw.
for n in $(seq 40); do
  status=$(send "$SITE/api/v1/auth/login" --header "X-Forwarded-For: 203.0.113.$n" --data "{\"email\":\"nobody$n@nord.test\",\"password\":\"wrong\"}")
  if [[ $status == 429 ]]; then break; fi
done
[[ $status == 429 ]] || fail "a forged address gets around the limit for sign-ins"
expect_code "too many sign-ins" RATE_LIMITED

# Guessing the links of customers: 60 a minute for one address, for shared reports and for stopping messages together.
for n in $(seq 70); do
  path=messages/link/lookup
  if ((n % 2)); then path=share/report; fi
  status=$(send "$SITE/api/v1/$path" --data '{"token":"AAAAAAAAAAAAAAAAAAAAAA"}')
  if [[ $status == 429 ]]; then break; fi
  [[ $status == 404 ]] || fail "a made-up link gets $status from $path instead of 404"
done
[[ $status == 429 && $n -ge 50 ]] || fail "after $n made-up links of customers the answer is $status, instead of 429 after 60"
expect_code "too many links of customers" RATE_LIMITED

# From here on the container of nginx is the client, so these requests have another address again.
from_web=(compose exec -T web curl --silent --max-time 30 --output /dev/null --write-out '%{http_code}\n')
status=$("${from_web[@]}" http://web:8080/api/v1/auth/login \
  --header 'Content-Type: application/json' --data '{"email":"owner@sud.test","password":"cheie-dinamometrica"}')
[[ $status == 200 ]] || fail "after one address used up its sign-ins, another gets $status"

# nginx allows 50 a second and a burst of 200. The API itself would allow 600 in a minute.
refused=$("${from_web[@]}" --parallel --parallel-max 20 'http://web:8080/api/v1/auth/csrf?[1-450]' | grep -c 429 || true)
[[ $refused -ge 1 ]] || fail "one address may send 450 requests in a moment"
ok "the limits hold for one address, also a forged one, and leave others alone"
