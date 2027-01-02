#!/usr/bin/env bash
# Looks for secrets, known vulnerabilities and mistakes in scripts and workflows.
#   scan.sh source <repository>   its commits, dependencies, scripts and workflows
#   scan.sh image <image>         everything inside an image
#   scan.sh services [<commit>]   the images on a server that others make. With a commit only those that it does not have
# Exceptions are in .gitleaksignore and .trivyignore.yaml of the repository, and for our three images in the ones here. Those for the
# images of others are in ci/services.trivyignore.yaml, so that they never hide something in ours.
set -euo pipefail

here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
run() { docker compose --file "$here/compose.yaml" run --rm --no-TTY "$@"; }
# In our own images a vulnerability without a fix counts as well.
trivy() {
  local kind=$1
  shift
  run trivy "$kind" --quiet --table-mode detailed --severity HIGH,CRITICAL --exit-code 1 \
    --ignorefile .trivyignore.yaml "$@" || return
  echo "Trivy found nothing in $kind."
}

# Every exception needs a reason and an end within 90 days. Trivy itself ends it on that day.
check_exceptions() {
  local latest
  latest=$(date -u -d '+90 days' +%F 2>/dev/null || date -u -v+90d +%F)
  awk -v latest="$latest" '
    function check() {
      if (id != "" && (!reason || end == "" || end > latest)) {
        print id ": needs a statement and an expired_at not later than " latest
        bad = 1
      }
    }
    { gsub(/["\047]/, "") }
    /^ *- id:/ { check(); id = $3; reason = 0; end = "" }
    /^ *statement: *[^ ]/ { reason = 1 }
    /^ *expired_at:/ { end = $2 }
    END { check(); exit bad }' "$1"
}

case ${1-} in
  source)
    SOURCE=$(cd "$2" && pwd)
    export SOURCE
    check_exceptions "$SOURCE/.trivyignore.yaml"
    check_exceptions "$here/services.trivyignore.yaml"
    run gitleaks git --no-banner --redact .
    # Not pom.xml: Trivy would ask Maven Central for every library and is soon refused. The scan of the image has
    # the libraries that we ship.
    trivy filesystem --scanners vuln,misconfig --skip-files pom.xml .
    run actionlint
    list=$(git -C "$SOURCE" ls-files '*.sh')
    scripts=()
    while IFS= read -r script; do scripts+=("$script"); done <<<"$list"
    run shellcheck --external-sources "${scripts[@]}"
    ;;
  image)
    SOURCE=$(mktemp -d)
    export SOURCE
    trap 'rm -rf "$SOURCE"' EXIT
    cp "$here/../.trivyignore.yaml" "$SOURCE"
    docker image save --output "$SOURCE/image.tar" "$2"
    # The packages of Alpine and the Java libraries. Trivy knows nothing about nginx itself and the Java runtime.
    trivy image --scanners vuln --input image.tar
    ;;
  services)
    SOURCE=$(mktemp -d)
    export SOURCE
    trap 'rm -rf "$SOURCE"' EXIT
    cp "$here/services.trivyignore.yaml" "$SOURCE/.trivyignore.yaml"
    check_exceptions "$SOURCE/.trivyignore.yaml"
    services() { sed -nE '/\$\{IMAGES/!s/^ *image: *//p' | sort -u; }
    images=$(services <"$here/../deploy/compose.yaml")
    if [[ -n ${2-} ]]; then
      git -C "$here/.." rev-parse --verify --quiet "$2^{commit}" >/dev/null || { echo "There is no commit $2." >&2; exit 1; }
      # Nothing, if that commit had no servers yet.
      before=$(git -C "$here/.." show "$2:deploy/compose.yaml" 2>/dev/null || true)
      images=$(comm -23 <(echo "$images") <(services <<<"$before"))
      if [[ -z $images ]]; then
        echo "$2 has the same images of others."
        exit
      fi
    fi
    status=0
    while IFS= read -r image; do
      echo "--- $image"
      # Only what has a repair, because for the rest nobody can do anything. And what the servers run, also on a Mac.
      # gosu is in the image of PostgreSQL and is built with an old Go for years. It only changes the user before the database
      # starts, and reads nothing from a network.
      trivy image --scanners vuln --ignore-unfixed --platform linux/amd64 --skip-files usr/local/bin/gosu "$image" </dev/null || status=1
    done <<<"$images"
    exit "$status"
    ;;
  *)
    echo "Usage: scan.sh source <repository> | image <image> | services [<commit>]" >&2
    exit 2
    ;;
esac
