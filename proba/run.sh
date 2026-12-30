adb wait-for-device; sleep 5; mkdir -p wynik
PYTHONPATH=test python3 -u test/sz_oneplus.py dlugi
adb logcat -d | grep -iE "chlodnik|AndroidRuntime" | tail -80 > proba/out/logcat.txt
