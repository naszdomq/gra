export RUNNER_TEMP=/tmp; mkdir -p wynik proba/out
gradle --no-daemon --parallel --build-cache :app:assembleRelease :hog:assembleGra > proba/out/budowa2.txt 2>&1
export APK=$(cat proba/apk 2>/dev/null)
for t in $(cat proba/testy); do bash test/ci.sh e2e $t > /dev/null; echo "$t kod $? $SECONDS s"; done
bash test/ci.sh szybkie user sz_awarie.py; echo "awarie kod $?"
