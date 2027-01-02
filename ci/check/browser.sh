#!/usr/bin/env bash
# People at work in real browsers. The tests are in the repository of the web app, whose README says what they need.
# This comes last: every test registers a shop, so it starts the API again with limits that no other check may see.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

web="../car-service-frontend l"
compose --file "$web/e2e/compose.yaml" up --detach --wait --no-deps api >/dev/null 2>&1 \
  || fail "the API does not start with the limits of the browser tests"
export E2E_URL=$SITE E2E_MAIL_URL=http://127.0.0.1:$MAIL_PORT
npm --prefix "$web" run e2e || fail "a browser test"
# There the first command leaves WebKit out, because it can crash a Mac.
if [[ $(uname) == Darwin ]]; then npm --prefix "$web" run e2e:webkit || fail "a browser test in WebKit"; fi
ok "people can work in Chromium and WebKit, on a phone and on a desktop"
