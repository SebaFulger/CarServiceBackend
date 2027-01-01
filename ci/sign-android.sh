#!/usr/bin/env bash
# Signs a bundle for Google Play: sign-android.sh <bundle> <its SHA-256> <signed bundle>
# KEYSTORE is a PKCS #12 file in Base64 with the key `upload`, and KEYSTORE_PASSWORD opens it. docs/runbook.md makes both.
set -euo pipefail

bundle=$1 expected=$2 signed=$3
: "${KEYSTORE:?}" "${KEYSTORE_PASSWORD:?}"
if [[ $(openssl dgst -sha256 -r "$bundle" | cut -d ' ' -f 1) != "$expected" ]]; then
  echo "$bundle is not the file that was built." >&2
  exit 1
fi
folder=$(mktemp -d)
trap 'rm -rf "$folder"' EXIT
chmod 700 "$folder"
openssl base64 -d -A <<<"$KEYSTORE" >"$folder/upload.p12"
jarsigner -keystore "$folder/upload.p12" -storetype PKCS12 -storepass:env KEYSTORE_PASSWORD \
  -sigalg SHA256withRSA -digestalg SHA-256 -signedjar "$signed" "$bundle" upload >"$folder/log" || { cat "$folder/log" >&2; exit 1; }
# It also exits with 0 for a file without a signature.
[[ $(jarsigner -verify "$signed") == *'jar verified.'* ]] || { echo "$signed has no valid signature." >&2; exit 1; }
echo "$signed is signed with the key that Google Play knows by this fingerprint:"
keytool -list -v -keystore "$folder/upload.p12" -storepass:env KEYSTORE_PASSWORD -alias upload | sed -n 's/.*SHA256: */  /p'
