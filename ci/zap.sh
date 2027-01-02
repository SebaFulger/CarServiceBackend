#!/usr/bin/env bash
# Lets ZAP visit the site and look for missing headers, cookies without protection, leaks and old libraries. It attacks
# nothing. Once a week and before a launch, and not in check.sh: the image is large, and the pages hardly change.
# It starts the stack of compose.yaml for that and removes it again. It takes no address, so that it never visits somebody
# else's site by mistake. That stack has no HTTPS: HSTS and the certificate are for ci/check/https.sh, in every run.
# It fails on every warning that is not in zap.conf with a reason.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

if [[ $# -gt 0 ]]; then
  echo "zap.sh takes no address. It looks only at a stack of its own." >&2
  exit 2
fi

export WEB_PORT=29311 MAIL_PORT=29312 STORAGE_PORT=29313 ZAP_NETWORK=carservice-zap_front
stack() { docker compose --project-name carservice-zap "$@"; }
trap 'stack down --volumes --timeout 5 >/dev/null 2>&1' EXIT
stack up --build --detach --wait --wait-timeout 300
# -j also follows what only JavaScript shows. -silent: it asks nobody for updates and tells nobody that it runs.
docker compose --project-name carservice-ci --file ci/compose.yaml run --rm --no-TTY zap -t http://web:8080 -c zap.conf -j -m 3 -z -silent
