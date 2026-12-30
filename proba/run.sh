adb wait-for-device; sleep 5; mkdir -p wynik; adb logcat -G 8M
PYTHONPATH=test timeout 20m python3 -u test/sz_lekka.py
adb logcat -d | grep -iE "Chlodnik|AndroidRuntime" | tail -60 > proba/out/logcat.txt
PYTHONPATH=test python3 -u proba/adb0.py
