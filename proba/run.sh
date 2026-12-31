adb wait-for-device; sleep 10; PYTHONPATH=test python3 -u proba/p.py; adb logcat -d | grep -iE "freez|frozen|am_kill|Sync transaction" | tail -25 | cut -c1-200
