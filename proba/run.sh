python3 -u test/sz_plan.py; r=$?; adb logcat -d | grep -iE "chlodnik|AndroidRuntime" | tail -50; exit $r
