adb wait-for-device; sleep 8; mkdir -p wynik
PYTHONPATH=test python3 -u test/sz_rentgen.py; echo "wynik testu $?"
(cd proba/www && python3 -m http.server 8000 >/dev/null 2>&1 &); adb reverse tcp:8000 tcp:8000
adb shell "echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; settings put global debug_app com.android.chrome; am force-stop com.android.chrome"
adb shell am start -W -a android.intent.action.VIEW -d http://127.0.0.1:8000/szyfr.html com.android.chrome | tail -1; sleep 20
cat > /tmp/ch.py <<'P'
import sys; sys.path.insert(0,'test')
import szybko as s
s.sh(f'run-as {s.P} rm -f files/rentgen.txt')
s.t('wpis', app='com.android.chrome', cpu='com.android.chrome=170'); print(s.t('look', id='rentgen')); print(s.t('report', id='rentgen'))
r=s.report(); i=r.find('rentgen: '); print(r[i-60:i+900]); print([l for l in r.splitlines() if l.startswith('rentgen') or 'BŁĄD' in l])
P
python3 /tmp/ch.py
adb logcat -d | grep -iE "chlodnik|AndroidRuntime" | tail -60 > proba/out/logcat.txt
