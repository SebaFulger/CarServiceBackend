#!/usr/bin/env bash
# For a server that was lost with its database: discard-unknown-files.sh <list>. The list has the key of every file in
# the bucket, one in each line. Those that the restored database does not know are deleted in 30 days. See
# docs/runbook.md.
set -euo pipefail

if [[ $# -ne 1 || ! -f $1 ]]; then
  echo "Usage: discard-unknown-files.sh <list of all keys in the bucket>" >&2
  exit 2
fi
list=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")

# shellcheck source=deploy/database.sh
source "$(dirname "${BASH_SOURCE[0]}")/database.sh"
work_alone

id='[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}'
keys=$(tr -d '\r' <"$list" | grep -xE "$id/$id" | sort -u || true)
if [[ -z $keys ]]; then
  echo "This is not a list of our files. A line looks like <id of the shop>/<id of the file>." >&2
  exit 1
fi
# An empty database would take the files of all shops for unknown.
if [[ $(sql --dbname carservice --command "SELECT count(*) FROM shops") == 0 ]]; then
  echo "The database has no shops. First restore the backup." >&2
  exit 1
fi

unknown=$(discard_unknown_files <<<"$keys")
echo "Of $(wc -l <<<"$keys" | tr -d ' ') files the database did not know $unknown. They are deleted in 30 days."
