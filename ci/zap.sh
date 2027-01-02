#!/usr/bin/env bash
# Lets ZAP visit the site and look for missing headers, cookies without protection, leaks and old libraries. It attacks
# nothing. Once a week and before a launch, and not in check.sh: the image is large, and the pages hardly change.
#   zap.sh                     the stack of compose.yaml, started for it and removed again
#   zap.sh https://<address>   a site that is running, such as staging. Only one of our own
# Without an address it visits over HTTP. What only HTTPS has, above all HSTS and the certificate, it cannot see there:
# ci/check/https.sh looks at that in every run.
# It fails on every warning that is not in zap.conf with a reason.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

visit() {
  # -j also follows what only JavaScript shows. -silent: it asks nobody for updates and tells nobody that it runs.
  docker compose --project-name carservice-ci --file ci/compose.yaml run --rm --no-TTY zap -t "$1" -c zap.conf -j -m 3 -z -silent
}

if [[ $# -gt 0 ]]; then
  visit "$1"
  exit
fi

export WEB_PORT=29311 MAIL_PORT=29312 STORAGE_PORT=29313 ZAP_NETWORK=carservice-zap_front
stack() { docker compose --project-name carservice-zap "$@"; }
trap 'stack down --volumes --timeout 5 >/dev/null 2>&1' EXIT
stack up --build --detach --wait --wait-timeout 300
visit http://web:8080
