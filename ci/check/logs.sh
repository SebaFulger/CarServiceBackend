#!/usr/bin/env bash
# The answer when the API is gone, and what everything before this has left in the logs.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

compose stop --timeout 5 api >/dev/null 2>&1
status=$(ask "$SITE/api/v1/auth/csrf") || fail "without the API: no answer"
[[ $status == 50[24] ]] || fail "without the API: $status instead of 502 or 504"
expect_security_headers "without the API"
ok "nginx answers for a missing API, with the same headers"

compose logs --no-color web https api db >"$ANSWERS/logs" 2>&1
grep -q '"path":"/api/v1/vehicles"' "$ANSWERS/logs" || fail "the logs do not show the requests of this check"
grep -q '"client":"ios/1.0.0"' "$ANSWERS/logs" || fail "the logs do not show the version of an app"
# The rest of this stack, and the API and the mail server that work as on a server.
compose logs --no-color >"$ANSWERS/all-logs" 2>&1
server logs --no-color >>"$ANSWERS/all-logs" 2>&1
while read -r value; do
  if grep -iF -- "$value" "$ANSWERS/all-logs" | sed -n 1p | cut -c1-300 | grep .; then fail "a log contains $value"; fi
done <"$ANSWERS/private"

# Every client here is in the network of nginx. Its addresses differ in the last part, which has to be 0 in the log.
network=$(docker network inspect "${PROJECT}_front" --format '{{(index .IPAM.Config 0).Gateway}}' | sed 's/[0-9]*$//')
if grep -E "${network//./\\.}[1-9]" "$ANSWERS/logs" | sed -n 1p | cut -c1-300 | grep .; then fail "a log contains the full address of a client"; fi
if grep '"network":""' "$ANSWERS/logs" | sed -n 1p | cut -c1-300 | grep .; then fail "nginx does not know the network of a client"; fi
ok "no log contains a name, plate, email, phone, search, password, token or full address"
