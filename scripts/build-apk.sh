#!/bin/bash
# Builds the signed app into dist/. The key's password comes from the Keychain and is never printed.
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(sed -n 's/^pi.version=//p' gradle.properties)
[ -f app/google-services.json ] || cp "$HOME/.config/pi-launcher/google-services.json" app/google-services.json
export PIL_KEYSTORE="$HOME/.config/pi-launcher/signing/pi-launcher.jks"
PIL_PW=$(security find-generic-password -a pi-launcher -s pi-launcher-signing -w); export PIL_PW
# The settings cache would keep the password on disk, so it is off for this build.
./gradlew -q --no-configuration-cache :app:assembleRelease
unset PIL_PW
mkdir -p dist
cp -f app/build/outputs/apk/release/app-release.apk "dist/pi-launcher-$version.apk"
cp -f "dist/pi-launcher-$version.apk" dist/pi-launcher-latest.apk
SDK="${ANDROID_HOME:-/Volumes/WorkStore/Development/Android/sdk}"
"$SDK/build-tools/37.0.0/apksigner" verify --print-certs "dist/pi-launcher-$version.apk" | grep -i 'SHA-256' | head -1
ls -l "dist/pi-launcher-$version.apk" | awk '{print $5, $9}'
