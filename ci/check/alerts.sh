#!/usr/bin/env bash
# The alerts: when they fire, that every number they need is there, that an email arrives, and that silence says so too. In this
# stack a rule has to be true for 15 seconds only, or nobody could wait for it.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

if ! server exec -T prometheus promtool test rules /alerts.test.yml >"$ANSWERS/rules" 2>&1; then
  cat "$ANSWERS/rules" >&2
  fail "the rules of deploy/alerts.yml do not do what ci/check/alerts.test.yml says"
fi

# Without an input of its own, it would take the rest of the list below.
query() { server exec -T prometheus promtool query instant http://127.0.0.1:9090 "$1" </dev/null; }
wait_for() {
  for _ in $(seq "$1"); do
    if "${@:2}"; then return; fi
    sleep 1
  done
  return 1
}
# Under another name, a rule would never fire and nobody would notice.
knows() { [[ -n $(query "$1" 2>/dev/null) ]]; }
while read -r number; do
  wait_for 60 knows "$number" || fail "an alert needs $number, and Prometheus does not have it"
done <<'NUMBERS'
probe_success{job="site"} == 1
probe_ssl_earliest_cert_expiry{job="site"}
up{job="api"} == 1
process_start_time_seconds{job="api"}
http_server_requests_seconds_count{job="api",status="204"}
http_server_requests_seconds_bucket{job="api",le="0.3"}
logback_events_total{job="api",level="error"}
hikaricp_connections_pending{job="api"}
jvm_memory_usage_after_gc{job="api"}
node_memory_MemAvailable_bytes{job="server"} / node_memory_MemTotal_bytes{job="server"}
node_filesystem_avail_bytes{job="server",mountpoint="/metrics"} / node_filesystem_size_bytes{job="server",mountpoint="/metrics"}
time() - carservice_backup_last_seconds{job="server"} < 6 * 3600
time() - carservice_copy_last_seconds{job="server"} < 6 * 3600
carservice_emails_waiting_seconds{job="api"}
carservice_emails_refused_seconds{job="api"}
carservice_messages_waiting_seconds{job="api"}
carservice_messages_total{job="api",outcome="unknown"}
carservice_messages_sms_day_ratio{job="api"}
alertmanager_notifications_failed_total{job="alertmanager",integration="email"}
NUMBERS
ok "the alerts fire when they should, and every number they need is there"

# --- Emails ---

inbox() { server exec -T mail wget -q -O - "http://127.0.0.1:8025/api/v1/search?query=to:alerts@carservice.test%20subject:%22${1// /%20}%22"; }
has_email() { grep -qE '"messages_count":[1-9]' <<<"$(inbox "$1")"; }
fires() { knows "ALERTS{alertstate=\"firing\",alertname=\"$1\"}"; }
quiet() { ! fires "$1"; }

# The certificate of this stack has five days left.
wait_for 90 has_email "CarService check: CertificateExpires" || fail "a certificate with five days left goes unnoticed"
if fires SiteDown || fires ApiDown; then fail "the site is said to be down, and is not"; fi
server stop api >/dev/null 2>&1
wait_for 150 has_email "CarService check: SiteDown" || fail "nobody gets an email when the site is down"
wait_for 60 has_email "CarService check: ApiDown" || fail "nobody gets an email when the API is down"
server up --detach --no-deps --no-recreate --wait api >/dev/null 2>&1
wait_for 180 has_email "CarService check: SiteDown is over" || fail "nobody gets an email when the site is back"
# An alert that is still true was sent already, and the part below needs one that is new.
wait_for 180 has_email "CarService check: ApiDown is over" || fail "nobody gets an email when the API is back"
# Only our words. Alertmanager by itself would add the addresses of containers and every label.
id=$(inbox "SiteDown is over" | sed -n 's/.*"ID":"\([^"]*\)".*/\1/p')
text=$(server exec -T mail wget -q -O - "http://127.0.0.1:8025/api/v1/message/$id" | sed -n 's/.*"Text":"\([^"]*\)".*/\1/p')
[[ $text == 'It is over: The site does not answer, or not over HTTPS.\r\n\r\ndocs/runbook.md says what to do, under Alerts.\r\n' ]] \
  || fail "the email about an alert says: $text"
ok "a site that is down, one that is back and a certificate that ends soon are an email, with nothing but our own words"

# --- Silence ---

beats() { server logs --no-log-prefix web 2>&1 | grep -c 'POST /heartbeat' || true; }
[[ $(beats) -ge 1 ]] || fail "the service outside hears no heartbeat"
fires Heartbeat || fail "the heartbeat has stopped although all is well"
server stop mail >/dev/null 2>&1
server stop api >/dev/null 2>&1
wait_for 200 quiet Heartbeat || fail "emails about alerts do not arrive, and the heartbeat goes on"
server up --detach --no-deps --no-recreate --wait mail api >/dev/null 2>&1
ok "the heartbeat reaches the service outside, and stops when an alert cannot be sent"

# --- Without the settings ---

nobody=()
for name in TO FROM SMTP_HOST SMTP_USERNAME SMTP_PASSWORD HEARTBEAT_URL; do nobody+=(--env "ALERTS_$name="); done
server run --rm --no-deps --no-TTY "${nobody[@]}" alertmanager check >"$ANSWERS/without" 2>&1 \
  || fail "without ALERTS_TO Alertmanager does not start: $(cat "$ANSWERS/without")"
cp "$ANSWERS/server/.env" "$ANSWERS/env"
sed "s/^ALERTS_SMTP_PASSWORD=.*/ALERTS_SMTP_PASSWORD=/" "$ANSWERS/env" >"$ANSWERS/server/.env"
if on_server "$ANSWERS/server/releases/r1-1/deploy.sh" r1-1 >"$ANSWERS/deploy" 2>&1; then status=0; else status=$?; fi
cp "$ANSWERS/env" "$ANSWERS/server/.env"
[[ $status != 0 ]] || fail "deploy.sh deploys with half of the settings for alerts"
grep -q 'missing in .*: ALERTS_SMTP_PASSWORD. All of them, or none' "$ANSWERS/deploy" || fail "deploy.sh says about half of the settings for alerts: $(cat "$ANSWERS/deploy")"
ok "without the settings for alerts everything starts, and with half of them deploy.sh stops"

# --- The next morning ---

# What the workflow does every morning.
look() { PROJECT=$PROJECT-server SSH_TARGET=here SSH_KEY=none SSH_KNOWN_HOSTS=none ci/look-at-alerts.sh >"$ANSWERS/look" 2>&1; }
if look; then fail "the look of every morning does not see the alerts of above"; fi
for name in SiteDown ApiDown CertificateExpires; do
  grep -qx "$name" "$ANSWERS/look" || fail "$name goes unnoticed the next morning: $(cat "$ANSWERS/look")"
done
if grep -q Heartbeat "$ANSWERS/look"; then fail "the look of every morning takes the heartbeat for an alert"; fi
server stop prometheus >/dev/null 2>&1
if look; then fail "without Prometheus the look of every morning says that all is well"; fi
ok "an alert is noticed the next morning, and so is a Prometheus that does not answer"
