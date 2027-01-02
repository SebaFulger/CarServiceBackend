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
    echo "The deploy of $tag failed. The containers and the last lines of their logs:" >&2
    compose ps --all >&2 || true
    compose logs --no-color --tail 15 web api db >&2 || true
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
# Copies elsewhere need all of these, and half of them would look as if there were some.
missing=
given=
for name in BACKUP_PUBLIC_KEY COPIES_ENDPOINT COPIES_REGION COPIES_BUCKET COPIES_ACCESS_KEY COPIES_SECRET_KEY; do
  if [[ -n $(setting "$name") ]]; then given+=" $name"; else missing+=" $name"; fi
done
if [[ -n $given && -n $missing ]]; then
  echo "For copies of the backups elsewhere these are missing in $home/.env:$missing. All six, or none." >&2
  exit 1
elif [[ -n $given && ! "$(setting BACKUP_PUBLIC_KEY) $(setting COPIES_ENDPOINT)" =~ ^age1[0-9a-z]+\ https://[^/]+/?$ ]]; then
  echo "BACKUP_PUBLIC_KEY in $home/.env has to begin with age1, and COPIES_ENDPOINT has to be https:// and a name." >&2
  exit 1
fi
domain=$(setting SITE_DOMAIN)
images=$(setting IMAGES)
directory=$(setting ACME_DIRECTORY)

echo "Downloading $tag"
compose pull --quiet --policy missing

changed=yes
# Outside of the release, because Docker would replace the database container if this path changed.
mkdir -p "$home/db" "$home/backups" "$home/outgoing"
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
# The API first. It still understands the web app of the release before, but a new web app may not work with an old API.
compose up --detach --wait --wait-timeout 180 db api
compose up --detach --wait --wait-timeout 60 --remove-orphans

# The first certificate takes a moment, so this is patient.
echo "Asking https://$domain"
trust=()
if [[ $directory == https://acme-staging-v02.api.letsencrypt.org[:/]* ]]; then
  echo "The certificate is not checked: it comes from the test address of Let's Encrypt, and no browser trusts it."
  trust=(--insecure)
fi
for path in / /api/v1/auth/csrf; do
  curl "${trust[@]}" --fail --silent --show-error --output /dev/null --max-time 10 \
    --retry 12 --retry-delay 5 --retry-all-errors "https://$domain$path"
done

version=$(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.version"}}' "$images/carservice-api:$tag")
record "deployed ${version:-unknown}"
trap - EXIT
echo "$tag is running, version ${version:-unknown}."
if [[ -z $given ]]; then
  echo "There are no copies of the backups elsewhere. If this server is lost, so are they. See docs/runbook.md."
fi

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
