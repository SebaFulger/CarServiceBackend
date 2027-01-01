#!/usr/bin/env bash
# A file with a virus is refused by a real ClamAV, and without a scanner or a storage no file gets in. This starts the API
# again, which throws its log away, so it comes after logs.sh.
set -euo pipefail
# shellcheck source=ci/check/tools.sh
source ci/check/tools.sh

api_with_scanner() {
  SCANNER=$1 compose --file ci/check/scanner.yaml up --detach --wait --no-deps api >/dev/null 2>&1 || fail "the API does not start with APP_SCANNER=$1"
  # nginx asks Docker for the new address after ten seconds.
  for _ in $(seq 30); do
    if [[ $(ask "$SITE/api/v1/auth/csrf") == 204 ]]; then break; fi
    sleep 0.5
  done
  expect_status 200 "sign in" send "$SITE/api/v1/auth/login" --data '{"email":"owner@nord.test","password":"cheie-dinamometrica"}'
  signed_in=(--header "Authorization: Bearer $(sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p' "$ANSWERS/body")")
  expect_status 200 "a vehicle" ask "$SITE/api/v1/vehicles?size=1" "${signed_in[@]}"
  vehicle=$(grep -oE '"id":"[^"]+"' "$ANSWERS/body" | sed -n '1s/.*:"\(.*\)"/\1/p')
}
# The API waits ten seconds for a scanner that does not answer, and ten for the storage.
upload() {
  ask --max-time 25 "${signed_in[@]}" --header 'Content-Type: application/pdf' --data-binary "@$1" \
    "$SITE/api/v1/uploads/attachments?vehicleId=$vehicle&fileName=Zmarkscan.pdf"
}
files() {
  expect_status 200 "the files of the vehicle" ask "$SITE/api/v1/attachments?vehicleId=$vehicle" "${signed_in[@]}"
  sed -n 's/.*"totalItems":\([0-9]*\).*/\1/p' "$ANSWERS/body"
}
pdf() { printf '%%PDF-1.7\n1 0 obj<</Type/Catalog>>endobj\n2 0 obj<</Length %d>>stream\n%s\nendstream endobj\ntrailer<</Root 1 0 R>>\n%%%%EOF\n' "${#1}" "$1"; }

# The test file that every scanner knows, in two parts, so that no scanner objects to this script.
part="X5O!P%@AP[4\\PZX54(P^)7CC)7}\$EICAR-STANDARD-"
pdf "${part}ANTIVIRUS-TEST-FILE!\$H+H*" >"$ANSWERS/virus.pdf"
pdf "An invoice" >"$ANSWERS/clean.pdf"

# Its image is the only one that is fetched in the middle of the checks, and a registry does not always answer.
for _ in 1 2 3; do
  if compose --profile scanner pull --quiet --policy missing scanner >"$ANSWERS/scanner" 2>&1; then break; fi
  sleep 10
done
compose --profile scanner up --detach --wait --wait-timeout 180 scanner >>"$ANSWERS/scanner" 2>&1 \
  || fail "ClamAV does not start: $(tail -n 5 "$ANSWERS/scanner")"
api_with_scanner clamav
before=$(files)
expect_status 400 "a file with a virus" upload "$ANSWERS/virus.pdf"
expect_code "a file with a virus" FILE_NOT_ACCEPTED
[[ $(files) == "$before" ]] || fail "a file with a virus is in the list"
expect_status 201 "a clean file" upload "$ANSWERS/clean.pdf"
[[ $(files) == $((before + 1)) ]] || fail "a clean file is not in the list"
peak=$(($(compose exec -T scanner cat /sys/fs/cgroup/memory.peak) / 1048576))
ok "ClamAV refuses a file with a virus, and needs $peak MB here"

compose --profile scanner stop --timeout 5 scanner >/dev/null 2>&1
expect_status 503 "a file while the scanner is gone" upload "$ANSWERS/clean.pdf"
expect_code "a file while the scanner is gone" UPLOADS_UNAVAILABLE
expect_status 200 "the rest while the scanner is gone" ask "$SITE/api/v1/vehicles" "${signed_in[@]}"
api_with_scanner ""
expect_status 503 "a file without the setting for a scanner" upload "$ANSWERS/clean.pdf"
expect_code "a file without the setting for a scanner" UPLOADS_UNAVAILABLE
[[ $(files) == $((before + 1)) ]] || fail "a file that nobody has scanned is in the list"
api_with_scanner none
compose stop --timeout 5 storage >/dev/null 2>&1
expect_status 503 "a file while the storage is gone" upload "$ANSWERS/clean.pdf"
expect_code "a file while the storage is gone" UPLOADS_UNAVAILABLE
[[ $(files) == $((before + 1)) ]] || fail "a file that is not stored is in the list"
compose up --detach --no-deps --no-recreate --wait storage >/dev/null 2>&1
compose logs --no-color api >"$ANSWERS/logs" 2>&1
if grep -q Zmarkscan "$ANSWERS/logs"; then fail "the log of the API has the name of a file"; fi
ok "without a scanner or a storage no file gets in, and the rest works"
