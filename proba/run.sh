mkdir -p wynik; PYTHONPATH=test APK=app/build/outputs/apk/debug/app-debug.apk timeout 26m python3 -u test/e2e_full.py; adb logcat -d | grep -A9 "FATAL EXC" | tail -40
