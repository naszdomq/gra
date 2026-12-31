"""Wspólne narzędzia testów na emulatorze.

Którą apkę sprawdzamy, mówi zmienna APK (ścieżka). Bez niej: tam, gdzie jest root (Android „userdebug"), wersja dla użytkownika,
a na Androidzie „user", jak w prawdziwym telefonie, wersja debug, bo tylko do jej plików da się tam zajrzeć (run-as).
"""
import builtins, os, re, subprocess, time
P = 'pl.maciek.chlodnik'
H = 'pl.test.hog'
G = 'pl.test.hog.gra'
RELEASE = 'app/build/outputs/apk/release/app-release.apk'
DEBUG = 'app/build/outputs/apk/debug/app-debug.apk'
APK = os.environ.get('APK', '')
prefix = ''
T0 = time.time()


def print(*a, **k): builtins.print(f'[{time.time() - T0:5.0f}]', *a, **k)


def sh(*a, check=False):
    r = subprocess.run(['adb', *a], capture_output=True, text=True, errors='replace', timeout=120)
    if check and r.returncode: raise SystemExit(f'{a}: {r.stdout}{r.stderr}')
    return r.stdout + r.stderr


def q(s): return "'" + s.replace("'", "'\\''") + "'"


_root = None


def root():
    """Czy telefon testowy daje prawa administratora. Prawdziwy telefon (Android „user") ich nie daje."""
    global _root
    if _root is None: _root = 'uid=0' in sh('shell', 'su', '0', 'id')
    return _root


def inside():
    """Czy da się zajrzeć do plików apki. Na Androidzie „user" tylko do wersji debug."""
    return root() or APK == DEBUG


def own(cmd, text=None):
    """Polecenie w katalogu danych apki; text trafia na jego wejście."""
    a = f"su 0 sh -c {q(f'cd /data/data/{P} && {cmd}')}" if root() else f'run-as {P} sh -c {q(cmd)}'
    r = subprocess.run(['adb', 'shell', a], input=text, capture_output=True, text=True, timeout=120)
    return r.stdout + r.stderr


def put(path, text):
    """Podmienia plik apki. Plik od roota dostaje właściciela katalogu, inaczej apka by go nie odczytała."""
    d = path.rsplit('/', 1)[0]
    own(f'mkdir -p {d}; cat > {path}' + (f'; chown $(stat -c %u:%g {d}) {path}; chmod 660 {path}; chcon $(stat -c %C {d}) {path}' if root() else ''), text)  # sam restorecon pomija dane apek


def shot(n):
    with open(f'wynik/{prefix}{n}.png', 'wb') as f:
        f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)


def fail(why):
    shot('blad')
    with open(f'wynik/{prefix}blad.txt', 'w') as f: f.write(why + '\n' + '\n'.join(texts()) + '\n' + resumed() + ui() + '\n\n' + (prefs() + prefs('zapobieganie') + prefs('chlodzenie') if inside() else '')
                                                                       + sh('shell', 'dumpsys battery; top -b -n 1 -m 12; dumpsys activity processes | grep -E "hog|chlodnik" | head -30'))
    raise SystemExit(why)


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


def heat(): home(); tap('^Co grzało$', tries=12, scroll=True); find('^Co pracuje teraz$', tries=12, scroll=True)
def options(): home(); tap('^Ustawienia$', tries=12, scroll=True); find('^Pilnuj telefonu w tle', tries=12)


def top():
    """Przewija ekran na początek."""
    for _ in range(4): sh('shell', 'input', 'swipe', '500', '700', '500', '1900', '150')
    time.sleep(0.7)


