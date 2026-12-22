#!/usr/bin/env bash
# Fails if the built app asks for any permission that is not listed here.
# Libraries can add permissions silently, so this checks the finished APK, not our manifest.
set -euo pipefail
allowed='android.permission.ACCESS_NETWORK_STATE
android.permission.FOREGROUND_SERVICE
android.permission.FOREGROUND_SERVICE_SPECIAL_USE
android.permission.INTERNET
android.permission.POST_NOTIFICATIONS
android.permission.USE_BIOMETRIC
android.permission.WRITE_SECURE_SETTINGS'
aapt="$(find "$ANDROID_HOME/build-tools" -name 'aapt2' -o -name 'aapt2.exe' | sort -V | tail -1)"
# AndroidX adds one private permission named after the app itself. It gives no access to anything.
actual="$("$aapt" dump badging "$1" | sed -nE "s/^uses-permission(-sdk-23)?: name='([^']+)'.*/\2/p" \
  | grep -vE '^dev\.kihi\.phonegate(\.debug)?\.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION$' | sort -u)"
[ -n "$actual" ] || { echo "Could not read permissions from $1"; exit 1; }
if ! diff <(echo "$allowed") <(echo "$actual"); then
  echo "The app's permissions do not match the allowed list above."
  exit 1
fi
echo "Permissions are exactly the allowed list."
