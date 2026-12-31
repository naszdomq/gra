"""Szybkie testy bez parowania: wersja debug z odbiornikiem testowym i moduł uruchomiony wprost z powłoki.

    import szybko as s
    s.start()                                   # instaluje apkę, włącza moduł i strażnika
    s.t('look', id='karty')                     # wywołuje kod apki i zwraca to, co oddał
    s.t('wpis', app='com.android.chrome', cpu='com.android.chrome=150')
"""
import re, secrets, subprocess, time
P = 'pl.maciek.chlodnik'
APK = 'app/build/outputs/apk/debug/app-debug.apk'  # wersja dla użytkownika nie ma TestReceiver
HOG = 'hog/build/outputs/apk/debug/hog-debug.apk'


def sh(cmd, sec=90):
    """Polecenie w powłoce telefonu."""
    try:
        r = subprocess.run(['adb', 'shell', cmd], capture_output=True, text=True, errors='replace', timeout=sec)
        return (r.stdout + r.stderr).strip()
    except subprocess.TimeoutExpired:
        return 'CZAS MINĄŁ: ' + cmd[:80]


def q(s): return "'" + str(s).replace("'", "'\\''") + "'"


def t(co, sec=110, **k):
    """Polecenie dla TestReceiver. int -> --ei, bool -> --ez, float -> --ef, reszta -> --es."""
    a = f'am broadcast --receiver-foreground --allow-background-activity-starts -n {P}/.TestReceiver --es co {q(co)}'
    for n, v in k.items():
        a += f' --ez {n} {str(v).lower()}' if isinstance(v, bool) else f' --ei {n} {v}' if isinstance(v, int) else f' --ef {n} {v}' if isinstance(v, float) else f' --es {n} {q(v)}'
    out = sh(a, sec)
    m = re.search(r'Broadcast completed: result=0(?:, data="(.*)")?\s*$', out, re.S)
    return (m.group(1) or '') if m else 'BEZ ODPOWIEDZI: ' + out[-600:]


def module(port=39871):
    key = secrets.token_hex(32)
    apk = sh(f'pm path {P}').split('package:')[1].split('\n')[0].strip()
    sh('pkill -f chlodnik_modul; sleep 1')
    sh(f"CHLODNIK_KEY={key} CLASSPATH='{apk}' setsid app_process /system/bin --nice-name=chlodnik_modul {P}.core.Daemon {port} '{apk}' </dev/null >/dev/null 2>&1 & sleep 2")
    for _ in range(8):
        r = t('lacze', port=port, klucz=key)
        if r == 'ready=true': return r
        time.sleep(1)
    raise SystemExit('moduł nie odpowiada: ' + r)


def start(hog=False, animations=True):
    sh('settings put global development_settings_enabled 1')
    if animations:  # uruchamiacz emulatora wyłącza animacje, a na telefonie są włączone
        for x in ('window_animation_scale', 'transition_animation_scale', 'animator_duration_scale'): sh(f'settings put global {x} 1')
    for a in [APK] + ([HOG] if hog else []):
        r = subprocess.run(['adb', 'install', '-r', '-g', a], capture_output=True, text=True, timeout=180)
        if 'Success' not in r.stdout: raise SystemExit(r.stdout + r.stderr)
    sh(f'pm grant {P} android.permission.WRITE_SECURE_SETTINGS; am start -n {P}/.HomeActivity; sleep 4')
    module()
    t('straznik')
    time.sleep(2)


LIMIT = 'ingress_rate_limit_bytes_per_second'
NORMAL = {'window_animation_scale': ['1', '1.0'], 'transition_animation_scale': ['1', '1.0'], 'animator_duration_scale': ['1', '1.0'], LIMIT: ['-1', 'null'],
          'low_power': ['0', 'null'], 'low_power_sticky': ['0', 'null'], 'adb_wifi_enabled': ['0', 'null'],
          'cieplo': ['false'], 'uspienie': ['false'], 'siec': ['chain:disabled'], 'synchronizacja': ['true']}
READ = ('for k in ' + ' '.join(k for k in NORMAL if '_' in k) + '; do echo $k=$(settings get global $k); done;'
        "echo cieplo=$(dumpsys thermalservice | grep IsStatusOverride | cut -d' ' -f2); echo uspienie=$(cmd deviceidle get force); echo siec=$(cmd connectivity get-chain3-enabled);"
        "echo synchronizacja=$(dumpsys content | grep -m1 -o 'Auto sync: u0=[a-z]*' | cut -d= -f2)")


def wrong():
    """Co w telefonie nie jest takie jak zwykle."""
    d = dict(l.split('=', 1) for l in sh(READ).splitlines() if '=' in l)
    return {k: d.get(k, 'BRAK ODCZYTU') for k, ok in NORMAL.items() if d.get(k) not in ok}


def clean():
    """Siłą przywraca normę, żeby jedna luka nie zepsuła następnych prób."""
    sh(f'settings put global animator_duration_scale 1; settings put global {LIMIT} -1; settings put global low_power 0; settings put global low_power_sticky 0; settings put global adb_wifi_enabled 0;'
       'cmd thermalservice reset; cmd deviceidle unforce; cmd connectivity set-chain3-enabled false')


def reboot(sec=240):
    """Prawdziwy restart telefonu; wraca, gdy Android skończył się uruchamiać."""
    old = sh('cat /proc/sys/kernel/random/boot_id'); t0 = time.time()
    subprocess.run(['adb', 'reboot'], timeout=60)
    while time.time() - t0 < sec:
        time.sleep(3)
        if sh('getprop sys.boot_completed', 10) == '1' and sh('cat /proc/sys/kernel/random/boot_id', 10) not in ('', old):
            print(f'telefon wstał po {time.time() - t0:.0f} s', flush=True); return True
    raise SystemExit('telefon nie wstał po restarcie')


def file(name):
    """Plik apki (tylko wersja debug)."""
    return sh(f'run-as {P} cat files/{name}')


def report(sec=100):
    """Robi raport i zwraca cały tekst."""
    sh(f'run-as {P} rm -f files/raport.txt')
    t('raport')
    end = time.time() + sec
    while time.time() < end:
        time.sleep(3)
        r = file('raport.txt')
        if '== DANE ==' in r: return r
    return 'RAPORT NIE POWSTAŁ'


def cpu(sec=5, *names):
    """Procent rdzenia procesów, których nazwa zawiera któryś z napisów."""
    c = "for p in $(ps -A -o PID,NAME | grep -E '" + '|'.join(names) + "' | awk '{print $1}'); do echo \"$p $(tr '\\0' ' ' </proc/$p/cmdline | cut -c1-70)|$(cut -d')' -f2- /proc/$p/stat | awk '{print $12+$13}')\"; done"
    def f():
        d = {}
        for l in sh(c).splitlines():
            k, _, v = l.rpartition('|')
            if v.strip().isdigit(): d[k] = int(v)
        return d
    a, t0 = f(), time.time(); time.sleep(sec); b, dt = f(), time.time() - t0
    return {k.split(' ', 1)[-1].strip(): round((v - a.get(k, v)) / dt) for k, v in b.items() if v - a.get(k, v) > dt}


def shot(n):
    with open(f'wynik/{n}.png', 'wb') as f: f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)


def check(what, ok, more=''):
    print(('OK   ' if ok else 'ZLE  ') + what + (f' | {more}' if more != '' else ''), flush=True)
    if not ok: check.bad.append(what)
check.bad = []


def end():
    print('TEST ZALICZONY' if not check.bad else 'TEST NIEZALICZONY: ' + '; '.join(check.bad), flush=True)
    raise SystemExit(1 if check.bad else 0)
