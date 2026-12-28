"""Wspólne narzędzia testów na emulatorze."""
import os, re, subprocess, time
P = 'pl.maciek.chlodnik'
G = 'pl.test.hog.gra'
prefix = ''


def sh(*a, check=False):
    r = subprocess.run(['adb', *a], capture_output=True, text=True, timeout=120)
    if check and r.returncode: raise SystemExit(f'{a}: {r.stdout}{r.stderr}')
    return r.stdout + r.stderr


def shot(n):
    with open(f'wynik/{prefix}{n}.png', 'wb') as f:
        f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)


def fail(why):
    shot('blad'); raise SystemExit(why)


def ui():
    # Stary zrzut kasujemy, żeby nieudany odczyt nie udawał aktualnego ekranu.
    return sh('shell', 'rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml')


def wait(fn, sec, what):
    end = time.time() + sec
    while True:
        r = fn()
        if r: return r
        if time.time() > end: fail('nie doczekałem się: ' + what)
        time.sleep(0.5)


def nodes(x):
    for n in re.findall(r'<node [^>]*>', x):
        t, b = re.search(r' text="([^"]*)"', n), re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if t and b: yield t.group(1), [int(v) for v in b.groups()]


def down(): sh('shell', 'input', 'swipe', '500', '1500', '500', '900', '400')


def find(rx, tries=8, scroll=False):
    """Zwraca (tekst, granice) pierwszego pasującego elementu na ekranie."""
    for _ in range(tries):
        x = ui()
        if "isn't responding" in x and rx != '^Wait$':  # zawieszony pulpit emulatora
            tap('^Wait$'); x = ui()
        for t, b in nodes(x):
            if re.search(rx, t): return t, b
        if scroll: down()
        time.sleep(0.4 if scroll else 1)
    fail('nie ma na ekranie: ' + rx)