def report():
    """Jeden przycisk: raport, schowek i okno udostępniania. Zwraca treść z pliku apki."""
    own('rm -f files/raport.txt')
    home(); tap('^Wyślij raport$', tries=12, scroll=True)
    wait(lambda: re.search(r'(?i)chooser|resolver', resumed()), 60, 'okno udostępniania'); shot('raport-okno')
    for _ in range(3):  # pierwsze „wstecz" bywa zjedzone, gdy okno jeszcze się wysuwa
        back(); end = time.time() + 6
        while P not in resumed() and time.time() < end: time.sleep(0.5)
        if P in resumed(): break
    if P not in resumed(): home()  # o jedno „wstecz" za dużo
    wait(lambda: P in resumed(), 5, 'powrót do apki')
    find('^Raport skopiowany', tries=12, scroll=True); find('^Udostępnij jeszcze raz$', scroll=True); shot('raport-gotowy')
    r = own('cat files/raport.txt')
    print(r, flush=True)
    assert r.startswith('RAPORT CHŁODNIKA'), r[:300]
    for part in ['== OCENA ==', '== DANE ==']: assert part in r, ('w raporcie brakuje', part)
    return r


def prefs(name='chlodnik'): return own(f'cat shared_prefs/{name}.xml')
def low(): return sh('shell', 'settings', 'get', 'global', 'low_power').strip()
def bri(): return int(sh('shell', 'settings', 'get', 'system', 'screen_brightness').strip())
def temp(t): sh('shell', 'dumpsys', 'battery', 'set', '-f', 'temp', str(t))  # -f, bo Android 17 sam zgłasza dopiero zmianę o cały stopień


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
    global prefix, APK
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
    if not APK: APK = next((a for a in ([RELEASE, DEBUG] if root() else [DEBUG, RELEASE]) if os.path.exists(a)), RELEASE)
    print('Android', sh('shell', 'getprop ro.build.version.release; getprop ro.build.type; getprop ro.build.id').split(), 'root' if root() else 'bez roota', APK, flush=True)
    for a in [APK, 'hog/build/outputs/apk/debug/hog-debug.apk', 'hog/build/outputs/apk/gra/hog-gra.apk']:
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
    home(); find('^(Ulecz telefon|Otwórz debugowanie|Są już włączone)$', tries=15, scroll=True)
    if 'Ulecz telefon' in ui(): tap('^Ulecz telefon$')
    # Android 17 „user" ukrywa przed apkami, że opcje programisty są włączone, więc mówi to użytkownik.
    if find('^(Otwórz debugowanie|Są już włączone)$', tries=15, scroll=True)[0] != 'Otwórz debugowanie': shot('1b-opcje-programisty'); tap('^Są już włączone$')
    shot('1-kreator'); tap('^Otwórz debugowanie$', tries=15, scroll=True, after=2); shot('2-opcje')
    tap('^Wireless debugging$', tries=14, scroll=True, after=2); shot('2b')
    if 'Pair device with pairing code' not in ui(): tap('^(Use wireless debugging|OFF|Off)$', after=2)
    if 'Allow wireless debugging?' in ui(): tap('^OK$', after=2)  # nowe pytanie w Androidzie 17 „user"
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


def autopilot():
    """Pilnowanie włączone. Bez wglądu w pliki apki poznajemy je po działającej usłudze."""
    return 'name="autopilot" value="true"' in prefs() if inside() else service('WatchService')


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


def end_game():
    """To samo co przycisk „Zakończ pilnowanie" w powiadomieniu gry."""
    if root(): sh('shell', 'su', '0', 'am', 'startservice', '-n', P + '/.RecordService', '--ez', 'stop', 'true')
    else: print(sh('shell', 'am', 'broadcast', '-n', P + '/.TestReceiver', '--es', 'co', 'koniec_gry').splitlines()[-1], flush=True)


def add_prefs(name, lines):
    """Dopisuje ustawienia zatrzymanej apki."""
    sh('shell', 'am', 'force-stop', P); time.sleep(1)
    x = prefs(name)
    if '</map>' not in x: x = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n</map>\n"
    for l in lines: x = re.sub(r'\s*<\w+ name="%s"[^>]*/>' % re.escape(re.search(r'name="([^"]+)"', l).group(1)), '', x)
    put(f'shared_prefs/{name}.xml', x.replace('</map>', '\n'.join(lines) + '\n</map>'))
    assert all(l in prefs(name) for l in lines), prefs(name)
