python3 -u test/sz_modem.py; r=$?; adb logcat -d | grep -iE "chlodnik|AndroidRuntime" | tail -40; exit $r
