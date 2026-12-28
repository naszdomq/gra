"""Test łatki: kreator bez Wi-Fi, leczenie po sparowaniu, trwałość zmian i pełne cofnięcie."""
import re, time
import lib
from lib import *

SET = ['wifi_scan_always_enabled', 'ble_scan_always_enabled', 'mobile_data_always_on']
OWN = ['GET_USAGE_STATS', 'WRITE_SETTINGS']
BG = 'RUN_ANY_IN_BACKGROUND'
HEAL = '(?i)^Ulecz telefon$'


def op(pkg, name):
    """Tryb zgody apki. Przy kilku wpisach (uid i pakiet) liczy się ostatni, czyli pakietu."""
    m = re.findall(r'\b%s: (\w+)' % name, sh('shell', 'cmd', 'appops', 'get', pkg, name))
    return m[-1] if m else 'default'


def g(key): return sh('shell', 'settings', 'get', 'global', key).strip()
def settings(): return [g(k) for k in SET]
def restricted(): return sorted(set(re.findall(r'^[\w.]+$', sh('shell', 'cmd', 'appops', 'query-op', BG, 'ignore').replace('No operations.', ''), re.M)))
def listed(): return bool(re.search(r'\b%s\b' % re.escape(P), sh('shell', 'dumpsys', 'deviceidle', 'whitelist')))
def autopilot(): return 'name="autopilot" value="true"' in prefs()
def state(): return {'ustawienia': settings(), 'zgody': [op(P, o) for o in OWN], 'bateria': listed(), 'w tle': restricted(), 'autopilot': autopilot()}
def texts(x=None): return [t for t, _ in nodes(x or ui()) if t]
def home(): sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(1); sh('shell', 'am', 'start', '-W', '-f', '0x14000000', '-n', P + '/.HomeActivity'); time.sleep(1.5)
def pid(): return sh('shell', 'pidof', H).strip()


def ticks():
    p = pid()
    f = sh('shell', 'su', '0', 'cat', f'/proc/{p}/stat').rpartition(')')[2].split() if p.isdigit() else []
    return (p, int(f[11]) + int(f[12])) if len(f) > 12 else (p, 0)


def burn(sec=5):
    """Takty procesora zużyte przez grzałkę (pełny rdzeń to 100 na sekundę). 0, gdy jej nie ma."""
    a = ticks(); time.sleep(sec); b = ticks()
    return b[1] - (a[1] if a[0] == b[0] else 0) if b[0] else 0


def hog():
    sh('shell', 'am', 'start', '-W', '-n', H + '/.Hog'); time.sleep(3)
    sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(2)


def critical():
    """Domyślny telefon, SMS-y, pulpit i klawiatura: tych łatka nie może ograniczyć."""
    c = {sh('shell', 'settings', 'get', 'secure', 'default_input_method').strip().split('/')[0]}
    for r in ['DIALER', 'SMS', 'HOME']: c |= set(sh('shell', 'cmd', 'role', 'get-role-holders', 'android.app.role.' + r).replace(';', ' ').split())
    c |= set(re.findall(r'^([\w.]+)/', sh('shell', 'cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME'), re.M))
    return sorted(p for p in c if re.fullmatch(r'\w+(\.\w+)+', p) and 'package:' in sh('shell', 'pm', 'path', p))


def patched(crit, when):
    s = state(); print(when, s, flush=True)
    assert s['ustawienia'] == ['0', '0', '0'], (when, s)
    assert s['zgody'] == ['allow'] * 2, (when, s)
    assert s['bateria'], (when, 'brak na liście wyjątków baterii')
    assert s['autopilot'], (when, prefs())
    assert op(H, BG) == 'ignore', (when, op(H, BG))
    bad = [p for p in [P, *crit] if op(p, BG) == 'ignore']
    assert not bad, (when, 'ograniczone ważne apki', bad)


