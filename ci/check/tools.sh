# shellcheck shell=bash
# How the files in this folder ask and what they expect. check.sh gives them PROJECT, SITE, ANSWERS and the ports, and
# starts them in the main folder of the repository.

compose() {
  RELEASE=r1-1 docker compose --project-name "$PROJECT" --env-file "$ANSWERS/server/.env" \
    --file compose.yaml --file ci/check/compose.yaml "$@"
}
# The stack of a server, next to the one above. The scripts of deploy/ find it through the same two variables.
on_server() {
  REPOSITORY=$PWD COMPOSE_PROJECT_NAME=$PROJECT-server \
    COMPOSE_FILE=$ANSWERS/server/releases/r1-1/compose.yaml:$PWD/ci/check/server.yaml "$@"
}
server() { RELEASE=r1-1 on_server docker compose --env-file "$ANSWERS/server/.env" "$@"; }
# elsewhere <access key> <secret> <argument of curl>...: asks the storage for copies, and prints the answer and its status.
elsewhere() {
  server run --rm --no-deps --no-TTY --entrypoint curl --volume "$ANSWERS:/answers:ro" copies --silent --max-time 20 \
    --aws-sigv4 aws:amz:us-east-1:s3 --user "$1:$2" --write-out '%{http_code}' "${@:3}" 2>/dev/null
}
as_owner() { elsewhere owner "$COPIES_KEY-of-the-owner" "$@"; }
ok() { echo "ok      $1"; }
fail() { echo "FAILED  $1" >&2; exit 1; }

attack() {
  compose run --rm --no-TTY --quiet-pull attacker "$@" 2>"$ANSWERS/attack" \
    || { cat "$ANSWERS/attack" >&2; fail "the client for the attack '$1' did not run"; }
}

# Leaves the headers in $ANSWERS/head, the body in $ANSWERS/body, and prints the status.
ask() { curl --silent --max-time 10 --path-as-is --dump-header "$ANSWERS/head" --output "$ANSWERS/body" --write-out '%{http_code}' "$@"; }
send() { ask --header 'Content-Type: application/json' "$@"; }

expect_status() {
  local expected=$1 what=$2 status
  shift 2
  status=$("$@") || fail "$what: no answer"
  [[ $status == "$expected" ]] || fail "$what: $status instead of $expected"
}

# Once, whatever the case of the name: HTTP/2 writes it in small letters.
expect_header() {
  local what=$1 name=$2 expected=$3 found
  found=$(tr -d '\r' <"$ANSWERS/head" | grep -i "^$name:" | cut -d ' ' -f 2- || true)
  [[ $found == "$expected" ]] || fail "$what: expected one '$name: $expected', got '$found'"
}

expect_code() { grep -q "\"code\":\"$2\"" "$ANSWERS/body" || fail "$1: not the error body with $2"; }

nonce() { sed -n "s/.*'nonce-\([0-9a-f]*\)'.*/\1/p" "$ANSWERS/head"; }

# The second argument is where files may come from, the third where error reports may go, each after a space.
expect_security_headers() {
  local what=$1 files=${2-" http://localhost:$STORAGE_PORT"} reports=${3-}
  expect_header "$what" Content-Security-Policy "default-src 'none'; script-src 'self'; style-src 'self' 'nonce-$(nonce)'; img-src 'self'$files; font-src 'self'; connect-src 'self'$reports; base-uri 'self'; form-action 'self'; frame-ancestors 'none'"
  expect_header "$what" X-Content-Type-Options nosniff
  expect_header "$what" Referrer-Policy same-origin
  expect_header "$what" Permissions-Policy "camera=(), microphone=(), geolocation=()"
  expect_header "$what" Cross-Origin-Opener-Policy same-origin
  [[ $(grep -ci '^Cache-Control:' "$ANSWERS/head") == 1 ]] || fail "$what: not exactly one Cache-Control"
  if grep -qiE '^(X-Frame-Options|X-XSS-Protection|Server: nginx/)' "$ANSWERS/head"; then
    fail "$what: a header that should not be there"
  fi
}

# Asks the API once a second for ten seconds, like somebody else during an attack, and prints the slowest answer.
slowest_answer() {
  local answer slowest=0
  for _ in $(seq 10); do
    answer=$(curl --silent --max-time 10 --output /dev/null --write-out '%{http_code} %{time_total}' "$@") || true
    [[ $answer == 204\ * ]] || fail "somebody else got '$answer' during the attack"
    slowest=$(printf '%s\n%s\n' "$slowest" "${answer#* }" | sort -g | tail -n 1)
    sleep 1
  done
  awk -v slowest="$slowest" 'BEGIN { exit slowest >= 1 }' || fail "somebody else waited $slowest s during the attack"
  echo "$slowest"
}
