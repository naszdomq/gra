set -x; export RUNNER_TEMP=/tmp/rt; mkdir -p $RUNNER_TEMP wynik
python3 - <<'P' > /tmp/kroki.sh
import yaml
for s in yaml.safe_load(open('.github/workflows/apk.yml'))['jobs']['build']['steps']:
    if 'run' in s: print('(\n' + s['run'] + '\n) || { echo KROK PADŁ; exit 1; }')
P
sed -i 's/chlodnik_nic//' /tmp/kroki.sh; export GITHUB_OUTPUT=/tmp/gho; : > $GITHUB_OUTPUT
bash -e /tmp/kroki.sh 2>&1 | grep -vE "^> Task|^$" | tail -40; ls -R apki | tail -20; cat $GITHUB_OUTPUT
R=app/build/outputs/apk/release/app-release.apk D=app/build/outputs/apk/debug/app-debug.apk
bash test/ci.sh sprawdz $D $D; echo "podmieniona apka wykryta: kod $? (ma być 1)"
mkdir -p cz/wynik-build cz/wynik-lte cz/wynik-sz-37.2-1; cp $R cz/wynik-build/Chlodnik.apk; echo a > cz/wynik-lte/x.txt; echo b > cz/wynik-sz-37.2-1/x.txt
bash test/ci.sh zloz cz nowy; find nowy -type f
