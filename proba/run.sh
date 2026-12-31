O=proba/out; adb wait-for-device; adb logcat -G 16M
s(){ adb shell "$@"; }
snap(){ s 'date +%s; cat /proc/uptime; head -1 /proc/stat' > $O/$1.stat; s 'cat /proc/[0-9]*/stat 2>/dev/null' > $O/$1.proc; s dumpsys jobscheduler > $O/$1.jobs 2>&1
 echo "$1 $(sed -n 3p $O/$1.stat) | ready=$(grep -c 'Ready: true' $O/$1.jobs) thermal=$(grep -ci 'restricted due to.*thermal' $O/$1.jobs) all=$(grep -c '^  JOB ' $O/$1.jobs)"; }
snap k0; sleep 120; snap k1
s dumpsys thermalservice | head -5
s cmd battery set ac 1; s cmd battery set status 2; s cmd battery set level 95
echo "== OVERRIDE 2"; s cmd thermalservice override-status 2; sleep 3; snap b0
s input keyevent 223; sleep 5; s cmd activity idle-maintenance; sleep 60; snap b1; s cmd activity idle-maintenance; sleep 60; snap b2; sleep 120; snap b3
echo "== RESET"; s cmd thermalservice reset; sleep 1; s cmd activity idle-maintenance; sleep 12; snap c0
echo "== w trakcie pracy: override"; s cmd thermalservice override-status 2; sleep 4; snap d1; s cmd thermalservice reset; s cmd activity idle-maintenance
for i in 1 2 3 4 5 6; do sleep 60; snap c$i; done
echo "== dexopt pod override"; s cmd thermalservice override-status 2; snap e0; time s 'timeout 240 cmd package bg-dexopt-job' | tail -15; snap e1; s cmd thermalservice reset
echo "== device_config"; s input keyevent 224
s device_config list jobscheduler | tee $O/dc.txt | head -40
s 'device_config put jobscheduler concurrency_max_total_screen_on_normal 1; echo kod $?; device_config get jobscheduler concurrency_max_total_screen_on_normal'
s 'device_config put jobscheduler concurrency_limit 2; echo kod $?; device_config get jobscheduler concurrency_limit'
sleep 2; s dumpsys jobscheduler > $O/dc.jobs; grep -iE 'concurrency|screen_on|max_total' $O/dc.jobs | head -30
s 'device_config delete jobscheduler concurrency_limit; device_config delete jobscheduler concurrency_max_total_screen_on_normal'
s cmd battery reset