def tap(rx, tries=8, scroll=False, after=0.7):
    t, (x1, y1, x2, y2) = find(rx, tries, scroll)
    sh('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(after)
    print('stuknięto', t, flush=True)


def app(fresh=False):
    """fresh = wyjdź najpierw na pulpit, żeby apka na nowo odczytała zgody."""
    if fresh: sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(1)
    sh('shell', 'am', 'start', '-W', '-n', P + '/.MainActivity')
    find('^Winowajcy$')


def tab(name): tap(f'^{name}$')  # zakładka zawsze otwiera się od góry


def idle():
    """Teraz: poczekaj, aż skończy się bieżąca praca."""
    tab('Teraz'); find('^(Znajdź przyczynę|Sprawdź ponownie)$', tries=40)


def prefs(name='chlodnik'): return sh('shell', 'su', '0', 'cat', f'/data/data/{P}/shared_prefs/{name}.xml')
def low(): return sh('shell', 'settings', 'get', 'global', 'low_power').strip()
def bri(): return int(sh('shell', 'settings', 'get', 'system', 'screen_brightness').strip())
def temp(t): sh('shell', 'dumpsys', 'battery', 'set', 'temp', str(t))


def no_crash():
    crash = [l for l in sh('logcat', '-d', '-b', 'crash').splitlines() if P in l]
    assert not crash, crash


def cpu_idle():
    def read(): return [int(v) for v in sh('shell', 'head -1 /proc/stat').split()[1:9]]
    try:
        a = read(); time.sleep(3); b = read()
        d = [y - x for x, y in zip(a, b)]
        return (d[3] + d[4]) / max(1, sum(d)) > 0.7
    except (ValueError, IndexError):
        return False


def begin(pre):
    global prefix
    prefix = pre
    os.makedirs('wynik', exist_ok=True)
    sh('wait-for-device')
    wait(lambda: sh('shell', 'getprop', 'sys.boot_completed').strip() == '1', 120, 'rozruch')
    sh('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
    sh('shell', 'settings', 'put', 'global', 'heads_up_notifications_enabled', '0')  # nie zasłania przycisków
    sh('shell', 'settings', 'put', 'system', 'screen_off_timeout', '1800000')
    # Rozruch skończony, gdy procesor odpoczywa w dwóch pomiarach z rzędu. Najwyżej minuta, jak dawniej.
    quiet, end = 0, time.time() + 60
    while quiet < 2 and time.time() < end: quiet = quiet + 1 if cpu_idle() else 0
    sh('logcat', '-c'); sh('logcat', '-b', 'crash', '-c')
    for a in ['app/build/outputs/apk/release/app-release.apk', 'hog/build/outputs/apk/debug/hog-debug.apk', 'hog/build/outputs/apk/gra/hog-gra.apk']:
        print(sh('install', '-r', a, check=True), flush=True)
    sh('shell', 'pm', 'grant', P, 'android.permission.POST_NOTIFICATIONS')
    sh('shell', 'dumpsys', 'deviceidle', 'whitelist', '+' + P)


def ready():
    """Zgody, kabel odłączony, stała jasność 200."""
    for op in ['GET_USAGE_STATS', 'WRITE_SETTINGS']: sh('shell', 'appops', 'set', P, op, 'allow')
    sh('shell', 'dumpsys', 'battery', 'unplug'); temp(250)
    sh('shell', 'settings', 'put', 'system', 'screen_brightness_mode', '0'); sh('shell', 'settings', 'put', 'system', 'screen_brightness', '200')


def module(): return 'chlodnik_modul' in sh('shell', 'ps -A')
def adb_wifi(): return sh('shell', 'settings', 'get', 'global', 'adb_wifi_enabled').strip()


def dim_on():
    """Ściemnianie jest domyślnie wyłączone, a testy sprawdzają też jego cofanie."""
    tab('Więcej'); tap('^Ściemniaj też ekran$', tries=15, scroll=True); assert 'name="dim" value="true"' in prefs(), prefs()


def pair():
    sh('shell', 'svc', 'wifi', 'enable')
    wait(lambda: 'Wifi is connected' in sh('shell', 'cmd', 'wifi', 'status'), 60, 'Wi-Fi')
    sh('shell', 'settings', 'put', 'global', 'development_settings_enabled', '1')

    # --- parowanie ---
    app(); tab('Więcej'); shot('1-wiecej'); tap('^Połącz$', scroll=True, after=2); shot('2-opcje')
    tap('^Wireless debugging$', tries=14, scroll=True, after=2); shot('2b')
    if 'Pair device with pairing code' not in ui(): tap('^(Use wireless debugging|OFF|Off)$', after=2)
    if 'Always allow on this network' in ui(): tap('Always allow on this network'); tap('^(Allow|ALLOW)$', after=2)
    shot('2c'); tap('^Pair device with pairing code$', scroll=True)
    code = wait(lambda: re.search(r'text="(\d{6})"', ui()), 20, 'kod parowania').group(1); print('kod odczytany', flush=True); shot('3-kod')
    time.sleep(2)  # apka musi znaleźć okienko z kodem w sieci
    sh('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(1); shot('3b-powiadomienie')
    tap('(?i)^wpisz kod$', tries=12, after=2); sh('shell', 'input', 'text', code); time.sleep(1); shot('3c-wpisany')
    sh('shell', 'input', 'keyevent', '66')
    wait(module, 60, 'moduł po parowaniu'); wait(lambda: adb_wifi() == '0', 30, 'wyłączenie debugowania'); shot('3d-po')
    sh('shell', 'cmd', 'statusbar', 'collapse')
    print('modul:', sh('shell', 'ps -A -o PID,USER,NAME,ARGS | grep chlodnik'), flush=True)
    app(); tab('Więcej'); find('^Pełny dostęp działa$', tries=15); shot('4-polaczony')


# --- tarcza i prawdziwy internet ---
H = 'pl.test.hog'


def probe(pkg):
    """Uruchamia apkę testową w trybie sprawdzania internetu, bez grzania."""
    sh('shell', 'am', 'start', '-W', '-n', pkg + '/pl.test.hog.Hog', '--ez', 'net', 'true')


def hognet(pkg, n=2, fresh=15):
    """'ok' albo 'fail', gdy n ostatnich, świeżych prób dało to samo. Inaczej None."""
    now, got = float(sh('shell', 'date', '+%s').strip()), []
    for l in sh('logcat', '-d', '-v', 'epoch', '-s', 'HOGNET:I').splitlines():
        m = re.search(r'^\s*(\d+\.\d+)\s.*HOGNET\s*:\s*(ok|fail) (\S+)\s*$', l)
        if m and m.group(3) == pkg and now - float(m.group(1)) <= fresh: got.append(m.group(2))
    got = got[-n:]
    return got[0] if len(got) == n and len(set(got)) == 1 else None


def uid(pkg):
    m = re.search(r'^package:%s uid:(\d+)' % re.escape(pkg), sh('shell', 'pm', 'list', 'packages', '-U', pkg), re.M)
    return int(m.group(1)) if m else fail('nie znam uid: ' + pkg)


def vpn_lines():
    """Tylko działające teraz sieci VPN, bez historii."""
    d = sh('shell', 'dumpsys', 'connectivity').partition('Current Networks:')[2].partition('Current network preferences')[0]
    return [l.strip() for l in d.splitlines() if 'NetworkAgentInfo' in l and re.search(r'Transports: [A-Z_|]*VPN', l)]


def in_vpn(pkg):
    """Czy uid apki jest w zakresie działającego VPN-u."""
    u = uid(pkg)
    for l in vpn_lines():
        if re.search(r'\bUid: %d\b' % u, l): return True
        for part in re.findall(r'\bUids: <([^>]*)>', l):
            if any(int(a) <= u <= int(b) for a, b in re.findall(r'(\d+)-(\d+)', part)): return True
    return False


def vpn_dump(name):
    with open(f'wynik/{prefix}vpn-{name}.txt', 'w') as f:
        f.write(sh('shell', 'dumpsys', 'vpn_management') + '\n--- connectivity ---\n' + '\n'.join(vpn_lines()) + '\n')


def service(name): return bool(re.search(r'ServiceRecord\{[^}]*%s/\.%s\b' % (re.escape(P), name), sh('shell', 'dumpsys', 'activity', 'services', P)))


def put_int(key, value, name='chlodnik'):
    """Zmienia ustawienie zatrzymanej apki. Pisze do istniejącego pliku, więc właściciel i prawa zostają."""
    sh('shell', 'am', 'force-stop', P); time.sleep(1)
    path, x = f'/data/data/{P}/shared_prefs/{name}.xml', prefs(name)
    assert '</map>' in x, x
    x = re.sub(r'\s*<int name="%s"[^>]*/>' % re.escape(key), '', x).replace('</map>', f'    <int name="{key}" value="{value}" />\n</map>')
    with open('/tmp/prefs.xml', 'w') as f: f.write(x)
    sh('push', '/tmp/prefs.xml', '/data/local/tmp/prefs.xml', check=True)
    sh('shell', f"su 0 sh -c 'cat /data/local/tmp/prefs.xml > {path}; restorecon {path}'")
    assert f'name="{key}" value="{value}"' in prefs(name), prefs(name)
