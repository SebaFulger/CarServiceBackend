#!/bin/sh
# Writes the settings of blackbox-exporter, which reads no variables itself, and starts it (ADR 0029). Prometheus has it ask
# nginx for the public address, over HTTPS and by the name of the site, so that the certificate is looked at too.
set -eu

trust=false
# No browser trusts a certificate from the test address of Let's Encrypt. deploy.sh says so.
case $ACME_DIRECTORY in https://acme-staging-v02.api.letsencrypt.org*) trust=true ;; esac
cat >/tmp/blackbox.yml <<YAML
modules:
  site:
    prober: http
    timeout: 10s
    http:
      valid_status_codes: [204]
      follow_redirects: false
      fail_if_not_ssl: true
      preferred_ip_protocol: ip4
      headers: { Host: "$SITE_DOMAIN" }
      tls_config: { server_name: "$SITE_DOMAIN", insecure_skip_verify: $trust }
YAML
exec blackbox_exporter --config.file=/tmp/blackbox.yml --log.level=warn
