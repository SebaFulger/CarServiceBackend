#!/usr/bin/env bash
# Fails if a server has no backup of the last six hours, if none of those is elsewhere, or if the server does not answer.
# Without the settings for copies there is nothing elsewhere, and that is no failure.
# Needs what ssh.sh needs.
set -euo pipefail

# shellcheck source=ci/ssh.sh
source "$(dirname "${BASH_SOURCE[0]}")/ssh.sh"

missing() {
  local container=${PROJECT:-carservice}-$1-1
  echo "$2 $container says:" >&2
  remote "docker logs --tail 10 $container" >&2
  status=1
}
status=0
state=$(remote "docker inspect --format '{{.State.Status}} {{.State.Health.Status}}' ${PROJECT:-carservice}-backups-1")
if [[ $state != "running healthy" ]]; then missing backups "There is no new backup, and the container is $state."; fi
if ! remote "docker exec ${PROJECT:-carservice}-copies-1 /copies.sh check"; then missing copies "The last backup is not elsewhere."; fi
if [[ $status -eq 0 ]]; then echo "The last backup is there, and elsewhere if that is set up."; fi
exit "$status"
