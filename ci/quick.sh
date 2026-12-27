#!/bin/bash
# Just the app's own screens, on a prepared phone.
PKG=com.example.callhelper; mkdir -p out
adb shell settings put global hide_error_dialogs 1
adb install -r -g app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
sleep 10; adb logcat -c
C="adb shell content insert --uri content://com.android.contacts"
for r in 1 2; do $C/raw_contacts --bind account_type:n: --bind account_name:n:; done
$C/data --bind raw_contact_id:i:1 --bind mimetype:s:vnd.android.cursor.item/name --bind "data1:s:'Anna Adler'"
$C/data --bind raw_contact_id:i:1 --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:01711234567
$C/data --bind raw_contact_id:i:1 --bind mimetype:s:vnd.android.cursor.item/vnd.com.whatsapp.voip.call --bind data1:s:491711234567@s.whatsapp.net
$C/data --bind raw_contact_id:i:2 --bind mimetype:s:vnd.android.cursor.item/name --bind "data1:s:'Ben Bauer'"
$C/data --bind raw_contact_id:i:2 --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:+4930555444
adb shell am instrument -w -e class $PKG.AppTest $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee out/tests.txt

# An internet call in another app (as WhatsApp does it), with Call Helper listening on the same phone
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.CallEarService; adb shell settings put secure accessibility_enabled 1
adb shell am start -W -n $PKG/.MainActivity
for i in $(seq 1 60); do [ "$(adb shell run-as $PKG sh -c "'ls files/speech/*/.ok'" 2>/dev/null | grep -cE "small-(en|de)")" = 2 ] && break; sleep 5; done; sleep 6
adb shell am start -W -n $PKG.test/com.example.fakecall.FakeCallActivity; sleep 5
adb shell am start -W -n $PKG/.MainActivity; sleep 3
listen() { adb shell input tap 810 2235; }; talk() { adb shell input tap 270 2235; }
report() { echo "VOIP $1"; adb shell dumpsys audio | grep "source client" | cut -c1-260; adb shell dumpsys audio | grep -E "rec (start|update)" | tail -3 | cut -c1-200; }
{ listen; sleep 5; report "while Listen is on:"; adb exec-out screencap -p > out/v1_listen.png
  talk; sleep 4; report "while Talk is on:"; adb exec-out screencap -p > out/v2_talk.png
  adb shell dumpsys activity activities | grep -m1 topResumedActivity; } | tee out/voip.txt
adb logcat -d -s CallHelperTest > out/log.txt
adb logcat -d -s AndroidRuntime:E > out/crash.txt
adb pull /sdcard/Android/data/$PKG/files/. out/screens || true
grep -oE "vosk-model-[a-z0-9.-]+" app/src/main/java/com/example/callhelper/Languages.kt | sort -u | while read m; do echo "$m $(curl -sIo /dev/null -w "%{http_code} %header{content-length}" https://alphacephei.com/vosk/models/$m.zip)"; done > out/models.txt
grep -q "^OK (" out/tests.txt
