# telefon użytkownika: adb_enabled=0 przed zakładaniem łatki. Wszystko dzieje się bez połączenia z komputerem.
import sys,time,subprocess
import szybko as s
s.sh('input keyevent KEYCODE_HOME; settings delete global debug_app; pkill -f chlodnik_modul; rm -f /data/local/tmp/a0.txt')
key='ab'*32; apk=s.sh('pm path '+s.P).split('package:')[1].split('\n')[0].strip()
b=f"am broadcast --receiver-foreground -n {s.P}/.TestReceiver --es co"
open('/tmp/a0.sh','w').write(f'''for g in /acct /dev/cg2_bpf /sys/fs/cgroup; do echo $$ > $g/cgroup.procs; done 2>/dev/null
exec >/data/local/tmp/a0.txt 2>&1
CHLODNIK_KEY={key} CLASSPATH='{apk}' setsid app_process /system/bin --nice-name=chlodnik_modul {s.P}.core.Daemon 39872 '{apk}' </dev/null >/dev/null 2>&1 &
sleep 4; {b} lacze --ei port 39872 --es klucz {key} | tail -1
settings put global adb_enabled 0; sleep 3; echo przed adb=$(settings get global adb_enabled) debug=$(settings get global debug_app)
({b} apply --es id chrome | tail -1) & for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25; do echo $i adb=$(settings get global adb_enabled) debug=$(settings get global debug_app); sleep 1; done; wait %2
echo po adb=$(settings get global adb_enabled) debug=$(settings get global debug_app) modul=$(pidof chlodnik_modul); {b} modul --es polecenie 'web\\|stan' | tail -1
settings put global adb_enabled 1
''')
subprocess.run(['adb','push','/tmp/a0.sh','/data/local/tmp/a0.sh'],capture_output=True)
subprocess.run(['adb','shell','setsid sh /data/local/tmp/a0.sh </dev/null >/dev/null 2>&1 & sleep 1'],timeout=20)
time.sleep(60)
for i in range(20):
    [subprocess.run(['adb',k],capture_output=True) for k in ('kill-server','start-server')]; time.sleep(5); r=s.sh('cat /data/local/tmp/a0.txt',20)
    if 'po adb' in r: break
print('=== adb_enabled=0\n'+r)
