cd "$(dirname "$0")/.."
s() { adb shell "$@" 2>&1; }
st() { echo "deep=$(s cmd deviceidle get deep) light=$(s cmd deviceidle get light) force=$(s cmd deviceidle get force) ekran=$(s cmd deviceidle get screen)"; }
sen() { for i in $(seq 1 $1); do echo "  +$((i*10))s $(st)"; sleep 9; done; }
wl() { s dumpsys deviceidle | grep -i "quick\|mode_manager\|mForce\|mState\|mMotion" ; }
on() { s input keyevent WAKEUP; sleep 2; s wm dismiss-keyguard; sleep 2; }
off() { s input keyevent SLEEP; sleep 1; }
python3 -m http.server 8899 >/dev/null 2>&1 &
s getprop ro.build.type; s getprop ro.build.version.sdk_full; s id
adb install -r -g hog/build/outputs/apk/debug/hog-debug.apk; adb install -r -g hog/build/outputs/apk/gra/hog-gra.apk
for p in pl.test.hog pl.test.hog.gra; do s cmd appops set $p SCHEDULE_EXACT_ALARM allow; done
s cmd battery unplug; s dumpsys battery | head -6
echo "== stan i stałe"; wl; s dumpsys deviceidle | sed -n 1,75p; s dumpsys sensorservice | grep -i "motion" | head
echo "== czy da sie zapisac device_config"
s device_config get device_idle use_mode_manager; s device_config put device_idle use_mode_manager true; s device_config get device_idle use_mode_manager; wl
echo "== T1 zwykly sen 60 s"; on; off; sen 6
echo "== T2 quickdoze trybu menedzera"; on; s cmd deviceidle force-modemanager-quickdoze true; wl; off; sen 12; wl
echo "== T2b ekran wlaczony i znowu zgaszony"; on; st; off; sen 9
echo "== T2c ruch"; s cmd deviceidle motion; st; sleep 5; st
echo "== T2d cofniecie"; on; s cmd deviceidle unforce; wl; off; sen 4
echo "== T3 schodki step deep bez force"; on; off; sleep 3; for i in 1 2 3 4 5 6; do s cmd deviceidle step deep; st; done; wl
echo "-- ruch"; s cmd deviceidle motion; st
echo "-- znowu schodki, potem ekran"; for i in 1 2 3 4 5 6; do case "$(s cmd deviceidle get deep)" in IDLE) break;; esac; s cmd deviceidle step deep; done; st; on; st
ile() { s logcat -d -s SEN:I > proba/out/sen-$1.txt; for k in "exact siec ok" "exact siec brak" "awi siec ok" "awi siec brak" "clock siec ok" "clock siec brak" "siec ok" "siec brak"; do echo "  $1 $k: $(grep -c "budzik $k" proba/out/sen-$1.txt)"; done; echo "  muzyka: ok $(grep -c 'muzyka.*siec ok' proba/out/sen-$1.txt) brak $(grep -c 'muzyka.*siec brak' proba/out/sen-$1.txt) $(grep muzyka proba/out/sen-$1.txt | tail -1)"; }
ramie() { # nazwa, tryb
  on; s cmd deviceidle unforce >/dev/null; s am force-stop pl.test.hog; s am force-stop pl.test.hog.gra; sleep 2
  s am start -n pl.test.hog.gra/pl.test.hog.Sen --ez muzyka true; sleep 2; s am start -n pl.test.hog/.Sen --ei clock 200; sleep 2; s input keyevent HOME
  [ "$2" = qd ] && s cmd deviceidle force-modemanager-quickdoze true
  off; sleep 5
  [ "$2" = step ] && for i in 1 2 3 4 5 6; do case "$(s cmd deviceidle get deep)" in IDLE) break;; esac; s cmd deviceidle step deep; done
  sleep 65; st; s logcat -c; s dumpsys batterystats --reset >/dev/null; a=$(s cat /proc/stat | head -1); sleep 150; b=$(s cat /proc/stat | head -1)
  echo "== R $1"; st; echo "$a"; echo "$b"; ile $1
  s dumpsys batterystats --checkin > proba/out/bs-$1.txt; grep -c ",wua," proba/out/bs-$1.txt; grep ",wua," proba/out/bs-$1.txt | head -20
  s dumpsys power | grep -A8 "^Wake Locks"; s cmd audio 2>/dev/null | head -1
}
ramie zwykle -; ramie quickdoze qd; ramie schodki step; ramie zwykle2 -; ramie quickdoze2 qd
on; s cmd deviceidle unforce; s cmd battery reset; wl; st; echo KONIEC
