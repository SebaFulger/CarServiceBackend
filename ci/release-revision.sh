#!/usr/bin/env bash
# Prints the commit a release was built from, or fails if it does not exist: release-revision.sh <registry/owner> <tag>
set -euo pipefail

if [[ ! ${2-} =~ ^r[0-9]+-[0-9]+$ ]]; then
  echo "A release is named like r42-1." >&2
  exit 2
fi
for app in api web; do
  if ! docker buildx imagetools inspect "$1/carservice-$app:$2" >/dev/null; then
    echo "The release $2 does not exist: carservice-$app is missing." >&2
    exit 1
  fi
done
revision=$(docker buildx imagetools inspect "$1/carservice-api:$2" \
  --format '{{index .Image.Config.Labels "org.opencontainers.image.revision"}}')
if [[ ! $revision =~ ^[0-9a-f]{40}$ ]]; then
  echo "The release $2 does not say which commit it was built from." >&2
  exit 1
fi
echo "$revision"
