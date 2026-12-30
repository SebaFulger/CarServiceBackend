#!/usr/bin/env bash
# Fails unless a server runs a release: require-running-release.sh <origin, such as https://carservice.example> <tag>
# An app is built only from what its server runs, so that the server is never the older one of the two (ADR 0020).
set -euo pipefail

page=$(curl --fail --silent --show-error --max-time 10 "$1/") || { echo "$1 does not answer." >&2; exit 1; }
running=$(sed -n 's/.*data-release="\([^"]*\)".*/\1/p' <<<"$page")
if [[ $running != "$2" ]]; then
  echo "$1 runs ${running:-something without a name}, not $2. Deploy $2 there first, or build the app from what runs." >&2
  exit 1
fi
echo "$1 runs $2."
