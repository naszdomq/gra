adb wait-for-device; sleep 15
f() { adb shell dumpsys package dexopt | grep -A9 "\[$1\]" | head -10; }
for p in com.google.android.youtube com.android.chrome com.google.android.apps.photos com.google.android.gms; do echo "=== $p"; f $p
adb shell "time cmd package compile -m speed-profile -p PRIORITY_BACKGROUND -f -v $p" 2>&1 | tail -12; f $p
adb shell "time cmd package compile -m speed -p PRIORITY_BACKGROUND -f -v $p" 2>&1 | tail -12; f $p; done
adb shell df -h /data; adb logcat -d | grep -iE "dex2oat|artd|dexopt" | tail -15 | cut -c1-300
