adb wait-for-device; sleep 8; mkdir -p wynik; pip install -q websocket-client 2>&1 | tail -1
PYTHONPATH=test python3 -u test/sz_karty.py
adb logcat -d | grep -iE "chlodnik|AndroidRuntime|AdbConn" | tail -150 > proba/out/logcat.txt; adb logcat -d -b crash | tail -60 > proba/out/crash.txt
