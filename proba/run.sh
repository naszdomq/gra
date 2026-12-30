export RUNNER_TEMP=/tmp; mkdir -p wynik; bash test/ci.sh szybkie $(adb shell getprop ro.build.type) sz_zuzycie.py sz_awarie.py; echo "kod $?"
