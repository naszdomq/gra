python3 -u test/sz_ai.py; r=$?; adb logcat -d | grep -iE "chlodnik|AndroidRuntime|am_kill|Killing" | tail -60; exit $r
