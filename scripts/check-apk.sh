#!/usr/bin/env bash
set -euo pipefail
if [[ $# -ne 1 ]]; then echo "Usage: $0 <apk>"; exit 2; fi
: "${ANDROID_HOME:?ANDROID_HOME must point to Android SDK}"
bt="$ANDROID_HOME/build-tools/35.0.0"
"$bt/zipalign" -c -v 4 "$1"
"$bt/apksigner" verify --verbose --print-certs "$1"
"$bt/aapt" dump badging "$1" | head -30
