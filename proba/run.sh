O=proba/out; adb wait-for-device; sleep 8; pip install -q websocket-client 2>&1 | tail -1
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 1; done
(cd proba/www && python3 -m http.server 8000 >/dev/null 2>&1 &) ; adb reverse tcp:8000 tcp:8000
adb shell settings put global debug_app com.android.chrome
adb shell "echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; am force-stop com.android.chrome"
timeout 1000 python3 -u proba/k.py 2>&1 | tee $O/k.txt
