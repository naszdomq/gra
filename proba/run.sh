adb wait-for-device; sleep 8; mkdir -p wynik
PYTHONPATH=test python3 -u test/sz_rentgen.py; echo "wynik testu $?"
