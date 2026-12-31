mkdir -p wynik; python3 -u proba/proba.py; r=$?; cp wynik/par-* proba/out/ 2>/dev/null; adb logcat -d | grep -iE "adbd|Chlodnik" | tail -40; exit $r
