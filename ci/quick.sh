#!/bin/bash
# Just the app's own screens, on a prepared phone.
PKG=com.example.callhelper; mkdir -p out
adb shell settings put global hide_error_dialogs 1
adb install -r -g app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
sleep 10; adb logcat -c
adb shell am instrument -w -e class $PKG.AppTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee out/tests.txt
adb logcat -d -s AndroidRuntime:E > out/crash.txt
adb pull /sdcard/Android/data/$PKG/files/. out/screens || true
grep -q "^OK (" out/tests.txt
