python3 -u test/sz_termostat.py; r=$?; adb logcat -d | grep -iE "chlodnik|AndroidRuntime" | tail -60; exit $r
