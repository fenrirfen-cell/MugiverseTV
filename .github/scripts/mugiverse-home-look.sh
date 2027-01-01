#!/usr/bin/env bash
# Opens MugiVerse Home on a virtual Android TV, walks through it with the remote's keys and takes pictures.
P=com.fenrirread.tv.home
mkdir -p look
shot() { sleep "${2:-3}"; adb exec-out screencap -p > "look/$1.png"; echo "$1: $(adb shell dumpsys window | grep -m1 mCurrentFocus)" | tee -a look/steps.txt; }
press() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.5; done; }

adb root; sleep 5; adb wait-for-device; adb shell id; adb shell getprop ro.build.type; adb shell su 0 id
adb install -r home.apk
adb logcat -c
adb shell am start -W -n $P/com.nuvio.tv.fenrir.home.HomeActivity | tee look/start.txt
shot 01-first-start 20
press KEYCODE_BACK; shot 02-home-empty

press KEYCODE_DPAD_DOWN; shot 02b-get-started

# Made-up watch history, so the real layout shows. Only on this virtual TV.
adb shell am force-stop $P
NOW=$(date +%s)000
cat > saved.json <<J
[{"contentId":"tt0000001","contentType":"series","name":"Sample Show","backdrop":"https://picsum.photos/id/1015/1280/720","videoId":"tt0000001:1:5","season":1,"episode":5,"episodeTitle":"The Valley","position":1000000,"duration":1700000,"lastWatched":$NOW,"genres":[],"ratingVisible":true},
{"contentId":"tt0000002","contentType":"movie","name":"Sample Movie","backdrop":"https://picsum.photos/id/1016/1280/720","videoId":"tt0000002","position":3000000,"duration":6000000,"lastWatched":1700000000000,"genres":[],"ratingVisible":true},
{"contentId":"tt0000003","contentType":"series","name":"A Show With A Really Long Name Here","backdrop":"https://picsum.photos/id/1018/1280/720","videoId":"tt0000003:2:1","season":2,"episode":1,"position":100000,"duration":1500000,"lastWatched":1600000000000,"genres":[],"ratingVisible":true}]
J
OWNER=$(adb shell stat -c %U /data/data/$P | tr -d '\r')
adb shell ls /data/data/$P/files/cw_enrichment
adb shell mkdir -p /data/data/$P/files/cw_enrichment
adb push saved.json /data/data/$P/files/cw_enrichment/inprogress_1.json
adb shell chown -R $OWNER:$OWNER /data/data/$P/files/cw_enrichment
adb shell restorecon -R /data/data/$P/files
adb shell am start -W -n $P/com.nuvio.tv.fenrir.home.HomeActivity | tee -a look/start.txt
shot 03-home 15
press KEYCODE_DPAD_RIGHT; shot 04-second-app
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; shot 05-hold-ok
press KEYCODE_BACK KEYCODE_DPAD_DOWN; shot 06-row
press KEYCODE_DPAD_UP KEYCODE_DPAD_UP; shot 07-hero
press KEYCODE_DPAD_UP KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT; shot 08-top-bar
adb shell am force-stop $P
adb shell am start -W -n $P/com.nuvio.tv.fenrir.home.HomeActivity; sleep 12
press KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT
press KEYCODE_DPAD_CENTER; shot 09-all-apps 5
press KEYCODE_DPAD_RIGHT KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN; shot 10-all-apps-down

adb shell am force-stop $P; adb shell am start -W -n $P/com.nuvio.tv.fenrir.home.HomeActivity; sleep 12
press KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_CENTER; shot 10b-settings

# As the TV's home screen.
adb shell cmd package set-home-activity $P/com.nuvio.tv.fenrir.home.HomeActivity
adb shell am start -a android.settings.SETTINGS; sleep 4
press KEYCODE_HOME; shot 11-home-button
adb shell input keyevent KEYCODE_BACK; shot 12-back-stays
adb logcat -d -b crash > look/crash.txt
adb logcat -d | grep -E 'MugiHome|AndroidRuntime|FATAL' > look/log.txt
adb logcat -c

# The helper, for TVs that keep their own home screen.
STOCK=$(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r' | grep / | grep -v $P | tee look/homes.txt | grep -m1 -i launcher)
adb shell cmd package set-home-activity "$(echo $STOCK)"
adb shell settings put secure enabled_accessibility_services $P/com.nuvio.tv.fenrir.home.HomeHelperService
adb shell settings put secure accessibility_enabled 1; sleep 3
adb shell am start -a android.settings.SETTINGS; sleep 4
press KEYCODE_HOME; shot 13-helper 5

# Into the app itself.
adb shell am start -n $P/com.nuvio.tv.MainActivity; shot 14-mugiverse 25
press KEYCODE_HOME; shot 15-home-from-app 5
# Restart: does the TV come up in MugiVerse?
adb shell cmd package set-home-activity $P/com.nuvio.tv.fenrir.home.HomeActivity
adb reboot; adb wait-for-device; for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done
shot 16-after-restart 35
adb logcat -d -b crash >> look/crash.txt
# Small copies in the log, readable without downloading anything.
for f in look/*.png; do
  convert "$f" -resize 1280x -quality 70 jpg:- | base64 -w 20000 | while read -r part; do echo "PIC $(basename "$f" .png) $part"; done
done
echo "--- crashes"; cat look/crash.txt | head -60; echo "--- log"; head -40 look/log.txt
exit 0
