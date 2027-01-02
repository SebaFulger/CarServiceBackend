#!/usr/bin/env bash
# Publishes the three images that ci/check.sh has tested, as one release:
#   publish.sh <file from docker image save> <its SHA-256> <registry/owner> <tag>
set -euo pipefail

file=$1 expected=$2 registry=$3 tag=$4
if [[ $(sha256sum "$file" | cut -d ' ' -f 1) != "$expected" ]]; then
  echo "$file is not the file that was tested." >&2
  exit 1
fi
docker image load --quiet --input "$file"
for app in api web backups; do
  docker image tag "carservice-check-$app" "$registry/carservice-$app:$tag"
done
for app in api web backups; do
  docker image push --quiet "$registry/carservice-$app:$tag"
done
