#!/bin/bash
# Kroki budowy z .github/workflows/apk.yml w jednym miejscu, żeby dało się je sprawdzić na poligonie i lokalnie.
#   ci.sh sprawdz RELEASE DEBUG        w wersji dla użytkownika nie ma TestReceiver ani trybu debug
#   ci.sh e2e NAZWA                    jeden długi test z zapisem do wynik/
#   ci.sh szybkie ETYKIETA PLIKI…      kilka testów sz_*.py w jednym emulatorze
#   ci.sh zloz CZESCI CEL              składa pliki wszystkich zadań w jeden katalog wynik
set -uo pipefail
pip install -q websocket-client >/dev/null 2>&1 || true
mkdir -p wynik
ruszyl() { touch "${RUNNER_TEMP:-/tmp}/ruszyl"; adb wait-for-device; }  # znak, że emulator wstał i nie ma czego ponawiać
case "$1" in
sprawdz)
  python3 - "$2" "$3" <<'P'
import sys, zipfile
def ma(apk, napis):
    """W których plikach jest napis. Manifest trzyma napisy w UTF-16 albo UTF-8, a dex w UTF-8."""
    z = zipfile.ZipFile(apk)
    return [n for n in z.namelist() if (n == 'AndroidManifest.xml' or n.endswith('.dex')) and any(napis.encode(k) in z.read(n) for k in ('utf-8', 'utf-16-le'))]
wydanie, proba = ma(sys.argv[1], 'TestReceiver'), ma(sys.argv[2], 'TestReceiver')
print('TestReceiver w wersji dla użytkownika:', wydanie, '| w testowej:', proba)
# Druga część sprawdza samo sprawdzenie: gdyby nie widziało odbiornika tam, gdzie jest, nic by nie znaczyło.
sys.exit(0 if not wydanie and 'AndroidManifest.xml' in proba and any(n.endswith('.dex') for n in proba) and ma(sys.argv[1], 'WatchService') else '::error::zła wersja apki do wydania')
P
  [ $? = 0 ] || exit 1
  aapt2=$(ls "${ANDROID_HOME:-/nie}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)
  if [ -n "$aapt2" ]; then
    "$aapt2" dump badging "$2" > "${RUNNER_TEMP:-/tmp}/badging" || exit 1
    if grep -q '^application-debuggable' "${RUNNER_TEMP:-/tmp}/badging"; then echo '::error::wersja debug w wydaniu'; exit 1; fi
    echo 'wersja dla użytkownika nie jest debug'
  fi;;
e2e)
  ruszyl; timeout 24m python3 -u "test/e2e_$2.py" 2>&1 | tee "wynik/test-$2.txt"; r=$?
  adb logcat -d | grep -iE "chlodnik|adbd|AndroidRuntime" | tail -500 > "wynik/logcat-$2.txt"
  exit $r;;
szybkie)
  ruszyl; shift; timeout 26m python3 -u test/zestaw.py "$@" 2>&1 | tee -a "wynik/szybkie-$1.txt";;
zloz)
  for d in "$2"/wynik-build "$2"/wynik-*; do
    [ -d "$d" ] || continue
    c=$(basename "$d"); c=${c#wynik-}
    (cd "$d" && find . -type f -printf '%P\n') | while IFS= read -r f; do
      cel="$3/$f"
      if [ -e "$cel" ]; then cmp -s "$d/$f" "$cel" && continue; cel="$3/$(dirname "$f")/$c-$(basename "$f")"; fi  # ta sama nazwa w dwóch zadaniach
      mkdir -p "$(dirname "$cel")"; cp "$d/$f" "$cel"
    done
  done;;
*) sed -n 2,7p "$0"; exit 1;;
esac
