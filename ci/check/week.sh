#!/usr/bin/env bash
# Three months in two shops, and an API that dies again and again while it sends. The tests are in the repository of the web
# app, in e2e/week, and move the clock of the API. So the stack starts from nothing again, with that clock in front of the
# images as they are.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

web="../car-service-frontend l"
with_clock() { compose --file "$web/e2e/compose.yaml" --file "$web/e2e/week/compose.yaml" "$@"; }
images() { docker image inspect --format '{{.Id}}' "$PROJECT-api" "$PROJECT-web"; }

tested=$(images)
with_clock down --volumes --remove-orphans --timeout 5 >/dev/null 2>&1
with_clock up --detach --wait --wait-timeout 300 web mail storage clock || fail "the stack does not start with a clock that can be moved"

export E2E_URL=$SITE E2E_MAIL_URL=http://127.0.0.1:$MAIL_PORT E2E_CLOCK=1
# Each browser sees the months once. That the API dies has nothing to do with a browser, so the second leaves it out.
npm --prefix "$web" run e2e -- --project chromium || fail "the months in Chromium"
webkit=e2e
if [[ $(uname) == Darwin ]]; then webkit=e2e:webkit; fi
npm --prefix "$web" run "$webkit" -- --project webkit-phone week.spec.ts || fail "the months in WebKit"
[[ $(images) == "$tested" ]] || fail "the clock has changed an image that could be released"
ok "three months in two shops, in Chromium and in WebKit, and no message comes twice when the API dies"
