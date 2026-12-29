adb wait-for-device; sleep 6; mkdir -p proba/out
adb install -r -g hog/build/outputs/apk/debug/hog-debug.apk | tail -1
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 1; done
(cd proba/www && python3 -m http.server 8000 >/dev/null 2>&1 &) ; adb reverse tcp:8000 tcp:8000
adb shell "echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line"
adb shell settings put global debug_app com.android.chrome; adb shell am force-stop com.android.chrome
python3 -u proba/a.py
