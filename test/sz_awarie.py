"""Najgorsze chwile na awarię: w połowie zmiany. Po każdej telefon ma sam wrócić do normy, bez stukania.

Zmiany wchodzą tak jak w apce (Temp i moduł). Limity czasu: strażnik w powłoce działa od razu, moduł zauważa brak apki w 30 s.
# czas: 9
"""
import socket, subprocess, threading, time
import szybko as s
P, H = s.P, 'pl.test.hog'
LIMIT = 'ingress_rate_limit_bytes_per_second'
NORMAL = {'window_animation_scale': ['1', '1.0'], 'transition_animation_scale': ['1', '1.0'], 'animator_duration_scale': ['1', '1.0'], LIMIT: ['-1', 'null'],
          'low_power': ['0', 'null'], 'low_power_sticky': ['0', 'null'], 'adb_wifi_enabled': ['0', 'null'],
          'cieplo': ['false'], 'uspienie': ['false'], 'siec': ['chain:disabled'], 'synchronizacja': ['true']}
READ = ('for k in ' + ' '.join(k for k in NORMAL if '_' in k) + '; do echo $k=$(settings get global $k); done;'
        "echo cieplo=$(dumpsys thermalservice | grep IsStatusOverride | cut -d' ' -f2); echo uspienie=$(cmd deviceidle get force); echo siec=$(cmd connectivity get-chain3-enabled);"
        "echo synchronizacja=$(dumpsys content | grep -m1 -o 'Auto sync: u0=[a-z]*' | cut -d= -f2)")


def wrong():
    """Co w telefonie nie jest takie jak zwykle."""
    d = dict(l.split('=', 1) for l in s.sh(READ).splitlines() if '=' in l)
    return {k: d.get(k, 'BRAK ODCZYTU') for k, ok in NORMAL.items() if d.get(k) not in ok}


def server():
    """Komputer testów wysyła 3 MB każdemu, kto się połączy: prawdziwa prędkość internetu telefonu."""
    l = socket.create_server(('0.0.0.0', 0))
    def one(c):
        with c:
            try: c.sendall(bytes(3_000_000))
            except OSError: pass
    def loop():
        while True: threading.Thread(target=one, args=(l.accept()[0],), daemon=True).start()
    threading.Thread(target=loop, daemon=True).start()
    return l.getsockname()[1]


PORT = server()


def speed():
    """MB na sekundę z komputera testów."""
    t0 = time.time(); n = s.sh(f'nc 10.0.2.2 {PORT} </dev/null | wc -c')
    return round(int(n) / 1e6 / (time.time() - t0), 2) if n.isdigit() else 0.0  # nie zdążyło w 90 s


def change():
    a = [s.t('chwilowe', klucz='animator_duration_scale', wartosc='0'), s.t('chwilowe', klucz=LIMIT, wartosc='1000000')]
    out = [s.t('modul', polecenie=x) for x in ('tw|goraczka|on', 'idle|1', f'cisza|1|{H}')]
    w = wrong(); s.check('zmiany naprawdę weszły', a == ['true', 'true'] and {'animator_duration_scale', LIMIT, 'cieplo', 'uspienie', 'siec'} <= set(w), f'{a} {out} {w}')


def back(what, sec, t0=None):
    """Czeka, aż wszystko wróci, i mówi, ile to trwało."""
    t0 = t0 or time.time()
    while wrong() and time.time() - t0 < sec: time.sleep(1)
    w = wrong(); s.check(f'{what}: telefon wrócił do normy', not w, w or f'po {time.time() - t0:.0f} s')
    if w:  # jedna luka nie może zepsuć następnych prób
        print(s.sh('cat /data/local/tmp/chlodnik_cofnij; ps -A -o PID,PPID,USER,ARGS | grep -E "chlodnik|read x"'))
        s.sh(f'settings put global animator_duration_scale 1; settings put global {LIMIT} -1; cmd thermalservice reset; cmd deviceidle unforce; cmd connectivity set-chain3-enabled false; settings put global adb_wifi_enabled 0')


def modules(): return s.sh('ps -A -o PID,ARGS | grep -E "chlodnik_modul|chlodnik_cofnij" | grep -v grep')
def pid(): return s.sh(f'pidof {P}')


# --- wyjście: spokojny telefon ---
s.start(hog=True)
s.sh('dumpsys battery unplug; dumpsys battery set -f temp 300')
print('przed:', wrong(), 'prędkość MB/s', speed(), flush=True)
s.check('na początku telefon jest w normie', not wrong(), wrong())

