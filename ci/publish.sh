#!/usr/bin/env bash
# Publishes the two images that ci/check.sh has just tested, as one release: publish.sh <registry/owner> <tag>
set -euo pipefail

for app in api web; do
  docker image tag "carservice-check-$app" "$1/carservice-$app:$2"
done
for app in api web; do
  docker image push --quiet "$1/carservice-$app:$2"
done
