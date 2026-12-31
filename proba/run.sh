D=$(cd "$(dirname "$0")"; pwd); cd $D; W=/tmp/tb; mkdir -p $W/a $W/m; S=${ANDROID_HOME:-$ANDROID_SDK_ROOT}
B=$(ls -d $S/build-tools/* | grep -v rc | sort -V | tail -1); J=$(ls $S/platforms/android-3[56]/android.jar | sort -V | tail -1); echo $B $J
sed 's/IBinder.class.getMethods/Class.forName("android.os.BinderProxy").getMethods/' mod/Puls.java > $W/Puls.java
javac -nowarn -source 17 -target 17 -cp $J -d $W/a app/pl/test/praca/*.java && javac -nowarn -source 17 -target 17 -cp $J -d $W/m $W/Puls.java || exit 1
$B/aapt2 link -o $W/a.apk --manifest AndroidManifest.xml -I $J || exit 1
$B/d8 --min-api 30 --lib $J --output $W $(find $W/a -name '*.class') && (cd $W && zip -q a.apk classes.dex)
mkdir -p $W/md; $B/d8 --min-api 30 --lib $J --output $W/md $(find $W/m -name '*.class'); (cd $W/md && zip -q ../puls.jar classes.dex)
$B/zipalign -f 4 $W/a.apk $W/b.apk; keytool -genkeypair -keystore $W/k -storepass testtest -keypass testtest -alias t -keyalg RSA -dname CN=t -validity 99 2>/dev/null
$B/apksigner sign --ks $W/k --ks-pass pass:testtest $W/b.apk; adb install -r $W/b.apk; adb push $W/puls.jar /data/local/tmp/ >/dev/null
adb shell 'getprop ro.build.type; getprop ro.build.version.release; svc power stayon true; wm dismiss-keyguard; dumpsys activity settings | grep -i -E "freez" | head'
sleep 40; adb logcat -G 8M; SS=$(adb shell pidof system_server)
start(){ adb shell am force-stop pl.test.praca; adb shell am start -W -n pl.test.praca/.Praca "$@" | grep -E 'Status|Error'; sleep 6; P=$(adb shell pidof pl.test.praca | tr -d '\r'); echo "pid $P"; }
zap(){ adb shell am broadcast -a pl.test.praca.D --es n "$1" >/dev/null; sleep 1; }
arm(){ echo "== $1"; zap start; adb shell "CLASSPATH=/data/local/tmp/puls.jar app_process / Puls $P $2 $3 $4 $5 $6 $7 $SS" 2>&1 | head -8; zap "$1"; adb logcat -d -s PRACA | grep "$1 pid" | tail -1 | sed 's/.*PRACA *: /  apka: /'; echo "  pid teraz $(adb shell pidof pl.test.praca)"; }
start
arm bez1 0 0 25 700 nic 0
arm p40_s60 40 60 25 700 binder 0
arm p60_s40 60 40 25 700 binder 0
arm p100_s100 100 100 25 700 binder 0
arm p200_s100 200 100 25 700 binder 0
arm p100_s200 100 200 25 700 binder 0
arm p200_s200 200 200 25 700 binder 0
arm p500_s500 500 500 25 700 binder 0
arm p60_s40_exec 60 40 25 700 exec 0
arm p200_s200_budzdotykiem 200 200 40 5000 binder 1500
arm bez2 0 0 25 700 nic 0
arm dlugo_p200_s200 200 200 240 700 binder 0
echo "== TLO"; adb shell input keyevent HOME; sleep 5; adb shell cat /proc/$P/oom_score_adj
arm tlo_bez 0 0 20 0 nic 0
arm tlo_p200_s200 200 200 25 0 binder 0
arm tlo_p100_s400 100 400 25 0 binder 0
echo "== ANR i zabicia dotad"; adb logcat -d -b events | grep -E 'am_anr|am_kill|am_crash' | grep praca; adb shell dumpsys activity exit-info pl.test.praca | grep -E 'reason|description' | head
echo "== WYWOLANIE Z ZEWNATRZ"; start
(for i in $(seq 1 12); do sleep 1; adb shell content query --uri content://pl.test.praca.p 2>&1 | head -2; done) & arm obcy 200 200 20 0 binder 0; wait
echo "== OBRAZ Z INNEGO PROCESU"; start --es rys 1 --ei w 1
arm obraz 200 200 20 0 binder 0; adb logcat -d -s PRACA | grep rys | tail -4
adb shell dumpsys activity exit-info pl.test.praca | grep -E 'reason|description' | head -12
echo "== CZUJNIK DOTYKU"; adb shell 'timeout 12 getevent -lt -c 4; echo kod $?' > $W/ge & sleep 3; adb emu event mouse 500 1200 0 1; sleep 0.2; adb emu event mouse 500 1200 0 0; wait; cat $W/ge
adb shell 'id; ls -lZ /dev/input | head -5; dumpsys battery | grep temp'
adb logcat -d | grep -E 'ANR in|Sync transaction|outstanding txns|sync transactions while' | tail -8
