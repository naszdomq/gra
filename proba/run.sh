python3 -u test/sz_wyjscie.py; r=$?; adb shell dumpsys alarm | grep -A6 test.hog | head -20; exit $r
