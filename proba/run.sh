adb wait-for-device; sleep 5; mkdir -p wynik
adb shell 'getprop ro.build.type; dumpsys package com.android.shell | grep -iE "SYNC|SETTINGS"; dumpsys content | grep -i "auto sync"; cmd connectivity get-chain3-enabled; cmd deviceidle get force; dumpsys thermalservice | head -3; type nc curl'
echo "=== ograniczenie sygnałów baterii"; adb logcat -c
for v in 300 301 302 303 305 311 312 -f; do if [ "$v" = -f ]; then adb shell dumpsys battery set -f temp 313; else adb shell dumpsys battery set temp $v; fi; sleep 1.5; echo "$v -> $(adb shell dumpsys activity broadcasts history 2>/dev/null | grep -A30 'BATTERY_CHANGED' | grep -m1 -oE 'temperature=[0-9]+')"; done
PYTHONPATH=test timeout 25m python3 -u test/sz_awarie.py; echo "kod $?"
adb logcat -d | grep -iE "chlodnik|AndroidRuntime" | tail -400 > proba/out/logcat.txt
