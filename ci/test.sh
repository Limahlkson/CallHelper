#!/bin/bash
# Installs the exact APK that gets published and tests it on the emulator.
set -u
PKG=com.example.callhelper; mkdir -p out
RUN="adb shell am instrument -w"
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
sleep 20
adb logcat -c
adb install app/build/outputs/apk/debug/app-debug.apk || exit 1
python3 ci/flow.py 2>&1 | tee out/flow.txt; FLOW=${PIPESTATUS[0]}
[ "$FLOW" = 0 ] || { adb logcat -d -s AndroidRuntime:E | tail -40 | tee out/log.txt; exit 1; } # no point running the rest
adb shell settings delete secure enabled_accessibility_services
adb shell appops set $PKG ACCESS_RESTRICTED_SETTINGS allow
adb emu gsm cancel 5551234; adb shell input keyevent KEYCODE_ENDCALL; adb shell input keyevent KEYCODE_WAKEUP
adb install -r -g app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
$RUN -e class $PKG.AppTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee out/tests.txt
adb emu gsm call 5551234; sleep 4; adb shell input keyevent KEYCODE_CALL; sleep 4
(
  for i in $(seq 1 150); do adb logcat -d -s CallHelperTest | grep -q WAITING_FOR_SERVICE && break; sleep 1; done
  adb shell settings put secure enabled_accessibility_services $PKG/$PKG.CallEarService
  adb shell settings put secure accessibility_enabled 1
  for i in $(seq 1 90); do adb logcat -d -s CallHelperTest | grep -q SCREENSHOT_NOW && break; sleep 1; done
  mkdir -p out/screens; adb exec-out screencap -p > out/screens/8_during_call.png
) &
$RUN -e class $PKG.InCallTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee out/incall.txt
wait
adb emu gsm cancel 5551234
adb logcat -d -s CallHelperTest AndroidRuntime:E > out/log.txt
adb pull /sdcard/Android/data/$PKG/files/. out/screens || true
for m in en-us-0.15 de-0.15 es-0.42 fr-0.22 it-0.22 pt-0.3 pl-0.22 tr-0.3; do echo "model $m HTTP $(curl -sIo /dev/null -w "%{http_code}" https://alphacephei.com/vosk/models/vosk-model-small-$m.zip)"; done | tee out/models.txt
cat out/log.txt
[ "$FLOW" = 0 ] && grep -q "^OK (" out/tests.txt && grep -q "^OK (" out/incall.txt
