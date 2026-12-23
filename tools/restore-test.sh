#!/bin/bash
# Runs on an emulator. Made-up data only.
set -euo pipefail
A=app.hairhistory
APK=app/build/outputs/apk/debug/app-debug.apk
mkdir -p screens
show() { adb logcat -d -b crash | tail -40; pip install -q pillow >/dev/null 2>&1 || true; python3 tools/show.py || true; }
trap show EXIT
adb install -g "$APK"
adb shell pm grant $A android.permission.POST_NOTIFICATIONS
adb shell dumpsys deviceidle whitelist +$A >/dev/null
adb shell appops set $A USE_FULL_SCREEN_INTENT allow
adb logcat -c
adb shell am start -W -n $A/.MainActivity
pip install -q websocket-client
python3 tools/drive.py
if adb logcat -d | grep -E "FATAL EXCEPTION|Uncaught " ; then echo "::error::The app logged an error"; exit 1; fi
