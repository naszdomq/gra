"""Wspólne narzędzia testów na emulatorze."""
import os, re, subprocess, time
P = 'pl.maciek.chlodnik'
H = 'pl.test.hog'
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
    tries *= 2 if scroll and tries >= 10 else 1
    for i in range(tries):
        x = ui()
        if "isn't responding" in x and rx != '^Wait$':  # zawieszony pulpit emulatora
            tap('^Wait$'); x = ui()
        for t, b in nodes(x):
            if re.search(rx, t): return t, b
        # Szybkie przewinięcie potrafi przeskoczyć szukany napis, więc drugie pół prób idzie z powrotem.
        if scroll and i >= tries // 2 and tries >= 10: sh('shell', 'input', 'swipe', '540', '900', '540', '1500', '900')
        elif scroll: down()
        time.sleep(0.4 if scroll else 1)
    fail('nie ma na ekranie: ' + rx)


def tap(rx, tries=8, scroll=False, after=0.7):
    t, (x1, y1, x2, y2) = find(rx, tries, scroll)
    sh('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(after)
    print('stuknięto', t, flush=True)


def texts(x=None): return [t for t, _ in nodes(x or ui()) if t]
def back(): sh('shell', 'input', 'keyevent', 'BACK'); time.sleep(1)
def resumed(): return sh('shell', 'dumpsys activity activities | grep -i ResumedActivity')


def home():
    """Najpierw pulpit, żeby apka na nowo odczytała zgody. CLEAR_TOP zamyka ekrany otwarte nad głównym."""
    sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(1)
    sh('shell', 'am', 'start', '-W', '-f', '0x14000000', '-n', P + '/.HomeActivity'); time.sleep(1.5)


def heat(): home(); tap('^Co grzało$', tries=12, scroll=True); find('^Co Chłodnik zrobił$', tries=12, scroll=True)
def options(): home(); tap('^Ustawienia$', tries=12, scroll=True); find('^Apki, których nie ruszać', tries=12, scroll=True)


def unfold():
    """Rozwija w Ustawieniach listę tego, co działa samo."""
    find('^Działa samo: ', tries=12, scroll=True)
    if not any(t.startswith('Pilnuj telefonu w tle') for t in texts()): tap('^Działa samo: ')
    find('^Pilnuj telefonu w tle', scroll=True)


def top():
    """Przewija ekran na początek."""
    for _ in range(4): sh('shell', 'input', 'swipe', '500', '700', '500', '1900', '150')
    time.sleep(0.7)


def report():
    """Jeden przycisk: raport, schowek i okno udostępniania. Zwraca treść z pliku apki."""
    sh('shell', 'su', '0', 'rm', '-f', f'/data/data/{P}/files/raport.txt')
    home(); tap('^Wyślij raport$', tries=12, scroll=True)
    wait(lambda: re.search(r'(?i)chooser|resolver', resumed()), 60, 'okno udostępniania'); shot('raport-okno')
    back(); wait(lambda: P in resumed(), 15, 'powrót do apki')
    find('^Raport skopiowany', tries=12, scroll=True); find('^Udostępnij jeszcze raz$', scroll=True); shot('raport-gotowy')
    r = sh('shell', 'su', '0', 'cat', f'/data/data/{P}/files/raport.txt')
    print(r, flush=True)
    assert r.startswith('RAPORT CHŁODNIKA'), r[:300]
    for part in ['== OCENA ==', '== DANE ==']: assert part in r, ('w raporcie brakuje', part)
    return r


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


def pair():
    sh('shell', 'svc', 'wifi', 'enable')
    wait(lambda: 'Wifi is connected' in sh('shell', 'cmd', 'wifi', 'status'), 60, 'Wi-Fi')
    sh('shell', 'settings', 'put', 'global', 'development_settings_enabled', '1')

    # --- parowanie przez kreator, od dowolnego kroku ---
    home(); find('^(Ulecz telefon|Otwórz debugowanie)$', tries=15, scroll=True)
    if 'Otwórz debugowanie' not in ui(): tap('^Ulecz telefon$')
    shot('1-kreator'); tap('^Otwórz debugowanie$', tries=15, scroll=True, after=2); shot('2-opcje')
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


def service(name): return bool(re.search(r'ServiceRecord\{[^}]*%s/\.%s\b' % (re.escape(P), name), sh('shell', 'dumpsys', 'activity', 'services', P)))


def autopilot(): return 'name="autopilot" value="true"' in prefs()


def heal():
    """Po połączeniu leczenie rusza samo, ale stukamy, gdyby czekało. Koniec to napis Gotowe i zapisane pilnowanie."""
    end, last = time.time() + 300, 0
    while time.time() < end:
        x = ui()
        t = texts(x)
        if 'Gotowe' in t and autopilot(): return
        if 'Nie dokończyłem' in t: fail('leczenie zakończone błędem: ' + ' | '.join(t))
        if "isn't responding" in x: tap('^Wait$')
        elif time.time() - last > 20:
            for s, (x1, y1, x2, y2) in nodes(x):
                if s == 'Ulecz telefon':
                    sh('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2)); last = time.time(); print('stuknięto', s, flush=True); break
        time.sleep(1)
    fail('leczenie nie skończyło się w 300 s')


def hog():
    """Grzałka uruchomiona i zostawiona w tle, jako ostatnio używana apka."""
    sh('shell', 'am', 'start', '-W', '-n', H + '/.Hog'); time.sleep(3)
    sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(2)


def add_prefs(name, lines):
    """Dopisuje ustawienia zatrzymanej apki. Plik dostaje właściciela katalogu, inaczej apka by go nie odczytała."""
    sh('shell', 'am', 'force-stop', P); time.sleep(1)
    d = f'/data/data/{P}/shared_prefs'
    x = prefs(name)
    if '</map>' not in x: x = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n</map>\n"
    for l in lines: x = re.sub(r'\s*<\w+ name="%s"[^>]*/>' % re.escape(re.search(r'name="([^"]+)"', l).group(1)), '', x)
    with open('/tmp/prefs.xml', 'w') as f: f.write(x.replace('</map>', '\n'.join(lines) + '\n</map>'))
    sh('push', '/tmp/prefs.xml', '/data/local/tmp/prefs.xml', check=True)
    sh('shell', f"su 0 sh -c 'cat /data/local/tmp/prefs.xml > {d}/{name}.xml; chown $(stat -c %u:%g {d}) {d}/{name}.xml; chmod 660 {d}/{name}.xml; chcon $(stat -c %C {d}) {d}/{name}.xml'")  # sam restorecon pomija dane apek
    assert all(l in prefs(name) for l in lines), prefs(name)
