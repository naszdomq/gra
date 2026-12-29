O=proba/out; adb wait-for-device; sleep 5
adb shell getprop ro.build.version.release; adb shell id
mkdir -p $O/help
for x in "am" "cmd activity help" "cmd power help" "cmd thermalservice help" "cmd battery help" "cmd media_session help" "cmd deviceidle help" "cmd jobscheduler help" "cmd netpolicy help" "cmd connectivity help" "cmd wifi help" "cmd phone help" "cmd appops help" "cmd package help" "cmd game help" "cmd display help" "cmd sensorservice help" "cmd bluetooth_manager help" "cmd usagestats help" "cmd performance_hint help" "cmd notification help" "cmd uimode help" "cmd statusbar help" "cmd alarm help" "cmd window help" "cmd audio help" "cmd location help" "cmd device_config help" "cmd SurfaceFlinger help" "dumpsys SurfaceFlinger --help" "cmd role help" "cmd accessibility help" "cmd dropbox help" "cmd vibrator_manager help" "cmd app_hibernation help" "cmd content_capture help" "cmd time_zone_detector help" "service list" "dumpsys -l"; do
  adb shell "$x" > "$O/help/$(echo $x | tr ' ' '_').txt" 2>&1
done
adb shell pm list packages > $O/pakiety.txt; grep -c . $O/pakiety.txt; grep -E "chrome|webview|youtube|browser" $O/pakiety.txt
adb pull /sys/fs/selinux/policy $O/policy > /dev/null 2>&1 || (adb root; sleep 5; adb pull /sys/fs/selinux/policy $O/policy)
ls -la $O/policy
sudo apt-get install -y -qq setools > /dev/null 2>&1; which sesearch
for t in untrusted_app untrusted_app_34 untrusted_app_32 platform_app priv_app isolated_app appdomain; do echo "== shell -> $t"; sesearch -A -s shell -t $t $O/policy 2>&1 | head -20; done
echo "== adbd -> appdomain"; sesearch -A -s adbd -t untrusted_app $O/policy | head
echo "== shell set_prop"; sesearch -A -s shell -c property_service -p set $O/policy | awk '{print $3}' | tr '\n' ' '
echo "== shell cgroup"; sesearch -A -s shell -t cgroup $O/policy; sesearch -A -s shell -t cgroup_v2 $O/policy; adb shell "ls -la /dev/cpuset /dev/cpuset/background /sys/fs/cgroup | head -60"
echo "== ustawienia"; adb shell settings list global | sort > $O/global.txt; adb shell settings list system | sort > $O/system.txt; adb shell settings list secure | sort > $O/secure.txt
# --- Chrome: gniazdo i karty ---
adb shell am start -W -n com.android.chrome/com.google.android.apps.chrome.Main -d https://example.com 2>&1 | tail -3; sleep 25
adb exec-out screencap -p > $O/chrome1.png
adb shell "cat /proc/net/unix | grep -i devtools"
adb forward tcp:9222 localabstract:chrome_devtools_remote; curl -s -m 5 http://127.0.0.1:9222/json/version; curl -s -m 5 http://127.0.0.1:9222/json/list | head -c 1500
