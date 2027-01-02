#!/usr/bin/env bash
# What deploy.sh says and what it refuses before and after the work itself. Only Compose reads the settings here. Everything else
# that it would start or ask does nothing, so this touches no container.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

home=$ANSWERS/deploys
release=$home/releases/r1-1
mkdir -p "$release" "$home/bin"
cp -R deploy/. "$release"
cat >"$home/bin/docker" <<SCRIPT
#!/usr/bin/env bash
if [[ " \$* " == *" config "* ]]; then exec "$(type -P docker)" "\$@"; fi
echo "docker \$*" >>"$home/started"
SCRIPT
printf '#!/bin/sh\n' >"$home/bin/curl"
chmod +x "$home/bin/docker" "$home/bin/curl"

# deploys <setting>=<value>...: a server with these besides what every server needs. Of a name that is there twice the last counts.
deploys() {
  sed 's|^COPIES_ENDPOINT=.*|COPIES_ENDPOINT=https://files.example|' "$ANSWERS/server/.env" >"$home/.env"
  cp "$ANSWERS/server/api.env" "$home/api.env"
  rm -f "$home/started"
  local setting
  for setting in "$@"; do
    if [[ $setting == APP_* ]]; then echo "$setting" >>"$home/api.env"; else echo "$setting" >>"$home/.env"; fi
  done
  PATH=$home/bin:$PATH "$release/deploy.sh" r1-1 >"$home/says" 2>&1
}
no_copies=(BACKUP_PUBLIC_KEY= COPIES_ENDPOINT= COPIES_REGION= COPIES_BUCKET= COPIES_ACCESS_KEY= COPIES_SECRET_KEY=)
sentry=WEB_SENTRY_DSN=https://key@errors.example/1

# hints <what it has to say about the legal texts, or nothing> <setting>...
hints() {
  deploys "${@:2}" || fail "deploy.sh refuses ${*:2}: $(cat "$home/says")"
  local found
  found=$(grep '^The legal texts' "$home/says" | grep -o 'APP_LEGAL_[A-Z]*' | paste -s -d ' ' - || true)
  [[ $found == "$1" ]] || fail "with ${*:2} deploy.sh says about the legal texts: $(cat "$home/says")"
}
refuses() {
  if deploys "${@:2}" APP_LEGAL_APPROVED=2027-02-01; then fail "deploy.sh shows approved texts that name other companies, with ${*:2}"; fi
  grep -q "^The legal texts.*$1" "$home/says" || fail "deploy.sh does not say why it refuses ${*:2}: $(cat "$home/says")"
  if [[ -e $home/started ]] || ! grep -q 'before it changed anything' "$home/says"; then fail "deploy.sh looks at the legal texts too late: $(cat "$home/says")"; fi
}

hints '' 'APP_LEGAL_BACKUPS=Copii SRL, Germania'
grep -q '^r1-1 is running' "$home/says" || fail "deploy.sh does not get to its end, so this says nothing: $(cat "$home/says")"
hints APP_LEGAL_BACKUPS
# Quotes, as Compose reads them.
hints APP_LEGAL_BACKUPS 'APP_LEGAL_BACKUPS=""'
hints '' "${no_copies[@]}"
hints APP_LEGAL_BACKUPS "${no_copies[@]}" 'APP_LEGAL_BACKUPS=Copii SRL, Germania'
hints APP_LEGAL_ERRORREPORTS "${no_copies[@]}" "$sentry"
hints '' "${no_copies[@]}" "$sentry" 'APP_LEGAL_ERRORREPORTS=Sentry, Germania'
hints 'APP_LEGAL_BACKUPS APP_LEGAL_ERRORREPORTS' "$sentry"
ok "deploy.sh says when the legal texts name other companies for copies and error reports than the server uses"

refuses APP_LEGAL_BACKUPS
refuses APP_LEGAL_BACKUPS "${no_copies[@]}" 'APP_LEGAL_BACKUPS=Copii SRL, Germania'
refuses APP_LEGAL_ERRORREPORTS "${no_copies[@]}" "$sentry"
hints '' 'APP_LEGAL_BACKUPS=Copii SRL, Germania' "$sentry" 'APP_LEGAL_ERRORREPORTS=Sentry, Germania' APP_LEGAL_APPROVED=2027-02-01
ok "once the texts are approved it refuses that, before it changes anything"
