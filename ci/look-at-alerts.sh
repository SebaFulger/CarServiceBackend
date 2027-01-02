#!/usr/bin/env bash
# Fails if an alert of deploy/alerts.yml was true on a server since yesterday morning, or if nobody knows.
# Needs what ssh.sh needs.
set -euo pipefail

# shellcheck source=ci/ssh.sh
source "$(dirname "${BASH_SOURCE[0]}")/ssh.sh"

container=${PROJECT:-carservice}-prometheus-1
fired=$(remote "docker exec $container promtool query instant http://127.0.0.1:9090 \
  'max by (alertname) (max_over_time(ALERTS{alertstate=\"firing\",alertname!=\"Heartbeat\"}[26h]))'")
if [[ -n $fired ]]; then
  echo "Since yesterday these alerts were true. docs/runbook.md says what to do, under Alerts:" >&2
  grep -oE 'alertname="[^"]*"' <<<"$fired" | cut -d '"' -f 2 >&2
  exit 1
fi
echo "No alert since yesterday."
