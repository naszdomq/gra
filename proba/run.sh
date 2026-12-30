adb wait-for-device; sleep 5; mkdir -p wynik
PYTHONPATH=test python3 -u test/sz_wyjscie.py; echo "KOD $?"
