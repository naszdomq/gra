adb wait-for-device; sleep 5; mkdir -p wynik
PYTHONPATH=test python3 -u test/sz_wyjscie.py; echo "KOD $?"
adb logcat -d | grep -iE "chlodnik|HOGTLO|AndroidRuntime" | tail -200 > proba/out/logcat.txt
# koszt zamrożenia i zabicia apki z większą pamięcią
H=pl.test.hog; PUSH="am broadcast -a x -n $H/.Tlo\\\$Odbior --ei ile 4 --ei mb 120"
t() { adb shell 'for p in $(pidof system_server lmkd kswapd0); do cut -d")" -f2- /proc/$p/stat | cut -d" " -f13,14; done | tr "\n" " "'; echo; }
adb shell am force-stop $H; adb shell "am start -W -n $H/.Tlo --es tryb zwykla; input keyevent HOME"; adb shell "$PUSH" >/dev/null
sleep 75; adb shell "grep -E 'RssAnon|VmSwap' /proc/\$(pidof $H)/status"
echo "spokoj"; t; sleep 60; t
echo "zamrozenie i odmrozenie x10"; t; for i in 1 2 3 4 5 6 7 8 9 10; do adb shell "am unfreeze $H >/dev/null; sleep 3; am freeze $H >/dev/null; sleep 3"; done; t; adb shell "grep -E 'RssAnon|VmSwap' /proc/\$(pidof $H)/status"
echo "start i zabicie x10"; t; for i in 1 2 3 4 5 6 7 8 9 10; do adb shell "$PUSH >/dev/null; sleep 3; cut -d')' -f2- /proc/\$(pidof $H)/stat | cut -d' ' -f13,14; am kill $H; sleep 3"; done; t
