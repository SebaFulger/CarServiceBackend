#!/usr/bin/env bash
# The proxy as it runs on a server: its certificate, and what one address can do to it with HTTP/2 and connections.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

site=https://carservice.test
here=(--insecure --connect-to "carservice.test:443:127.0.0.1:$HTTPS_PORT")

# The test server for certificates asks on port 80, so this also shows that its question gets through.
issuer=
for _ in $(seq 30); do
  issuer=$(curl --silent --verbose --output /dev/null "${here[@]}" "$site/" 2>&1 | sed -n 's/.*issuer: *//p' || true)
  if [[ $issuer == *Pebble* ]]; then break; fi
  sleep 1
done
[[ $issuer == *Pebble* ]] || fail "nginx got no certificate"
expect_status 200 "the page over HTTPS" ask "${here[@]}" "$site/"
expect_security_headers "the page over HTTPS" " https://files.example" " https://errors.example"
expect_header "the page over HTTPS" Strict-Transport-Security max-age=31536000
expect_status 204 "the API over HTTPS" ask "${here[@]}" "$site/api/v1/auth/csrf"
expect_security_headers "the API over HTTPS" " https://files.example" " https://errors.example"
ok "nginx gets a certificate and serves the app over HTTPS"

# Half of the requests are refused, half are for the largest file.
nginx=$(compose ps --quiet https)
largest=$(docker exec "$nginx" sh -c 'cd /srv/web && ls -S -- *.js | sed -n 1p')
attack flood 13 /api/v1/auth/csrf "/$largest" &
sleep 2
slowest=$(slowest_answer "${here[@]}" "$site/api/v1/auth/csrf")
# The command of the runbook.
most=$(docker exec "$nginx" netstat -tn \
  | awk '$4 ~ /:(8080|8443)$/ && $6 == "ESTABLISHED" { sub(/:[0-9]+$/, "", $5); n[$5]++ } END { for (a in n) print n[a], a }' | sort -rn | sed -n 1p)
wait $!
peak=$(($(docker exec "$nginx" cat /sys/fs/cgroup/memory.peak) / 1048576))
killed=$(docker exec "$nginx" awk '$1 == "oom_kill" { print $2 }' /sys/fs/cgroup/memory.events)
ended=$(docker logs "$nginx" 2>&1 | grep -c 'exited on signal' || true)
[[ $killed == 0 && $ended == 0 ]] || fail "HTTP/2 connections that take no answer killed nginx: $killed times without memory, $ended workers ended"
# About 110 with both limits, for streams and for files at once. Without one of them it is more than 200.
[[ $peak -lt 160 ]] || fail "HTTP/2 connections that take no answer cost $peak MB"
[[ ${most% *} -ge 80 ]] || fail "there was no attack over HTTP/2: only ${most% *} connections"
ok "300 HTTP/2 connections that take no answer: $peak MB, slowest answer for others $slowest s"

kept=$(attack connections)
[[ $kept == "100 100 100" ]] || fail "one address keeps $kept connections on 8443, on 8080 and on both, instead of 100"
# The flood and these came from one or two addresses, in less than a minute each.
lines=$(docker logs "$nginx" 2>&1 | grep -c '"message":"One address has 100 connections open' || true)
[[ $lines -ge 1 && $lines -le 4 ]] || fail "nginx has $lines lines about addresses with too many connections, instead of one a minute"
ok "one address keeps 100 connections, on both ports together, and the log says so without filling up"

answers=$(attack proxyLine)
[[ $answers == '8080: '*'8443: '* && $answers != *' 204'* ]] || fail "a forged PROXY line gets an answer from the API: $answers"
status=$(attack signIns)
[[ $status == 429 ]] || fail "over HTTPS, a forged address gets around the limit for sign-ins"
status=$(docker exec "$nginx" curl --silent --insecure --output /dev/null --write-out '%{http_code}' https://carservice.test:8443/api/v1/auth/login \
  --header 'Content-Type: application/json' --data '{"email":"owner@sud.test","password":"cheie-dinamometrica"}')
[[ $status == 200 ]] || fail "over HTTPS, another address gets $status after one used up its sign-ins"
ok "nobody can claim another address, with a PROXY line ($answers) or a header"
