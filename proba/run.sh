O=proba/out; adb wait-for-device; sleep 5
echo "typ $(adb shell getprop ro.build.type) android $(adb shell getprop ro.build.version.release)"
echo "== etykiety"; adb shell getprop -Z | grep -iE "adb"; echo "== wartosci"; adb shell getprop | grep -iE "adb"
echo "== nasluch"; adb shell "ss -ltnp 2>/dev/null || netstat -ltn" | head -20; adb shell "cat /proc/net/tcp /proc/net/tcp6 | awk '\$4==\"0A\"{print \$2}'"
for p in service.adb.listen_addrs persist.adb.listen_addrs service.adb.tcp.port persist.adb.tcp.port ctl.restart ctl.stop; do
  case $p in *listen*) v="tcp:localhost:5577,tcp:5555";; *port) v=5555;; *) v=nieistnieje;; esac
  echo "-- setprop $p"; adb shell "setprop $p '$v'; echo kod \$?; getprop $p"
done
adb shell "dmesg 2>/dev/null | grep -i 'avc.*adb' | tail -5"
echo "== proba tcpip"; adb devices -l
adb tcpip 5577; sleep 6; adb devices -l; adb kill-server; sleep 2; adb devices -l; sleep 5
timeout 20 adb shell "getprop | grep -iE 'adb.*(port|listen)'; cat /proc/net/tcp /proc/net/tcp6 | awk '\$4==\"0A\"{print \$2}'"
