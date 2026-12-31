adb wait-for-device; sleep 40
s(){ adb shell "$@" 2>&1; }
echo "== build $(s getprop ro.build.type) $(s getprop ro.build.version.sdk)"
echo "== suspend_input"; s cmd battery suspend_input | tail -3; s getprop | grep -i input.susp
s cmd battery reset
echo "== odczyt licznika"; s cmd battery get counter; s cmd battery get current_now; s dumpsys battery | grep -iE 'counter|level|plugged|powered'
echo "== historia"
s cmd battery unplug; s input keyevent 26; sleep 3
s dumpsys batterystats --reset | tail -1
for i in 4590000 4587000 4583500 4580100 4570000; do s cmd battery set -f counter $i; sleep 12; done
s dumpsys batterystats --history | grep -E 'charge=' | cut -c1-200 | tail -15
s 'time dumpsys batterystats --history >/dev/null'
s 'dumpsys batterystats --history | wc -c'
echo "== format -c"; s dumpsys batterystats -c --history | grep -E ',Bcc=|,Bl=|Bcc' | tail -8 | cut -c1-200
echo "== sen: elapsed vs uptime"
s 'cat /proc/uptime; dumpsys alarm | grep -m3 -iE "nowELAPSED|nowUPTIME|now"; cat /sys/power/state; cat /sys/power/wake_lock; dumpsys suspend_control_internal | head -5'
s 'cat /sys/power/suspend_stats/success'
echo "== czas snu z batterystats"; s 'dumpsys batterystats -c | grep -E ",l,(bt|m)," | head'
s 'time dumpsys batterystats -c > /dev/null'
echo "== dzwignie, czas i odczyt"
P=com.google.android.youtube; s monkey -p $P 1 >/dev/null; sleep 8; s input keyevent 3; sleep 3
pid=$(s pidof $P | tr -d '\r'); echo pid $pid
s "time am freeze $P"; sleep 2; s "dumpsys activity processes | grep -E 'isFrozen=true' | wc -l; cat /proc/$pid/wchan; echo"
s "time am unfreeze $P"
old=$(s settings get global mobile_data_always_on | tr -d '\r'); echo "mdao $old"
s "time settings put global mobile_data_always_on 0; settings get global mobile_data_always_on"
[ "$old" = null ] && s settings delete global mobile_data_always_on || s settings put global mobile_data_always_on $old
s cmd phone get-allowed-network-types-for-users -s 0
for i in 1 2 3; do s 'a=$(cut -d" " -f1 /proc/uptime); sleep 20; echo $a $(cut -d" " -f1 /proc/uptime)'; done
s cmd battery reset; s input keyevent 26
