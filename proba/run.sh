O=proba/out; adb wait-for-device; sleep 20
echo "typ $(adb shell getprop ro.build.type) android $(adb shell getprop ro.build.version.release)"
s() { adb shell "$1" 2>&1 | head -${2:-30}; }
pobierz() { python3 - <<'P'
import subprocess,time
t=time.time(); r=subprocess.run(['adb','shell','curl -s -m 12 -o /dev/null -w "%{size_download} %{speed_download}" https://speed.cloudflare.com/__down?bytes=30000000'],capture_output=True,text=True); print('pobieranie',r.stdout.strip(),r.stderr.strip()[:200],round(time.time()-t,1),'s')
P
}
echo "== limit pobierania"; s "dumpsys connectivity | grep -iE 'ingress|NetworkAgentInfo\{' | cut -c1-300"; pobierz
s "settings put global ingress_rate_limit_bytes_per_second 250000; sleep 2; dumpsys connectivity | grep -i ingress; tc qdisc show 2>&1 | head -5"; pobierz
s "settings put global ingress_rate_limit_bytes_per_second -1; sleep 2"; pobierz
echo "== zadania elastyczne"; s "dumpsys jobscheduler | grep -iE -A6 'flex' | head -40" 40; s "cmd jobscheduler enable-flex-policy --option idle --option charging; dumpsys jobscheduler | grep -iE 'flex.*(enabled|constraint|appl)' | head -20; cmd jobscheduler reset-flex-policy"
echo "== taktowanie"; s "id -Z; ls -la /sys/devices/system/cpu/cpufreq/ /sys/devices/system/cpu/cpu0/cpufreq/ 2>&1 | head -40; cat /sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq /sys/devices/system/cpu/cpufreq/policy0/stats/time_in_state 2>&1 | head; ls -laZ /sys/class/thermal | head -5; ls -la /sys/class/power_supply/ /sys/class/power_supply/*/ 2>&1 | head -40" 100
echo "== watki obcej apki"; s "P=\$(pidof com.android.systemui); ls /proc/\$P/task | wc -l; top -H -b -q -n 2 -d 2 -m 8 -s 1 -o TID,PCY,%CPU,CMD -p \$P; cat /proc/\$P/cgroup; cat /proc/\$P/cpuset; head -3 /proc/\$P/sched; T=\$(ls /proc/\$P/task | head -1); cat /proc/\$P/task/\$T/stat; cat /proc/\$P/task/\$T/schedstat; cat /proc/\$P/task/\$T/wchan" 60
echo "== kto odswieza ekran"; s "dumpsys SurfaceFlinger --timestats -clear -enable; am start -a android.settings.SETTINGS >/dev/null; sleep 2; for i in 1 2 3 4 5 6; do input swipe 500 1800 500 600 200; done; sleep 1; dumpsys SurfaceFlinger --timestats -dump -maxlayers 6; dumpsys SurfaceFlinger --timestats -disable" 260 > $O/timestats.txt; head -c 3500 $O/timestats.txt
echo "== czestotliwosc"; adb shell dumpsys SurfaceFlinger --frontend > $O/frontend.txt 2>&1; adb shell dumpsys SurfaceFlinger > $O/sf.txt; adb shell dumpsys gfxinfo com.android.settings > $O/gfx.txt; adb shell dumpsys accessibility > $O/a11y.txt; adb shell dumpsys media.audio_flinger > $O/af.txt; adb shell dumpsys audio > $O/audio.txt; adb shell dumpsys cpuinfo | head -30; adb shell dumpsys activity processes > $O/procesy.txt; adb shell dumpsys batterystats > $O/bs.txt; adb shell dumpsys thermalservice > $O/thermal.txt
echo "== trim"; s "for l in HIDDEN BACKGROUND MODERATE COMPLETE; do echo \$l; am send-trim-memory com.android.settings \$l; done; input keyevent HOME; sleep 3; for l in HIDDEN BACKGROUND MODERATE COMPLETE; do echo tlo \$l; am send-trim-memory com.android.settings \$l; done"
echo "== oszczedzanie"; s "settings get global battery_saver_constants; dumpsys power | grep -iE 'saver|low.?power' | head -30" 40; s "cmd power set-mode 1; sleep 2; settings get global low_power; dumpsys power | grep -iE 'mIsPowered|LowPowerMode|BatterySaver.*(enabled|State)' | head; cmd power set-mode 0; settings get global low_power"
s "dumpsys battery set level 60; dumpsys battery unplug; cmd power set-mode 1; sleep 2; settings get global low_power; dumpsys power | grep -iE 'low.?power|EnabledFull|mFullEnabled' | head; dumpsys deviceidle get deep; cmd power set-mode 0; settings get global low_power; dumpsys battery reset"
echo "== goraczka"; s "cmd thermalservice override-status 3; dumpsys thermalservice | head -4; dumpsys jobscheduler | grep -iE 'thermal' | head; cmd thermalservice reset"
echo "== czujnik"; s "cmd sensorservice get-uid-state com.android.settings; cmd sensorservice set-uid-state com.android.settings idle; cmd sensorservice reset-uid-state com.android.settings"
