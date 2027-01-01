#!/usr/bin/env bash
# Fails if a server has no backup of last night, if nobody makes them, or if the server does not answer.
# Needs what ssh.sh needs.
set -euo pipefail

# shellcheck source=ci/ssh.sh
source "$(dirname "${BASH_SOURCE[0]}")/ssh.sh"

container=${PROJECT:-carservice}-backups-1
state=$(remote "docker inspect --format '{{.State.Status}} {{.State.Health.Status}}' $container")
if [[ $state != "running healthy" ]]; then
  echo "There is no backup of last night. $container is $state and says:" >&2
  remote "docker logs --tail 10 $container" >&2
  exit 1
fi
echo "Last night's backup is there."