def heal():
    """Leczenie rusza samo albo po stuknięciu. Koniec to napis Gotowe i zapisany autopilot."""
    end, last = time.time() + 240, 0
    while time.time() < end:
        x = ui()
        t = texts(x)
        if any(re.search(r'^Gotowe\b', s) for s in t) and autopilot(): return
        if 'Nie dokończyłem' in t: fail('leczenie zakończone błędem: ' + ' | '.join(t))
        if "isn't responding" in x: tap('^Wait$')
        elif time.time() - last > 20:
            for s, (x1, y1, x2, y2) in nodes(x):
                if re.search(HEAL, s):
                    sh('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2)); last = time.time(); print('stuknięto', s, flush=True); break
        time.sleep(1)
    fail('leczenie nie skończyło się w 240 s')


def diag():
    print('=== DIAGNOSTYKA ===', flush=True)
    for name, f in [('ekran', texts), ('stan', state), ('grzałka', lambda: (pid(), burn(2), op(H, BG))), ('moduł', module), ('ustawienia apki', prefs),
                    ('aktywność', lambda: sh('shell', 'dumpsys activity activities | grep -i ResumedActivity')),
                    ('awarie', lambda: sh('logcat', '-d', '-b', 'crash')[-4000:]),
                    ('logcat', lambda: '\n'.join([l for l in sh('logcat', '-d').splitlines() if 'chlodnik' in l.lower()][-60:]))]:
        try: print(f'--- {name}:', f(), flush=True)
        except Exception as e: print(f'--- {name}: nie da się odczytać: {e!r}', flush=True)


def run():
    # begin() daje wyjątek baterii, a tu apka ma go zdobyć sama. Powiadomienia zostają: bez nich nie ma parowania.
    sh('shell', 'dumpsys', 'deviceidle', 'whitelist', '-' + P)
    sh('shell', 'dumpsys', 'battery', 'unplug'); temp(300)
    for k in SET: sh('shell', 'settings', 'put', 'global', k, '1')
    sh('shell', 'svc', 'wifi', 'disable'); time.sleep(3)

    # --- kreator bez Wi-Fi ---
    home(); find(HEAL, tries=20); shot('1-start')
    b = [t for t in texts() if re.search(HEAL, t)]
    assert len(b) == 1, ('przycisków Ulecz telefon', len(b), texts())
    tap(HEAL, after=2); shot('2-kreator-bez-wifi'); print('kreator bez Wi-Fi:', texts(), flush=True); no_crash()

    crit = critical(); before = state(); hog_before = op(H, BG)
    print('ważne apki:', crit, '| przed:', before, flush=True)
    assert len(crit) >= 2, crit
    assert before['ustawienia'] == ['1', '1', '1'] and hog_before != 'ignore' and not before['autopilot'], (before, hog_before)
    assert not before['bateria'] and 'allow' not in before['zgody'], before

    # --- parowanie i leczenie z grzałką pracującą w tle ---
    pair(); print('po parowaniu:', state(), flush=True)
    if op(H, BG) != 'ignore':
        hog(); hot = burn(); print('grzałka przed leczeniem, takty w 5 s:', hot, flush=True)
        assert hot > 100, ('grzałka nie grzeje, test nic by nie sprawdził', hot, pid())
    home(); shot('3-przed-leczeniem'); heal(); shot('4-gotowe'); print('wynik:', texts(), flush=True)
    patched(crit, 'po leczeniu:')
    cold = burn(); print('grzałka po leczeniu, takty w 5 s:', cold, 'pid:', pid(), flush=True)
    assert cold < 25, ('grzałka nadal grzeje', cold)
    no_crash()

    # --- zmiany zostają bez apki ---
    sh('shell', 'am', 'force-stop', P); time.sleep(5); patched(crit, 'po zatrzymaniu apki:')

    # --- cofnięcie ---
    home(); tap('(?i)^Cofnij łatkę$', tries=15, scroll=True, after=1.5); shot('5-potwierdzenie')
    x = ui(); t = texts(x); print('potwierdzenie:', t, flush=True)
    assert any(re.search(r'(?i)^(anuluj|nie|zostaw)$', s) for s in t), ('brak pytania o potwierdzenie', t)
    yes = [b for s, b in nodes(x) if re.search(r'(?i)^(cofnij( łatkę| wszystko)?|tak\b.*|ok)$', s)]
    assert yes, ('brak przycisku potwierdzenia', t)
    x1, y1, x2, y2 = yes[-1]  # przyciski okienka są pod tytułem i treścią
    sh('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
    def restored():
        # Zgoda "allow" i brak wpisu znaczą dla pracy w tle to samo, a grzałki nie ma już na liście ograniczonych.
        s = state()
        return all(s[k] == before[k] for k in ['ustawienia', 'w tle', 'bateria', 'autopilot']) and 'allow' not in s['zgody'] and op(H, BG) != 'ignore'
    wait(restored, 90, 'przywrócenie wartości sprzed łatki'); shot('6-cofniete'); print('po cofnięciu:', state(), flush=True)
    no_crash()
    print('TEST ZALICZONY')


lib.begin('latka-')
try:
    run()
except BaseException:
    diag(); raise
