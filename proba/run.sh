adb install -r -g hog/build/outputs/apk/debug/hog-debug.apk | tail -1
D=$(cd "$(dirname "$0")"; pwd); A=$(ls -d $ANDROID_HOME/platforms/android-3[0-9]* | tail -1)/android.jar; B=$(ls -d $ANDROID_HOME/build-tools/* | tail -1)
(cd $D && mkdir -p k && javac --release 11 -cp $A -d k M.java && $B/d8 --output k k/M.class)
adb push $D/t.sh /data/local/tmp/t.sh >/dev/null; adb push $D/k/classes.dex /data/local/tmp/m.dex >/dev/null
S="adb shell"; T="adb shell sh /data/local/tmp/t.sh"; M="adb shell CLASSPATH=/data/local/tmp/m.dex app_process / M"
$S getprop ro.build.fingerprint; $S getprop ro.build.version.sdk
$S input keyevent 82; $S wm dismiss-keyguard; $S am start -W -n pl.test.hog/.Hog | tail -1; sleep 4
echo "=== 1 gole prawa"; $T stan wierzch; $T gol; $T stan po-probach
echo "=== 2 am"
$S am set-inactive pl.test.hog true; $S am get-inactive pl.test.hog; $T stan inactive; $S am set-inactive pl.test.hog false
$S am set-standby-bucket pl.test.hog restricted; $S am get-standby-bucket pl.test.hog; $T stan restricted; $S am set-standby-bucket pl.test.hog active
$S am set-bg-restriction-level pl.test.hog background_restricted; $T stan bgrestr; $S am set-bg-restriction-level pl.test.hog unrestricted
echo "=== 3 game"; $S cmd game mode battery pl.test.hog; $S cmd game list-modes pl.test.hog; $T stan game-battery
echo "=== 4 tlo"; $S input keyevent 3; sleep 4; $T stan pulpit; $S am start -n pl.test.hog/.Hog >/dev/null; sleep 3; $T stan powrot
echo "=== 5 podzial"; $S am start --windowingMode 6 -n com.android.settings/.Settings 2>&1 | tail -1; $S am start --windowingMode 5 -n com.android.settings/.Settings 2>&1 | tail -1; sleep 3; $T stan okno-bez-skupienia; $S am force-stop com.android.settings
echo "=== 6 hint"; $S cmd performance_hint help 2>&1 | head -3; $S dumpsys performance_hint | head -60
echo "=== 7 device_config"; $S device_config list | grep -iE "cpuset|sched_|uclamp|cpu_|perf|power_hint|adpf|oom_adjuster|thermal" | head -60
echo "=== 8 power"; $S dumpsys -l | grep -i power; $S service list | grep -iE "hardware.power|thermal"
$S logcat -c
$S 'cmd power set-fixed-performance-mode-enabled true; echo kod $?'; $S 'cmd power set-fixed-performance-mode-enabled false; echo kod $?'
$M
$S dumpsys power | grep -iE "sustain|fixed|low.?power|adaptive" | head -20
$M 2 1; $S input keyevent 3; sleep 2; $S am start -n pl.test.hog/.Hog >/dev/null; $S input keyevent 223; sleep 2; $S input keyevent 224; $T stan sustained-wlaczony; $M 2 0
$S dumpsys battery unplug; $S cmd power set-adaptive-power-saver-enabled true; sleep 2; $S settings get global low_power; $S dumpsys power | grep -iE "adaptive|low_power|mIsEnabled" | head; $S cmd power set-adaptive-power-saver-enabled false; $S dumpsys battery reset
$S logcat -d | grep -iE "power.?hal|android.hardware.power|setMode|PowerHint|SustainedPerf|avc.*shell" | head -40
$S cmd overlay lookup android android:bool/config_sustainedPerformanceModeSupported
