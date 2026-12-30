# proba/testy: nazwy testów (bez .py), jeden w wierszu
mkdir -p wynik proba/out
gradle --no-daemon --parallel --build-cache :app:assembleRelease :hog:assembleGra > proba/out/budowa2.txt 2>&1; tail -3 proba/out/budowa2.txt
adb wait-for-device
for t in $(cat proba/testy); do
  echo "=== $t $(date +%T)"; timeout ${LIMIT:-27m} python3 -u test/$t.py > wynik/test-$t.txt 2>&1; echo "$t kod $? $(date +%T)"
  adb logcat -d | grep -iE "chlodnik|adbd|AndroidRuntime|AdbDebug|ActivityTaskManager: START" | tail -1500 > wynik/logcat-$t.txt; adb logcat -d -b crash > wynik/crash-$t.txt
  adb exec-out screencap -p > wynik/koniec-$t.png
done
adb shell getprop > proba/out/getprop.txt
