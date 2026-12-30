#!/usr/bin/env bash
# Signs an archive for TestFlight and the App Store: sign-ios.sh <archive.tar.gz> <its SHA-256> <folder for the .ipa>
# APPLE_TEAM is the Team ID. APPLE_API_KEY, APPLE_API_KEY_ID and APPLE_API_ISSUER are a key of App Store Connect with the
# role Admin, with which Xcode makes the certificate and the profile by itself. docs/runbook.md says where to get them.
set -euo pipefail

archive=$1 expected=$2 out=$3
: "${APPLE_TEAM:?}" "${APPLE_API_KEY:?}" "${APPLE_API_KEY_ID:?}" "${APPLE_API_ISSUER:?}"
if [[ $(shasum -a 256 "$archive" | cut -d ' ' -f 1) != "$expected" ]]; then
  echo "$archive is not the file that was built." >&2
  exit 1
fi
folder=$(mktemp -d)
trap 'rm -rf "$folder"' EXIT
chmod 700 "$folder"
printf '%s\n' "$APPLE_API_KEY" >"$folder/key.p8"
tar -xzf "$archive" -C "$folder"
cat >"$folder/options.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>method</key><string>app-store-connect</string>
  <key>destination</key><string>export</string>
  <key>signingStyle</key><string>automatic</string>
  <key>teamID</key><string>$APPLE_TEAM</string>
  <key>manageAppVersionAndBuildNumber</key><false/>
</dict></plist>
PLIST
xcodebuild -exportArchive -archivePath "$folder/CarService.xcarchive" -exportPath "$out" \
  -exportOptionsPlist "$folder/options.plist" -allowProvisioningUpdates \
  -authenticationKeyPath "$folder/key.p8" -authenticationKeyID "$APPLE_API_KEY_ID" -authenticationKeyIssuerID "$APPLE_API_ISSUER"
