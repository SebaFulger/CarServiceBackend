#!/usr/bin/env bash
# Copies the files of a release to a server and deploys it there: deploy-over-ssh.sh <tag>
# SSH_TARGET is user@host, SSH_KEY the private key, SSH_KNOWN_HOSTS the known_hosts lines of the server.
set -euo pipefail

tag=${1-}
if [[ ! $tag =~ ^r[0-9]+-[0-9]+$ ]]; then
  echo "A release is named like r42-1." >&2
  exit 2
fi
: "${SSH_TARGET:?is not set, see docs/runbook.md}"
: "${SSH_KEY:?is not set, see docs/runbook.md}"
: "${SSH_KNOWN_HOSTS:?is not set, see docs/runbook.md}"

files=$(cd "$(dirname "${BASH_SOURCE[0]}")/../deploy" && pwd)
folder=/opt/carservice/releases/$tag
secrets=$(mktemp -d)
trap 'rm -rf "$secrets"' EXIT
(umask 077 && printf '%s\n' "$SSH_KEY" >"$secrets/key")
printf '%s\n' "$SSH_KNOWN_HOSTS" >"$secrets/known_hosts"

remote() {
  ssh -i "$secrets/key" -o IdentitiesOnly=yes -o BatchMode=yes -o ServerAliveInterval=15 \
    -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$secrets/known_hosts" "$SSH_TARGET" "$@"
}

tar --create --gzip --directory "$files" . \
  | remote "mkdir -p $folder && tar --extract --gzip --preserve-permissions --directory $folder"
# The output goes through a file, so that a lost connection does not stop the deploy half way.
remote "cd $folder; ./deploy.sh $tag </dev/null >deploy.log 2>&1; status=\$?; cat deploy.log; exit \$status"
