adb wait-for-device; sleep 5; mkdir -p wynik; pip install -q websocket-client 2>&1 | tail -1
PYTHONPATH=test python3 -u test/sz_calosc.py
adb logcat -d | grep -iE "chlodnik|AndroidRuntime" | tail -120 > proba/out/logcat.txt
cp -r wynik/* proba/out/ 2>/dev/null
