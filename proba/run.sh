adb wait-for-device; sleep 5; mkdir -p wynik proba/out
PYTHONPATH=test python3 -u proba/e1.py
adb logcat -d | grep -iE "HOGTLO|AndroidRuntime|ActivityManager" | tail -400 > proba/out/logcat.txt
