O=proba/out; adb wait-for-device; sleep 8; pip install -q websocket-client 2>&1 | tail -1
(cd proba/www && python3 -m http.server 8000 >/dev/null 2>&1 &) ; adb reverse tcp:8000 tcp:8000
adb shell "echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line"
adb shell settings put global debug_app com.android.chrome; adb shell am force-stop com.android.chrome
python3 proba/b.py 2>&1 | tee $O/b.txt
