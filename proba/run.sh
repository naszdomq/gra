adb wait-for-device; sleep 5; mkdir -p wynik
cat > /tmp/sonda.py <<'P'
import szybko as s, time
s.start(); K='development_settings_enabled'
print('put:', s.sh(f'settings put global {K} 1; settings get global {K}'), '| apka widzi:', s.t('ustawienie', klucz=K), '| adb_enabled', s.t('ustawienie', klucz='adb_enabled'), 'adb_wifi', s.t('ustawienie', klucz='adb_wifi_enabled'))
s.sh('am start -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS; sleep 4'); s.shot('sonda-opcje'); print('po otwarciu:', s.sh(f'settings get global {K}'))
P
PYTHONPATH=test timeout 5m python3 -u /tmp/sonda.py
PYTHONPATH=test timeout 25m python3 -u test/sz_awarie.py; echo "kod $?"
adb logcat -d | grep -v adbd | grep -iE "chlodnik|AndroidRuntime" | tail -400 > proba/out/logcat.txt
