import socket, threading, time, subprocess, re, os
import szybko as s
O = 'proba/out/'
def save(n, t):
    with open(O + n, 'w') as f: f.write(t)
def sh(c, sec=90): return s.sh(c, sec)
s.start(hog=True)
print(sh('getprop ro.build.type; id; dumpsys battery unplug; settings put system screen_off_timeout 1800000; svc wifi enable'))
# --- serwer na hoście: leje dane bez końca
def serve():
    x = socket.socket(); x.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); x.bind(('0.0.0.0', 8099)); x.listen(8)
    blob = os.urandom(65536)
    def one(c):
        try:
            while True: c.sendall(blob)
        except OSError: pass
        c.close()
    while True:
        c, _ = x.accept(); threading.Thread(target=one, args=(c,), daemon=True).start()
threading.Thread(target=serve, daemon=True).start()
def rx():  # bajty odebrane przez telefon na wszystkich kartach
    t = sh("cat /proc/net/dev | grep -E 'wlan0|eth0|radio0|rmnet'"); return {l.split(':')[0].strip(): int(l.split(':')[1].split()[0]) for l in t.splitlines() if ':' in l}
def speed(sec=8):
    out = sh(f"(sleep {sec}; pkill -f 'nc 10.0.2.2 8099') & nc 10.0.2.2 8099 </dev/null | dd of=/dev/null bs=16k 2>&1 | tail -2; wait", sec + 40)
    return out.replace('\n', ' ')
print('interfejsy', sh('ip -br addr; ip route get 10.0.2.2; which nc curl tc'))
for n in ['brak', '250000', '400000', '600000', '800000', '1000000', '1500000', 'delete']:
    if n == 'delete': sh('settings delete global ingress_rate_limit_bytes_per_second')
    elif n != 'brak': sh('settings put global ingress_rate_limit_bytes_per_second ' + n)
    time.sleep(1.5); a = rx(); t0 = time.time(); o = speed(); b = rx(); dt = time.time() - t0
    print('LIMIT', n, '|', o, '|', {k: round((b[k] - a.get(k, 0)) / 1000) for k in b}, 'kB', round(dt, 1), 's', flush=True)
    if n == '600000': print(sh('tc -s filter show dev wlan0 ingress; tc -s filter show dev eth0 ingress; tc qdisc; dumpsys connectivity | grep -i -E "ingress|rate" | cut -c1-200 | head'))
print('po usunięciu', sh('settings get global ingress_rate_limit_bytes_per_second'))
# --- granie z sesją, ekran zgaszony
print(sh('am start -W -n pl.test.hog/.Hog --ez cisza true --ez sesja true; sleep 3; input keyevent HOME; sleep 2; getprop debug.tracing.screen_state; input keyevent SLEEP; sleep 4; getprop debug.tracing.screen_state'))
save('power.txt', sh('dumpsys power')); save('sesja.txt', sh('dumpsys media_session')); save('af.txt', sh('dumpsys media.audio_flinger')); save('audio.txt', sh('dumpsys audio'))
print(sh('''for c in "dumpsys power" "dumpsys media_session" "dumpsys media.audio_flinger" "dumpsys audio" "dumpsys thermalservice" "dumpsys location"; do s=$(date +%s%N); $c | wc -c; e=$(date +%s%N); echo "$c $(( (e-s)/1000000 )) ms"; done'''))
print('dzwiek:', s.t('modul', polecenie='raport|dzwiek'))
pid = sh('pidof pl.test.hog'); print('pid', pid)
print(sh(f'''cat /proc/{pid}/task/*/stat | cut -c1-200 | head -40; for p in /sys/devices/system/cpu/cpufreq/policy*; do echo $p $(cat $p/related_cpus) cur $(cat $p/scaling_cur_freq) max $(cat $p/cpuinfo_max_freq); cat $p/stats/time_in_state; done; cat /sys/devices/system/cpu/cpu*/cpu_capacity; head -5 /proc/stat'''))
print(sh('''s=$(date +%s%N); for p in /proc/[0-9]*; do cat $p/cmdline >/dev/null 2>&1; done; e=$(date +%s%N); echo "cmdline wszystkich $(ls -d /proc/[0-9]* | wc -l) $(( (e-s)/1000000 )) ms"'''))
# --- trim
for l in ['RUNNING_CRITICAL', 'RUNNING_CRITICAL', 'COMPLETE']: print('trim', l, sh(f'am send-trim-memory pl.test.hog {l}; echo kod $?')[:300])
print('trim pid', sh(f'am send-trim-memory {pid} RUNNING_CRITICAL; echo kod $?')[:300])
# --- cieplny
print(sh('cmd thermalservice override-status 3; echo kod $?; dumpsys thermalservice | grep -E "Override|Thermal Status"; cmd thermalservice reset; dumpsys thermalservice | grep -E "Override|Thermal Status"'))
# --- oszczędzanie, lepkość, kabel
G = 'settings get global low_power; settings get global low_power_sticky; dumpsys power | grep -E "Battery Saver is currently|mSettingBatterySaverEnabledSticky=|mState="'
print('oszcz', sh(f'cmd power set-mode 1; echo kod $?; {G}')); print('lepkość 0', sh(f'settings put global low_power_sticky 0; sleep 1; {G}'))
print('kabel', sh(f'dumpsys battery set ac 1; sleep 2; {G}')); print('bez kabla', sh(f'dumpsys battery set ac 0; sleep 2; {G}'))
print('off', sh(f'cmd power set-mode 0; {G}; dumpsys battery reset; sleep 1; cmd power set-mode 1; echo kod z kablem $?; {G}; dumpsys battery unplug'))
# --- klawisz pauzy: ślad w logu i w dumpsys
sh('logcat -c'); print(sh('cmd media_session dispatch pause; sleep 2; dumpsys media_session | grep -E "Media button session|state=|package="; dumpsys power | grep "\'Audio"; logcat -d -v epoch | grep -iE "MediaSessionService|MediaFocus|AudioService" | tail -30'))
save('audio2.txt', sh('dumpsys audio'))
print(sh('am force-stop pl.test.hog; sleep 2; dumpsys media_session | grep -E "Media button session|state=|package="; dumpsys power | grep "\'Audio"'))
print(sh('input keyevent WAKEUP; sleep 1; getprop debug.tracing.screen_state'))
s.end()
