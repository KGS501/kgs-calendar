#!/usr/bin/env bash
# Run on a disposable macOS runner with the testflight environment's signing secrets.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
[[ "$(uname -s)" == Darwin ]] || { echo 'TestFlight upload requires macOS and Xcode.' >&2; exit 1; }
: "${RUNNER_TEMP:?}" "${APPLE_TEAM_ID:?}" "${ASC_KEY_ID:?}" "${ASC_ISSUER_ID:?}"
: "${APPLE_DISTRIBUTION_P12_BASE64:?}" "${APPLE_PROFILE_BASE64:?}" "${APPLE_P12_PASSWORD:?}"
# APPLE_SHARE_PROFILE_BASE64 is optional: without it the share extension's profile comes from App Store Connect.
: "${ASC_PRIVATE_KEY:?}" "${KGS_BUILD_NUMBER:?}"
: "${ASC_APP_ID:?}" "${TESTFLIGHT_GROUP_ID:?}"

signing_dir=$(mktemp -d "$RUNNER_TEMP/kgs-signing.XXXXXX")
chmod 700 "$signing_dir"
keychain_path="$signing_dir/signing.keychain-db"
installed_profiles=()
cleanup() {
  security delete-keychain "$keychain_path" >/dev/null 2>&1 || true
  # bash 3.2 (macOS) treats an empty array as unset under set -u.
  for path in ${installed_profiles[@]+"${installed_profiles[@]}"}; do rm -f "$path"; done
  rm -rf "$signing_dir"
}
trap cleanup EXIT

python3 tools/ios/package_app.py prepare "$signing_dir"
mkdir -p "$RUNNER_TEMP/kgs-testflight"
chmod 700 "$RUNNER_TEMP/kgs-testflight"
export ASC_KEY_PATH="$signing_dir/private_keys/AuthKey_${ASC_KEY_ID}.p8"
# Verify the credentials actually supplied by CI before spending time compiling.
python3 tools/ios/app_store.py verify-access --app-id "$ASC_APP_ID" \
  --group-id "$TESTFLIGHT_GROUP_ID" 2>&1 | tee "$RUNNER_TEMP/kgs-testflight/access.log"
# list-providers requires account/password authentication in current altool.
# list-apps supports the same team API key used for the upload.
API_PRIVATE_KEYS_DIR="$signing_dir/private_keys" xcrun altool --list-apps \
  --apiKey "$ASC_KEY_ID" --apiIssuer "$ASC_ISSUER_ID" --output-format json \
  > "$RUNNER_TEMP/kgs-testflight/uploader-auth.log" 2>&1
echo 'Verified Apple upload authentication.'
setting() { python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]])' "$signing_dir/settings.json" "$1"; }
profile_uuid=$(setting uuid)
profile_name=$(setting profile_name)
share_profile_uuid=$(setting share_uuid)
share_profile_name=$(setting share_profile_name)
keychain_password=$(openssl rand -base64 32)
security create-keychain -p "$keychain_password" "$keychain_path"
security set-keychain-settings -lut 21600 "$keychain_path"
security unlock-keychain -p "$keychain_password" "$keychain_path"
security import "$signing_dir/distribution.p12" -k "$keychain_path" -P "$APPLE_P12_PASSWORD" \
  -T /usr/bin/codesign -T /usr/bin/security
apple_wwdr_g3_sha256="dcf21878c77f4198e4b4614f03d696d89c66c66008d4244e1b99161aac91601f"
curl --proto '=https' --tlsv1.2 --fail --silent --show-error \
  https://www.apple.com/certificateauthority/AppleWWDRCAG3.cer \
  -o "$signing_dir/AppleWWDRCAG3.cer"
actual_wwdr_sha256=$(shasum -a 256 "$signing_dir/AppleWWDRCAG3.cer" | awk '{print $1}')
if [[ "$actual_wwdr_sha256" != "$apple_wwdr_g3_sha256" ]]; then
  echo "AppleWWDRCAG3.cer SHA-256 mismatch: expected $apple_wwdr_g3_sha256, got $actual_wwdr_sha256" >&2
  exit 1
fi
security import "$signing_dir/AppleWWDRCAG3.cer" -k "$keychain_path"
security set-key-partition-list -S apple-tool:,apple:,codesign: -s -k "$keychain_password" "$keychain_path" >/dev/null
security list-keychains -d user -s "$keychain_path"

# Xcode 16+ uses the Developer directory; retain compatibility with the older location.
install_profile() {
  local source=$1 uuid=$2 directory
  for directory in "$HOME/Library/Developer/Xcode/UserData/Provisioning Profiles" \
      "$HOME/Library/MobileDevice/Provisioning Profiles"; do
    mkdir -p "$directory"
    cp "$source" "$directory/$uuid.mobileprovision"
    installed_profiles+=("$directory/$uuid.mobileprovision")
  done
}
install_profile "$signing_dir/profile.mobileprovision" "$profile_uuid"
install_profile "$signing_dir/share-profile.mobileprovision" "$share_profile_uuid"
unset APPLE_DISTRIBUTION_P12_BASE64 APPLE_PROFILE_BASE64 APPLE_SHARE_PROFILE_BASE64 APPLE_P12_PASSWORD \
  ASC_PRIVATE_KEY keychain_password

archive_path="$RUNNER_TEMP/kgs-testflight/KgsCalendar.xcarchive"
xcodebuild -project iosApp/KgsCalendar.xcodeproj -scheme KgsCalendar \
  -configuration Release -sdk iphoneos -destination 'generic/platform=iOS' \
  -archivePath "$archive_path" -derivedDataPath "$RUNNER_TEMP/kgs-derived" -jobs 1 \
  DEVELOPMENT_TEAM="$APPLE_TEAM_ID" CODE_SIGN_STYLE=Manual \
  CODE_SIGN_IDENTITY='Apple Distribution' \
  KGS_APP_PROFILE_SPECIFIER="$profile_name" KGS_SHARE_PROFILE_SPECIFIER="$share_profile_name" \
  CURRENT_PROJECT_VERSION="$KGS_BUILD_NUMBER" \
  archive 2>&1 | tee "$RUNNER_TEMP/kgs-testflight/archive.log"
python3 tools/ios/package_app.py validate "$archive_path" --build-number "$KGS_BUILD_NUMBER"
codesign --verify --strict "$archive_path/Products/Applications/KgsCalendar.app/PlugIns/KgsShare.appex"
codesign --verify --strict "$archive_path/Products/Applications/KgsCalendar.app"

# Export using the installed signing identity. Xcode's account-based upload path
# rejected an otherwise valid team key; use Apple's dedicated uploader instead.
xcodebuild -exportArchive -archivePath "$archive_path" \
  -exportPath "$RUNNER_TEMP/kgs-testflight/export" -exportOptionsPlist "$signing_dir/ExportOptions.plist" \
  2>&1 | tee "$RUNNER_TEMP/kgs-testflight/export.log"

ipa_path="$RUNNER_TEMP/kgs-testflight/export/KgsCalendar.ipa"
[[ -f "$ipa_path" ]] || { echo 'Export did not produce KgsCalendar.ipa.' >&2; exit 1; }
API_PRIVATE_KEYS_DIR="$signing_dir/private_keys" xcrun altool --upload-app -f "$ipa_path" -t ios \
  --apiKey "$ASC_KEY_ID" --apiIssuer "$ASC_ISSUER_ID" 2>&1 | tee "$RUNNER_TEMP/kgs-testflight/upload.log"