# --- zwykłe cofnięcie, a przy okazji: czy limit naprawdę zwalnia i naprawdę znika ---
change(); slow = speed()
s.check('apka cofa sama', s.t('cofnij') == 'true')
for x in ('tw|goraczka|off', 'idle|0', f'cisza|0|{H}'): s.t('modul', polecenie=x)
back('zwykły koniec', 5); fast = speed()
s.check('limit internetu działał i zniknął', slow < 0.8 and fast > 1, f'{slow} -> {fast} MB/s')
s.check('po cofnięciu nie ma obietnic', 'No such file' in s.sh('ls /data/local/tmp/chlodnik_cofnij'))

# --- system nagle zabija moduł ---
change(); s.sh('pkill -9 -f chlodnik_modul'); back('zabity moduł', 15)
time.sleep(2); s.check('po zabitym module nic nie zostało', not modules(), modules())

# --- moduł ginie razem ze strażnikiem, a apka jest zatrzymana: sprząta następny moduł ---
s.module(); change(); s.sh(f'am force-stop {P}; kill -9 $(ps -A -o PID,ARGS | grep -E "chlodnik_modul|chlodnik_cofnij" | grep -v grep | awk \'{{print $1}}\')'); time.sleep(3)
s.check('nikt nie został', not modules() and wrong(), modules()); s.sh(f'am start -n {P}/.HomeActivity; sleep 3'); s.module(); back('następny moduł sprząta', 15)

# --- wymuszone zatrzymanie i awaria apki ---
s.t('straznik'); change(); s.sh(f'am force-stop {P}'); back('zatrzymana apka', 45)
s.sh(f'am start -n {P}/.HomeActivity; sleep 3'); s.module(); s.t('straznik'); change()
old = pid(); s.sh(f'am crash {P}'); back('awaria apki', 45); time.sleep(5)
s.check('strażnik wstał po awarii', pid() and pid() != old, f'{old} -> {pid()}')

# --- apka bez zgody na ustawienia nie umiałaby nic cofnąć po restarcie, więc niczego nie zmienia ---
s.sh(f'am start -n {P}/.HomeActivity; sleep 2'); change(); s.sh(f'pm revoke {P} android.permission.WRITE_SECURE_SETTINGS; sleep 2')
s.check('bez zgody cofa przez moduł', s.t('cofnij') == 'true')
for x in ('tw|goraczka|off', 'idle|0', f'cisza|0|{H}'): s.t('modul', polecenie=x)
back('odebrana zgoda', 5); r = s.t('chwilowe', klucz=LIMIT, wartosc='1000000')
s.check('bez zgody apka odmawia', r == 'false' and not wrong(), f'{r} {wrong()}'); s.sh(f'pm grant {P} android.permission.WRITE_SECURE_SETTINGS')

# --- aktualizacja apki ---
s.module(); s.t('straznik'); change(); t0 = time.time()
print(subprocess.run(['adb', 'install', '-r', '-g', s.APK], capture_output=True, text=True).stdout.strip()); back('aktualizacja apki', 45, t0); time.sleep(max(0, 35 - time.time() + t0))
s.check('stary moduł odszedł', not modules(), modules()); s.check('strażnik wstał po aktualizacji', pid() and s.t('pamiec', plik='chwilowe') == '{}', s.t('pamiec', plik='chwilowe'))

# --- odinstalowanie w trakcie chłodzenia ---
s.module(); s.t('straznik'); print(s.t('chlodzenie')); change(); t0 = time.time()
print(subprocess.run(['adb', 'uninstall', P], capture_output=True, text=True).stdout.strip()); back('odinstalowana apka', 45, t0); time.sleep(max(0, 40 - time.time() + t0))
s.check('po odinstalowaniu nic nie zostało', not modules() and 'chlodnik' not in s.sh('ls /data/local/tmp'), modules() + s.sh('ls /data/local/tmp'))

# --- restart telefonu: moduł i strażnik giną, a apka cofa sama ---
s.start(); print('debugowanie:', s.t('debugowanie'), s.sh('settings get global adb_wifi_enabled')); change(); time.sleep(20)  # Android zapisuje świeżą instalację z opóźnieniem
s.reboot(); back('restart telefonu', 200); print(s.sh(f'dumpsys package {P} | grep -m1 stopped='))
s.check('po restarcie cofnęła apka, nie moduł', not modules() and s.t('pamiec', plik='chwilowe') == '{}', s.t('pamiec', plik='chwilowe'))
s.end()
