#!/usr/bin/env bash
# Puts a release on this server: deploy.sh <tag>, such as r42-1. An older tag rolls back to it.
# The files of the release have to be in releases/<tag>, next to .env and api.env. See docs/runbook.md.
set -euo pipefail

tag=${1-}
if [[ ! $tag =~ ^r[0-9]+-[0-9]+$ ]]; then
  echo "Usage: deploy.sh <tag>, such as r42-1" >&2
  exit 2
fi

home=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)
log=$home/releases.log
cd "$home/releases/$tag"
umask 077

exec 9>>"$log"
if ! flock --nonblock 9; then
  echo "Another deploy is running." >&2
  exit 1
fi

export RELEASE=$tag
DEPLOY_USER=$(id -u):$(id -g)
export DEPLOY_USER
compose() { docker compose --env-file "$home/.env" "$@"; }
setting() { compose config --environment | sed -n "s/^$1=//p"; }
record() { echo "$(date -u +%Y-%m-%dT%H:%M:%SZ) $tag $1" >>"$log"; }

previous=$(awk -v tag="$tag" '$3 == "deployed" && $2 != tag { last = $2 } END { print last }' "$log")
changed=
finish() {
  local status=$?
  if [[ $status -eq 0 ]]; then return; fi
  if [[ -z $changed ]]; then
    echo "The deploy of $tag failed before it changed anything." >&2
  else
    record failed
    echo "The deploy of $tag failed. The containers:" >&2
    compose ps --all --format 'table {{.Name}}\t{{.Status}}' >&2 || true
    # Not the logs themselves: everybody can read what a workflow prints, and nobody can say for certain what is in them.
    echo "To see why, on the server: docker logs --tail 50 carservice-api-1, and the same for carservice-web-1 and carservice-db-1" >&2
    if [[ -n $previous ]]; then
      echo "To go back: $home/releases/$previous/deploy.sh $previous" >&2
    else
      echo "There is no earlier release to go back to." >&2
    fi
  fi
}
trap finish EXIT

compose config --quiet
# A release can need a setting that the one before did not know. Found out here, the site stays up.
sed -n 's/^\([A-Z0-9_]*\)=.*/\1/p' api.env.example | while read -r name; do
  if ! grep -q "^$name=." "$home/api.env"; then
    echo "$name is not set in $home/api.env. What it is stands in $PWD/api.env.example." >&2
    exit 1
  fi
