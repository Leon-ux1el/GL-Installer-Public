#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
./scripts/verify.sh
: "${GRADLE_BIN:=gradle}"
"$GRADLE_BIN" --no-daemon --stacktrace :app:assembleDebug
if [[ -n "${GL_KEYSTORE_FILE:-}" && -n "${GL_STORE_PASSWORD:-}" && -n "${GL_KEY_ALIAS:-}" && -n "${GL_KEY_PASSWORD:-}" ]]; then
    "$GRADLE_BIN" --no-daemon --stacktrace :app:assembleRelease
    cp app/build/outputs/apk/release/app-release.apk GL_Installer_1.0.2.apk
    echo "Release signed: $(pwd)/GL_Installer_1.0.2.apk"
else
    echo 'DEBUG APK built. For 1.0.1 upgrades configure original signing credentials and run again.'
fi
