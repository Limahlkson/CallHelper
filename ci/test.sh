#!/bin/bash
# Installs the exact APK that gets published and tests it on the emulator.
set -u
PKG=com.example.callhelper; mkdir -p out
RUN="adb shell am instrument -w"
adb install -r -g app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb logcat -c
$RUN -e class $PKG.AppTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee out/tests.txt
adb emu gsm call 5551234; sleep 4; adb shell input keyevent KEYCODE_CALL; sleep 4
$RUN -e class $PKG.InCallTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee out/incall.txt
adb emu gsm cancel 5551234
adb logcat -d -s CallHelperTest AndroidRuntime:E > out/log.txt
adb pull /sdcard/Android/data/$PKG/files out/screens || true
cat out/log.txt
grep -q "^OK (" out/tests.txt && ! grep -q "FAILURES" out/incall.txt
