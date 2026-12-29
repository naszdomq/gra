O=proba/out; adb wait-for-device; sleep 15
s() { adb shell "$1" 2>&1; }
echo "== system"; s "uname -a; getprop ro.build.type; getprop ro.build.version.release; id; nproc; getconf CLK_TCK; ls /proc | grep -cE '^[0-9]+$'; cat /proc/sys/kernel/pid_max"
s "zcat /proc/config.gz 2>&1 | grep -E 'CPU_FREQ|SCHEDSTAT|SCHED_INFO|CPUACCT|CPU_ACCOUNTING|CONFIG_HZ|TASK_DELAY|UID_SYS'" > $O/config.txt; head -40 $O/config.txt
echo "== taktowanie"; s "cd /sys/devices/system/cpu/cpufreq; grep . policy*/related_cpus policy*/cpuinfo_max_freq policy*/cpuinfo_min_freq policy*/scaling_cur_freq policy*/scaling_max_freq policy*/scaling_driver policy*/stats/time_in_state; cat /sys/devices/system/cpu/possible; ls /sys/devices/system/cpu/cpu0; cat /sys/devices/system/cpu/cpu*/cpu_capacity"
echo "== pliki watku obcej apki"; s "P=\$(pidof com.android.systemui); ls -la /proc/\$P/task/\$P/; for f in stat schedstat status comm time_in_state wchan syscall stack children cgroup cpuset timerslack_ns latency; do echo \"--- \$f\"; head -c 1500 /proc/\$P/task/\$P/\$f; done; for f in oom_score_adj cpuset cgroup timerslack_ns; do echo \"--- proc \$f\"; cat /proc/\$P/\$f; done"
echo "== pliki system_server"; s "P=\$(pidof system_server); head -c 700 /proc/\$P/task/\$P/stat; cat /proc/\$P/task/\$P/schedstat; cat /proc/\$P/cpuset; ls /proc/\$P/task | wc -l; P=\$(pidof surfaceflinger); head -c 700 /proc/\$P/task/\$P/stat; for n in audioserver media.swcodec mediaserver media.codec cameraserver; do P=\$(pidof \$n); echo \$n \$P; head -c 200 /proc/\$P/task/\$P/stat; done; cat /proc/2/stat; cat /proc/2/schedstat"
s "ps -AT -o UID,PID,TID,PCY,NAME,CMD" > $O/watki0.txt; wc -l $O/watki0.txt
s "ps -A -o UID,PID,PPID,NAME,ARGS" > $O/procesy0.txt
sudo apt-get install -y -qq ffmpeg >/dev/null 2>&1; which ffmpeg
(cd proba/www; ffmpeg -loglevel error -y -f lavfi -i testsrc2=size=1920x1080:rate=60:duration=12 -c:v libvpx-vp9 -deadline realtime -cpu-used 8 -b:v 6M film.webm; ffmpeg -loglevel error -y -f lavfi -i testsrc2=size=1920x1080:rate=60:duration=12 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -b:v 8M film.mp4; (ffmpeg -loglevel error -y -f lavfi -i testsrc2=size=1280x720:rate=60:duration=8 -c:v libsvtav1 -preset 12 -b:v 4M av1.mp4 || ffmpeg -loglevel error -y -f lavfi -i testsrc2=size=1280x720:rate=30:duration=4 -c:v libaom-av1 -cpu-used 8 -b:v 3M av1.mp4) ; ls -la)
(cd proba/www && python3 -m http.server 8000 >/dev/null 2>&1 &) ; adb reverse tcp:8000 tcp:8000
adb shell "echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line"
adb shell settings put global debug_app com.android.chrome; adb shell am force-stop com.android.chrome
T="top -H -b -q -n 2 -d 3 -m 40 -s 3 -o PID,TID,%CPU,NAME,CMD"
for p in szyfr css film wasm; do
  echo "== chrome $p"; adb shell am start -W -a android.intent.action.VIEW -d "http://127.0.0.1:8000/$p.html" com.android.chrome | tail -2; sleep 14
  s "top -H -b -q -n 2 -d 3 -m 45 -o PID,TID,%CPU,CMD,NAME | awk 'NF<3{n++} n>=1' | head -48" > $O/top-$p.txt; tail -46 $O/top-$p.txt | head -30
  s "ps -AT -o UID,PID,TID,PCY,NAME,CMD" > $O/watki-$p.txt
  adb exec-out screencap -p > $O/$p.png
done
echo "== kopia i aktualizacje"; s "pm list packages | wc -l; am start -a android.intent.action.VIEW -d https://www.youtube.com; sleep 15"; s "ps -AT -o UID,PID,TID,PCY,NAME,CMD" > $O/watki-yt.txt; s "top -H -b -q -n 2 -d 3 -m 45 -o PID,TID,%CPU,CMD,NAME" > $O/top-yt.txt
s "am start -a android.intent.action.VIEW -d geo:52.2,21.0; sleep 12"; s "ps -AT -o UID,PID,TID,PCY,NAME,CMD" > $O/watki-mapy.txt; s "top -H -b -q -n 2 -d 3 -m 45 -o PID,TID,%CPU,CMD,NAME" > $O/top-mapy.txt
echo "== dobrowolne przerwy"; s "for p in \$(pgrep -f com.android.chrome); do for t in /proc/\$p/task/*; do echo \"\$p \$(cat \$t/comm) \$(grep ctxt \$t/status | tr '\n' ' ') \$(cat \$t/schedstat)\"; done; done" > $O/przerwy.txt; head -20 $O/przerwy.txt
