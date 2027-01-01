#!/usr/bin/env bash
# The alerts: when they fire, that the API has the numbers they need, and that somebody hears of them the next morning.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

if ! server exec -T prometheus promtool test rules /alerts.test.yml >"$ANSWERS/rules" 2>&1; then
  cat "$ANSWERS/rules" >&2
  fail "the rules of deploy/alerts.yml do not do what ci/check/alerts.test.yml says"
fi

# Under another name, a rule would never fire and nobody would notice.
query() { server exec -T prometheus promtool query instant http://127.0.0.1:9090 "$1"; }
for _ in $(seq 40); do
  series=$(query 'count({__name__=~"carservice_messages_waiting_seconds|carservice_messages_total|carservice_messages_sms_day_ratio",job="api"})' || true)
  if [[ -n $series ]]; then break; fi
  sleep 1
done
[[ $series == *'=> 8 '* ]] || fail "Prometheus does not see the numbers about messages that the alerts need: ${series:-nothing}"
ok "the alerts fire when they should, and the API has their numbers"

# What the workflow does every morning.
look() { PROJECT=$PROJECT-server SSH_TARGET=here SSH_KEY=none SSH_KNOWN_HOSTS=none ci/look-at-alerts.sh >"$ANSWERS/look" 2>&1; }
look || fail "without an alert, the look of every morning fails: $(cat "$ANSWERS/look")"
cat >>"$ANSWERS/server/releases/r1-1/alerts.yml" <<'RULE'
      - alert: AlwaysTrue
        expr: vector(1)
RULE
server restart prometheus >/dev/null 2>&1
for _ in $(seq 60); do
  if ! look && grep -q AlwaysTrue "$ANSWERS/look"; then break; fi
  sleep 1
done
grep -qx AlwaysTrue "$ANSWERS/look" || fail "an alert goes unnoticed the next morning: $(cat "$ANSWERS/look")"
server stop prometheus >/dev/null 2>&1
if look; then fail "without Prometheus the look of every morning says that all is well"; fi
ok "an alert is noticed the next morning, and so is a Prometheus that does not answer"
