O=proba/out; adb wait-for-device; sleep 8; pip install -q websocket-client 2>&1 | tail -1
adb install -r hog/build/outputs/apk/debug/hog-debug.apk | tail -1
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 1; done
(cd proba/www && python3 -m http.server 8000 >/dev/null 2>&1 &) ; adb reverse tcp:8000 tcp:8000
adb shell settings put global debug_app com.android.chrome; adb shell am force-stop com.android.chrome
python3 proba/f.py 2>&1 | tee $O/f.txt
python3 proba/g.py 2>&1 | tee $O/g.txt
