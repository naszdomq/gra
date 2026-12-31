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
schodki() { for i in 1 2 3 4 5 6; do d=$(s cmd deviceidle get deep); case "$d" in IDLE) break;; esac; s cmd deviceidle step deep; done; }
echo "== A force-idle kontra ekran"; on; off; s cmd deviceidle force-idle deep; st; on; echo "ekran wlaczony:"; st; s cmd deviceidle unforce; st
echo "== B schodki kontra ekran"; off; sleep 3; schodki; st; on; echo "ekran wlaczony:"; st
ile() { s logcat -d -s SEN:I > proba/out/sen-$1.txt; for k in "exact siec ok" "exact siec brak" "awi siec ok" "awi siec brak" "clock siec ok" "clock siec brak" "siec ok" "siec brak"; do echo "  $1 $k: $(grep -c "budzik $k" proba/out/sen-$1.txt)"; done; echo "  muzyka: ok $(grep -c 'muzyka.*siec ok' proba/out/sen-$1.txt) brak $(grep -c 'muzyka.*siec brak' proba/out/sen-$1.txt) $(grep muzyka proba/out/sen-$1.txt | tail -1)"; }
ramie() { # nazwa, tryb, rozbieg
  on; s cmd deviceidle unforce >/dev/null; s am force-stop pl.test.hog; s am force-stop pl.test.hog.gra; sleep 2
  s am start -n pl.test.hog.gra/pl.test.hog.Sen --ez muzyka true >/dev/null; sleep 2; s am start -n pl.test.hog/.Sen >/dev/null; sleep 2; s input keyevent HOME
  off; sleep 5; [ "$2" = step ] && schodki
  sleep $3; echo "== R $1"; st; s logcat -c; s dumpsys batterystats --reset >/dev/null; sleep 150; st
  ile $1; grep -i clock proba/out/sen-$1.txt
  s dumpsys batterystats --checkin > proba/out/bs-$1.txt; grep ",wua," proba/out/bs-$1.txt
  if [ "$2" = step ]; then
    s logcat -c; echo "-- oddech 20 s"; schodki; st; s cmd deviceidle step deep; sleep 20; s cmd deviceidle step deep; st; ile $1-oddech
    s logcat -c; sleep 60; echo "-- po oddechu 60 s"; st; ile $1-po
    echo "-- ruch i ponowne schodki"; s cmd deviceidle motion; st; schodki; st
  fi
}
ramie zwykle - 65; ramie schodki step 65; ramie lekki - 290; ramie schodki2 step 65
on; s cmd deviceidle unforce; s cmd battery reset; st; echo KONIEC
