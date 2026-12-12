#!/usr/bin/env bash
# TCL clears SYSTEM_ALERT_WINDOW (and the TCL "background popup" switch) on every boot.
# Re-grant it as soon as the TV is reachable over ADB, so CastService can pop the UI
# when a phone casts from the launcher.
ADB=/usr/bin/adb
SERIAL="${ANDROID_SERIAL:-}"
if [[ -z "$SERIAL" && -r "$(dirname "$0")/.tv-serial" ]]; then
  read -r SERIAL < "$(dirname "$0")/.tv-serial"
fi
if [[ -z "$SERIAL" ]]; then
  echo "Set ANDROID_SERIAL to the target TV's adb serial." >&2
  exit 1
fi
PKG="com.mz.castfit"

while true; do
  if "$ADB" devices | awk -v target="$SERIAL" '$1 == target && $2 == "device" {found=1} END {exit !found}'; then
    STATE=$("$ADB" -s "$SERIAL" shell appops get "$PKG" SYSTEM_ALERT_WINDOW 2>/dev/null)
    if ! printf '%s' "$STATE" | grep -q "allow"; then
      "$ADB" -s "$SERIAL" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1
      echo "$(date '+%F %T') re-granted SYSTEM_ALERT_WINDOW for $PKG"
    fi
  fi
  sleep 5
done
