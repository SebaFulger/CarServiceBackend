#!/usr/bin/env bash
# Fails if openapi.yaml would break the oldest phone app that is let in (ADR 0020). openapi-oldest-app.yaml is the
# contract of the release that this app was built from, and docs/runbook.md says when it is copied and replaced.
# A rule that only a description tells is not compared.
set -euo pipefail

SOURCE=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
export SOURCE
oldest=openapi-oldest-app.yaml

if [[ ! -e $SOURCE/$oldest ]]; then
  deleted=$(git -C "$SOURCE" log --max-count=1 --format=%h -- "$oldest")
  if [[ -n $deleted ]]; then
    echo "$oldest is gone since $deleted, but the apps in the stores are not. Bring it back." >&2
    exit 1
  fi
  echo "Nothing to compare: $oldest comes with the first app in a store."
  exit 0
fi
# Everything would fit it.
if [[ ! -s $SOURCE/$oldest ]]; then
  echo "$oldest is empty." >&2
  exit 1
fi

# oasdiff takes no comments in this file, so they are left out on the way.
grep '^[a-z]' "$SOURCE/ci/oldest-app-levels.txt" |
  docker compose --file "$SOURCE/ci/compose.yaml" run --rm --no-TTY oasdiff breaking \
    --severity-levels /dev/stdin --fail-on WARN "$oldest" openapi.yaml || {
  echo "A change listed here would break the oldest app that is let in. See docs/runbook.md, \"The contract of the oldest app\"." >&2
  exit 1
}
echo "The oldest app that is let in can use openapi.yaml."
