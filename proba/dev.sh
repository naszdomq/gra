H=pl.test.hog
j(){ set -- $(sed 's/.*) //' /proc/$P/stat 2>/dev/null); echo $((${12:-0}+${13:-0})); }
ms(){ read q r < /proc/uptime; echo $((${q%.*}*1000)); } # powloka liczy na 32 bitach
m(){ a=$(j); t=$(ms); eval "$2"; b=$(j); u=$(ms); echo "$1: rdzeni% $(( (b-a)*1000/(u-t) )) zyje=$(pidof $H) frozen=$(cmd activity isfrozen $P)"; }
puls(){ e=$(($(ms)+$3)); while [ $(ms) -lt $e ]; do cmd activity freeze $P >/dev/null; sleep $2; cmd activity unfreeze $P >/dev/null; sleep $1; done; }
st(){ am force-stop $H; am start -W -n $H/.Watki --es co "w0=100,w1=100,w2=100" --ei spiace 20 | grep Status; sleep 4; P=$(pidof $H); }
sleep 40; logcat -c; st
echo "== rozpoznanie"; cat /proc/$P/cpuset; for f in maps smaps_rollup fd; do echo "$f: $(ls /proc/$P/$f/ 2>&1 | head -2) $(cat /proc/$P/$f 2>&1 | head -1)"; done
grep -E "VmRSS|RssAnon|RssFile" /proc/$P/status; for t in /proc/$P/task/*; do echo "$(cat $t/comm)"; done | sort | uniq -c | sort -rn | head -12
A=$(pm path com.android.chrome); echo "$A"; for x in $(echo "$A" | sed s/package://); do unzip -l $x 2>&1 | grep -E 'lib/.*\.so' | head -4; ls -l $(dirname $x) | head -5; done
echo x > /sdcard/Download/m.gguf; time find /sdcard -iname '*.gguf' 2>/dev/null; ls /data/data/$H 2>&1
echo "taskset: $(taskset -ap 3 $P 2>&1 | tail -1)"; echo "renice: $(renice -n 10 -p $P 2>&1)"
echo "== pomiar"
m bez "sleep 20"; m bez2 "sleep 20"
for k in "1 0.5" "1 1" "0.6 1.5" "2 2"; do m "praca/sen $k" "puls $k 24000"; done
m po "sleep 15"
echo "== dotyk przy pulsie 1/1, 90 s"
(for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18; do input tap 500 1200; input swipe 500 1500 500 700 200; input text a; sleep 3; done) & 
m dotyk "puls 1 1 90000"; dumpsys window | grep -E "mCurrentFocus"
echo "== pulpit i powrot przy pulsie"
(sleep 6; input keyevent 3; sleep 8; am start -n $H/.Watki >/dev/null; sleep 6; input keyevent 223; sleep 6; input keyevent 224) &
m pulpit "puls 1 1 40000"; P=$(pidof $H); m koniec "sleep 10"
echo "== pulpit cpuset"; input keyevent 3; sleep 15; cat /proc/$P/cpuset; cat /dev/cpuset/background/cpus /dev/cpuset/foreground/cpus /dev/cpuset/top-app/cpus 2>&1
echo "== dziennik"; logcat -d -b all | grep -iE "ANR in|am_anr|am_kill|not respond|while frozen|FATAL" | grep -iE "hog|FATAL" | head -20
echo "zyje: $(pidof $H)"
