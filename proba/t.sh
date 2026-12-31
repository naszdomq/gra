pid=$(pidof pl.test.hog)
gr() { pid=$(pidof pl.test.hog); echo "$1: adj=$(cat /proc/$pid/oom_score_adj) cpuset=$(cat /proc/$pid/cpuset) cgroup=$(tr '\n' ' ' </proc/$pid/cgroup) nice=$(cut -d' ' -f19 /proc/$pid/stat) maska=$(grep Cpus_allowed_list /proc/$pid/status)"; }
cpu() { p=$(pidof pl.test.hog); a=$(cut -d' ' -f14 /proc/$p/stat); s=$(date +%s%N); sleep 5; b=$(cut -d' ' -f14 /proc/$p/stat); e=$(date +%s%N); echo "  CPU $1: $(( (b-a)*10*100000000/((e-s)/10000*1000) ))/100... $((b-a)) taktow na $(( (e-s)/1000000 )) ms"; }
pr() { echo "> $*"; "$@" 2>&1 | head -6; echo "  kod ${PIPESTATUS:-$?}"; }
case "$1" in
stan) gr "$2"; cpu "$2";;
gol)
 id; ls -ldZ /dev/cpuset /dev/cpuctl /sys/fs/cgroup 2>&1
 for g in "" top-app foreground background system-background restricted; do echo "cpuset/$g cpus=$(cat /dev/cpuset/$g/cpus 2>&1)"; done
 for g in top-app foreground background; do echo "uclamp $g min=$(cat /dev/cpuctl/$g/cpu.uclamp.min 2>&1) max=$(cat /dev/cpuctl/$g/cpu.uclamp.max 2>&1)"; done
 pr taskset -p 1 $pid; pr renice -n 19 -p $pid; pr chrt -i -p 0 $pid; pr kill -STOP $pid
 echo "> cgroup.procs"; for f in /dev/cpuset/background/cgroup.procs /dev/cpuset/background/tasks /dev/cpuctl/background/cgroup.procs /sys/fs/cgroup/uid_$(stat -c %u /proc/$pid)/cgroup.procs /sys/fs/cgroup/apps/uid_$(stat -c %u /proc/$pid)/cgroup.procs; do ( echo $pid > $f ) 2>&1; done
 echo "> uclamp/cpu.max/cpufreq"; ( echo 20 > /dev/cpuctl/top-app/cpu.uclamp.max ) 2>&1; ( echo 0 > /dev/cpuset/top-app/cpus ) 2>&1
 ls -l /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>&1; ( echo 1 > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq ) 2>&1
 pr setprop dalvik.vm.background-dex2oat-cpu-set 0; pr setprop ro.vendor.x 1; pr setprop debug.hwui.use_hint_manager true;;
esac
