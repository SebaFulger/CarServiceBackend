#!/bin/sh
# Writes the settings of Alertmanager, which reads no variables itself, and starts it (ADR 0029). An alert is an email within
# minutes. The heartbeat goes to a service outside of the server, which warns when it stays away.
set -eu
umask 077

# A value in YAML: in single quotes, with each of them twice.
quoted() { printf "'%s'" "$(printf %s "$1" | sed "s/'/''/g")"; }

receiver=nobody
if [ -n "$ALERTS_TO" ]; then receiver=email; fi
printf %s "$ALERTS_SMTP_PASSWORD" >/tmp/password

{
  cat <<YAML
route:
  receiver: $receiver
  group_by: [alertname]
  group_wait: 15s
  group_interval: 1m
  repeat_interval: 1d
  routes:
    - matchers: [alertname="Heartbeat"]
      receiver: heartbeat
      group_wait: 0s
      repeat_interval: 5m
    - matchers: [severity="now"]
      repeat_interval: 4h
receivers:
  - name: nobody
  - name: heartbeat
YAML
  if [ -n "$ALERTS_HEARTBEAT_URL" ]; then
    cat <<YAML
    webhook_configs:
      - url: $(quoted "$ALERTS_HEARTBEAT_URL")
        send_resolved: false
        max_alerts: 1
YAML
  fi
  if [ -n "$ALERTS_TO" ]; then
    # Only the rule and our sentence for it. What Alertmanager writes by itself also has the addresses of containers.
    cat <<YAML
  - name: email
    email_configs:
      - to: $(quoted "$ALERTS_TO")
        from: $(quoted "$ALERTS_FROM")
        smarthost: $(quoted "$ALERTS_SMTP_HOST")
        auth_username: $(quoted "$ALERTS_SMTP_USERNAME")
        auth_password_file: /tmp/password
        require_tls: true
        send_resolved: true
        headers:
          Subject: $(quoted "CarService $ALERTS_SERVER: {{ .GroupLabels.alertname }}{{ if eq .Status \"resolved\" }} is over{{ end }}")
        html: ''
        text: |
          {{ range .Alerts.Firing }}{{ .Annotations.summary }}
          Since {{ .StartsAt.UTC.Format "2006-01-02 15:04" }} UTC.
          {{ end }}{{ range .Alerts.Resolved }}It is over: {{ .Annotations.summary }}
          {{ end }}
          docs/runbook.md says what to do, under Alerts.
YAML
  fi
} >/tmp/alertmanager.yml

if [ "${1-}" = check ]; then exec amtool check-config /tmp/alertmanager.yml; fi
# Alone, so it needs nobody to talk to on 9094.
exec alertmanager --config.file=/tmp/alertmanager.yml --storage.path=/alertmanager --cluster.listen-address= --log.level=warn
