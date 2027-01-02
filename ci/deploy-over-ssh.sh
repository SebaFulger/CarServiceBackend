#!/usr/bin/env bash
# Copies the files of a release to a server and deploys it there: deploy-over-ssh.sh <tag>
# Needs what ssh.sh needs.
set -euo pipefail

tag=${1-}
if [[ ! $tag =~ ^r[0-9]+-[0-9]+$ ]]; then
  echo "A release is named like r42-1." >&2
  exit 2
fi
# shellcheck source=ci/ssh.sh
source "$(dirname "${BASH_SOURCE[0]}")/ssh.sh"

files=$(cd "$(dirname "${BASH_SOURCE[0]}")/../deploy" && pwd)
folder=/opt/carservice/releases/$tag

tar --create --gzip --directory "$files" . \
  | remote "mkdir -p $folder && tar --extract --gzip --preserve-permissions --directory $folder"
# The output goes through a file, so that a lost connection does not stop the deploy half way. It stays until the next one.
remote "rm -f /opt/carservice/releases/*/deploy.log; cd $folder; ./deploy.sh $tag </dev/null >deploy.log 2>&1; status=\$?; cat deploy.log; exit \$status"
