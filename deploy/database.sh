# shellcheck shell=bash
# How the scripts next to this one reach the database of their server. They read this file first, and then work in the
# folder of their release.

release=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)
home=$(cd "$release/../.." && pwd -P)
cd "$release" || exit 1

export RELEASE=${release##*/}
DEPLOY_USER=$(id -u):$(id -g)
export DEPLOY_USER
compose() { docker compose --env-file "$home/.env" "$@"; }
in_database() { compose exec -T db "$@"; }
sql() { in_database psql --username postgres --no-align --tuples-only --quiet --set ON_ERROR_STOP=1 "$@"; }

# Nobody else may replace the database or the API until this script ends.
work_alone() {
  exec 9>>"$home/releases.log"
  if ! flock --nonblock 9; then
    echo "A deploy or a restore is running." >&2
    exit 1
  fi
}

# Reads keys of files, one in each line, and has those deleted in 30 days that this database does not know. Prints how
# many. A key that is known or already waiting stays as it is, so this can be repeated.
discard_unknown_files() {
  {
    echo 'CREATE TEMPORARY TABLE stored (key text);'
    echo 'COPY stored FROM STDIN;'
    cat
    echo '\.'
    echo "SELECT schedule_unknown_objects(array_agg(key), now() + interval '30 days') FROM stored;"
  } | sql --dbname carservice --single-transaction
}
