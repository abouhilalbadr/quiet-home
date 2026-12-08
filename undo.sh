#!/bin/sh
# Removes Quiet Home and turns your TV's own home screen back on.
# Usage: sh undo.sh <TV_IP>
set -e
[ -n "$SETTINGS" ] && SETTINGS=$(cd "$(dirname "$SETTINGS")" && pwd)/$(basename "$SETTINGS")
cd "$(dirname "$0")"
# The app ID from settings.conf (or SETTINGS=<your file>), so a renamed copy is found too.
CONF=${SETTINGS:-settings.conf}
APP=$( [ -f "$CONF" ] && sed -n 's/^[[:space:]]*app_id[[:space:]]*=[[:space:]]*//p' "$CONF" | tail -1 | tr -d '\r' | sed 's/[[:space:]]*$//')
APP=${APP:-com.abouhilalbadr.quiethome}
ME=$APP/com.abouhilalbadr.quiethome.MainActivity
DISABLED=/data/local/tmp/quiet-home-disabled.txt
[ -n "$1" ] || { echo "Usage: sh undo.sh <TV_IP>" >&2; exit 1; }
case "$1" in
  *.*.*.*:*) TV=$1 ;;
  *.*.*.*)   TV=$1:5555 ;;
  *)         TV=$1 ;;
esac
case "$TV" in *:*) adb connect "$TV" >/dev/null || true ;; esac

# Turn back on whatever install.sh turned off, before removing this home screen.
for p in $(adb -s "$TV" shell cat "$DISABLED" 2>/dev/null | tr -d '\r' | sort -u); do
  adb -s "$TV" shell pm enable "$p" >/dev/null && echo "Turned $p back on"
done
adb -s "$TV" shell rm -f "$DISABLED"

# Put back the screensaver the TV had before the paintings one (install.sh saved it).
SAVER_SAVED=/data/local/tmp/quiet-home-screensaver.txt
saved=$(adb -s "$TV" shell cat "$SAVER_SAVED" 2>/dev/null | tr -d '\r' || true)
if [ -n "$saved" ]; then
  components=$(echo "$saved" | sed -n 1p); enabled=$(echo "$saved" | sed -n 2p)
  if [ "$components" = null ] || [ -z "$components" ]; then adb -s "$TV" shell settings delete secure screensaver_components >/dev/null
  else adb -s "$TV" shell settings put secure screensaver_components "$components"; fi
  if [ "$enabled" = null ] || [ -z "$enabled" ]; then adb -s "$TV" shell settings delete secure screensaver_enabled >/dev/null
  else adb -s "$TV" shell settings put secure screensaver_enabled "$enabled"; fi
  adb -s "$TV" shell rm -f "$SAVER_SAVED"
  echo "Put your TV's own screensaver back"
fi
adb -s "$TV" uninstall "$APP" >/dev/null 2>&1 || true
adb -s "$TV" shell input keyevent KEYCODE_HOME
echo "Removed. Your TV is back to its own home screen."
