#!/usr/bin/env bash
# Looks for secrets, known vulnerabilities and mistakes in scripts and workflows.
#   scan.sh source <repository>   its commits, dependencies, scripts and workflows
#   scan.sh image <image>         everything inside an image
# Exceptions are in .gitleaksignore and .trivyignore.yaml of the repository, and for both images in the ones here.
set -euo pipefail

here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
run() { docker compose --file "$here/compose.yaml" run --rm --no-TTY "$@"; }
# A vulnerability without a fix counts as well.
trivy() {
  local kind=$1
  shift
  run trivy "$kind" --quiet --table-mode detailed --severity HIGH,CRITICAL --exit-code 1 \
    --ignorefile .trivyignore.yaml "$@"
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
  *)
    echo "Usage: scan.sh source <repository> | image <image>" >&2
    exit 2
    ;;
esac
