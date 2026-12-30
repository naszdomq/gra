adb wait-for-device; sleep 5; mkdir -p wynik
PYTHONPATH=test python3 -u test/sz_dom.py; r=$?
adb logcat -d | grep -iE "chlodnik|AndroidRuntime" | tail -150 > proba/out/logcat.txt; exit $r
