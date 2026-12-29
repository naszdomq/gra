O=proba/out; adb wait-for-device; sleep 8; pip install -q websocket-client 2>&1 | tail -1
(cd proba/www && python3 -m http.server 8000 >/dev/null 2>&1 &) ; adb reverse tcp:8000 tcp:8000
adb shell getprop ro.build.type; adb shell getprop ro.build.version.release; adb shell dumpsys package com.android.chrome | grep -m1 versionName
adb shell "echo 'chrome --disable-fre --no-first-run --no-default-browser-check --force-prefers-reduced-motion --enable-features=CommandLineOnNonRooted' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; ls -laZ /data/local/tmp/chrome-command-line"
echo "adb_enabled=$(adb shell settings get global adb_enabled) debug_app=$(adb shell settings get global debug_app)"
adb shell settings put global debug_app com.android.chrome; adb shell am force-stop com.android.chrome
adb shell am start -W -a android.intent.action.VIEW -d http://127.0.0.1:8000/css.html com.android.chrome | tail -2; sleep 25; adb exec-out screencap -p > $O/1.png
adb shell "cat /proc/net/unix | grep -i devtools"
python3 proba/a.py 2>&1 | tee $O/a.txt
