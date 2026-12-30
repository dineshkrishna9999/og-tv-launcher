#!/usr/bin/env bash
# Install or update OG Launcher on a TV: APK, media, Continue watching permission and screensaver.
# It never disables or removes another app.
#
# Usage: ./install-tv.sh <tv_ip> [media_dir]
set -euo pipefail

TV_IP="${1:?Usage: $0 <tv_ip> [media_dir]}"
MEDIA_DIR="${2:-./media}"
TV="${TV_IP}:5555"
PKG="com.dinesh.oglauncher"
APK="app/build/outputs/apk/release/app-release.apk"
FILES="/sdcard/Android/data/${PKG}/files"

cd "$(dirname "$0")"
[ -f "$APK" ] || { echo "Build first: ./gradlew assembleRelease" >&2; exit 1; }

adb connect "$TV" >/dev/null
[ "$(adb -s "$TV" get-state)" = device ] || { echo "Accept the debugging prompt on the TV." >&2; exit 1; }

# -r keeps pins, settings and the accessibility service. A signature mismatch stops here.
adb -s "$TV" install -r "$APK"
adb -s "$TV" shell pm grant "$PKG" android.permission.READ_TV_LISTINGS

# The new scenes replace these. They are kept on the TV, outside the names the launcher scans.
adb -s "$TV" shell "mkdir -p $FILES/old && cd $FILES && for f in dragon.mp4 dragon.jpg katana.jpg; do [ -f \$f ] && mv \$f old/; done; true"
./push-media.sh "$TV_IP" "$MEDIA_DIR"

echo "Previous screensaver: $(adb -s "$TV" shell settings get secure screensaver_components)"
adb -s "$TV" shell settings put secure screensaver_components "$PKG/.OgDreamService"

# The restart loads the new media. A force-stop also switches off the app's accessibility service,
# which the Home button needs, so the setting is put back exactly as it was.
SERVICES="$(adb -s "$TV" shell settings get secure enabled_accessibility_services | tr -d '\r')"
adb -s "$TV" shell am force-stop "$PKG"
sleep 1
if [ -n "$SERVICES" ] && [ "$SERVICES" != null ]; then
  adb -s "$TV" shell settings put secure enabled_accessibility_services "$SERVICES"
  adb -s "$TV" shell settings put secure accessibility_enabled 1
fi
adb -s "$TV" shell am start -n "$PKG/.MainActivity" >/dev/null
echo "Accessibility services: $(adb -s "$TV" shell settings get secure enabled_accessibility_services)"
echo "Done."