done
# all_or_none <what for> <setting>...: half of them would look as if it were set up. Succeeds if there are all.
all_or_none() {
  local name given='' missing=''
  for name in "${@:2}"; do
    if [[ -n $(setting "$name") ]]; then given+=" $name"; else missing+=" $name"; fi
  done
  if [[ -n $given && -n $missing ]]; then
    echo "For $1 these are missing in $home/.env:$missing. All of them, or none:$given$missing." >&2
    exit 1
  fi
  [[ -n $given ]]
}
copies='' alerts=''
if all_or_none "copies of the backups elsewhere" BACKUP_PUBLIC_KEY COPIES_ENDPOINT COPIES_REGION COPIES_BUCKET COPIES_ACCESS_KEY COPIES_SECRET_KEY; then copies=yes; fi
if all_or_none "emails about alerts" ALERTS_TO ALERTS_FROM ALERTS_SMTP_HOST ALERTS_SMTP_USERNAME ALERTS_SMTP_PASSWORD; then alerts=yes; fi
if [[ -n $copies && ! "$(setting BACKUP_PUBLIC_KEY) $(setting COPIES_ENDPOINT)" =~ ^age1[0-9a-z]+\ https://[^/]+/?$ ]]; then
  echo "BACKUP_PUBLIC_KEY in $home/.env has to begin with age1, and COPIES_ENDPOINT has to be https:// and a name." >&2
  exit 1
fi
# The legal texts name who has the data (ADR 0031). The API knows its own settings, but neither of copies nor of Sentry in the web
# app. Read by Compose, which knows about quotes.
named() {
  local value
  value=$(compose config | sed -n "s/^      $1: //p")
  [[ -n $value && $value != '""' ]]
}
wrong=()
if [[ -n $copies ]] && ! named APP_LEGAL_BACKUPS; then
  wrong+=("The legal texts do not say who has the copies of the backups. Set APP_LEGAL_BACKUPS in $home/api.env.")
elif [[ -z $copies ]] && named APP_LEGAL_BACKUPS; then
  wrong+=("The legal texts say who has copies of the backups, and there are none. Empty APP_LEGAL_BACKUPS in $home/api.env.")
fi
if [[ -n $(setting WEB_SENTRY_DSN) ]] && ! named APP_LEGAL_ERRORREPORTS; then
  wrong+=("The legal texts do not say who gets the error reports of the web app. Set APP_LEGAL_ERRORREPORTS in $home/api.env.")
fi
# From then on real people read them.
if [[ ${#wrong[@]} -gt 0 ]] && named APP_LEGAL_APPROVED; then
  printf '%s\n' "${wrong[@]}" >&2
  exit 1
fi
domain=$(setting SITE_DOMAIN)
images=$(setting IMAGES)
directory=$(setting ACME_DIRECTORY)

echo "Downloading $tag"
compose pull --quiet --policy missing

# With a wrong setting Alertmanager ends at once, again and again, and nobody would hear of it. Without the address of the
# heartbeat in what it says: that is a secret, and everybody can read what a workflow prints.
if ! said=$(compose run --rm --no-deps --no-TTY alertmanager check 2>&1); then
  reason=$(sed -n 's/.*FAILED: //p' <<<"$said")
  if [[ -z $reason ]]; then
    echo "The check of the settings for alerts did not run. To see why, on the server:" >&2
    echo "cd $PWD && RELEASE=$tag DEPLOY_USER=$DEPLOY_USER docker compose --env-file $home/.env run --rm --no-deps alertmanager check" >&2
  elif [[ $reason == *URL* ]]; then
    echo "Alertmanager does not take ALERTS_HEARTBEAT_URL in $home/.env. It has to be a whole address, with https:// in front." >&2
  else
    echo "Alertmanager does not take the ALERTS_... in $home/.env: $reason" >&2
  fi
  exit 1
fi

changed=yes
# Outside of the release, because Docker would replace the database container if this path changed.
mkdir -p "$home/db" "$home/backups" "$home/outgoing/send" "$home/metrics/backups" "$home/metrics/copies"
install -m 755 db/create-role.sh "$home/db/create-role.sh"
# On the first deploy this makes an empty database, and after a failed one it brings the database back.
if [[ -z $(compose ps --quiet --status running db) ]]; then
  compose up --detach --wait --wait-timeout 120 db
fi

echo "Saving the database"
# Repeating a release makes files of another kind, so that it never pushes out the one from before the release.
kind=before
if [[ $(awk 'END { print $2 }' "$log") == "$tag" ]]; then kind=again; fi
backup=$home/backups/$(date -u +%Y%m%dT%H%M%SZ)-$kind-$tag.dump
compose exec -T db pg_dump --username postgres --format custom carservice >"$home/backups/unfinished"
mv "$home/backups/unfinished" "$backup"

echo "Starting $tag"
starting=$(date -u +%Y-%m-%dT%H:%M:%S)
# The API first. It still understands the web app of the release before, but a new web app may not work with an old API.
compose up --detach --wait --wait-timeout 180 db api
# Compose has been seen to succeed although the time was over.
if [[ $(docker inspect --format '{{.State.Health.Status}}' "$(compose ps --quiet api)") != healthy ]]; then
  echo "The API is not healthy after three minutes." >&2
  exit 1
fi
# Without waiting. The questions below are about nginx, and a backup that has to be made first may take minutes: the alert
# BackupMissing looks after that.
compose up --detach --remove-orphans

# The first certificate takes a moment, so this is patient.
echo "Asking https://$domain"
trust=(--proto '=https')
if [[ $directory == https://acme-staging-v02.api.letsencrypt.org[:/]* ]]; then
  echo "The certificate is not checked: it comes from the test address of Let's Encrypt, and no browser trusts it."
  trust+=(--insecure)
fi
for path in / /api/v1/health; do
  curl "${trust[@]}" --fail --silent --show-error --output /dev/null --max-time 10 \
    --retry 12 --retry-delay 5 --retry-all-errors "https://$domain$path"
done

version=$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.version"}}' "$images/carservice-api:$tag")
record "deployed ${version:-unknown}"
trap - EXIT
echo "$tag is running, version ${version:-unknown}."
if [[ -z $copies ]]; then
  echo "There are no copies of the backups elsewhere. If this server is lost, so are they. See docs/runbook.md."
fi
if [[ -z $alerts ]]; then echo "Nobody gets an email about an alert. See docs/runbook.md."; fi
if [[ -z $(setting ALERTS_HEARTBEAT_URL) ]]; then echo "Nobody notices if this whole server is gone. See docs/runbook.md."; fi
if [[ ${#wrong[@]} -gt 0 ]]; then printf '%s\n' "${wrong[@]}"; fi
# None of the others stops a deploy. One that has ended since "Starting" ends again and again.
compose ps --all --quiet | xargs docker inspect --format '{{.Name}} {{.State.Status}} {{.RestartCount}} {{.State.StartedAt}}' \
  | while read -r name state restarts started; do
    if [[ $state != running || ($restarts != 0 && $started > $starting) ]]; then
      echo "${name#/} does not keep running. To see why: docker logs --tail 20 ${name#/}"
    fi
  done

# Clean up, now that the release works. The last five backups of each kind stay, for 30 days at most. restore.sh makes
# the third kind, and backups.sh looks after its own. Of the images, the last two releases stay: an older one is
# downloaded again if someone needs it.
for kind in before again restore; do
  find "$home/backups" -name "*Z-$kind*.dump" | sort -r | tail -n +6 | while read -r old; do rm -- "$old"; done
done
for image in $(docker image ls --format '{{.Repository}}:{{.Tag}}' "$images/carservice-*"); do
  case $image in
    *:"$tag" | *:"$previous") ;;
    *) docker image rm "$image" >/dev/null || true ;;
  esac
done
