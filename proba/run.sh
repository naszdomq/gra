adb wait-for-device; sleep 5; mkdir -p wynik
PYTHONPATH=test python3 -u test/sz_sluchanie.py; K=$?
adb logcat -d | grep -iE "chlodnik|AndroidRuntime|HOGPLAY" | tail -300 > proba/out/logcat.txt
if [ -f proba/restart ]; then
  adb shell 'dumpsys battery unplug; cmd power set-mode 1; settings put global low_power_sticky 0; cmd thermalservice override-status 3; settings get global low_power'
  timeout 60 adb reboot; sleep 10; timeout 200 adb wait-for-device; for i in $(seq 60); do [ "$(adb shell getprop sys.boot_completed)" = 1 ] && break; sleep 3; done; sleep 10
  echo "po restarcie: $(adb shell 'settings get global low_power; settings get global low_power_sticky; dumpsys thermalservice | grep -E Override; dumpsys battery unplug; sleep 4; settings get global low_power' | tr '\n' ' ')"
fi
exit $K
