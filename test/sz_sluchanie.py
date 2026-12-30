"""Oszczędne słuchanie: próby, wybór, pilnowanie dźwięku, powrót ustawień po ekranie, końcu grania i śmierci modułu lub apki."""
import re, time
import szybko as s
from szybko import sh, t, check
H = 'pl.test.hog'


def heat(): return 'IsStatusOverride: true' in sh('dumpsys thermalservice')
def saver(): return sh('settings get global low_power') == '1'
def clean(): return not heat() and not saver()
def marks(): return t('pamiec', plik='sluchanie', klucz='zmiany')
def consent(on): t('pamiec', plik='sluchanie', klucz='zgoda', typ='b', wartosc=str(on).lower())
def screen(on): sh('input keyevent ' + ('WAKEUP' if on else 'SLEEP'))
def log(): return sh('logcat -d -s HOGPLAY:I')
def silence(): return log().count('cisza')
def rep(): return t('report', id='sluchanie')


def wait(fn, sec):
    t0 = time.time()
    while time.time() - t0 < sec:
        if fn(): return round(time.time() - t0, 1)
        time.sleep(0.2)
    return None


def play(**k):
    """Świeża apka grająca, ekran świeci, pusta pamięć prób."""
    screen(True); sh(f'am force-stop {H}'); time.sleep(1); wait(clean, 20)
    t('pamiec', plik='sluchanie', klucz='pamiec', typ='usun')
    a = ''.join(f' --ez {n} {str(v).lower()}' if isinstance(v, bool) else f' --es {n} {v}' for n, v in k.items())
    sh(f'am start-foreground-service -n {H}/.Player{a}'); time.sleep(4); sh('logcat -c')


def results(n, sec=60):
    """Czeka na n wyroków i zwraca raport."""
    wait(lambda: len([l for l in rep().splitlines() if ' → ' in l and 'ostatnie' not in l or 'odmówił' in l or 'granie stanęło' in l]) >= n, sec)
    return rep()


s.start(hog=True)
sh('dumpsys battery unplug; settings put system screen_off_timeout 1800000; settings put secure location_mode 0')
t('pamiec', plik='sluchanie', klucz='tempo', typ='i', wartosc='20')
time.sleep(60)  # po instalacji emulator jest zajęty i zabiera procesor apce testowej

# --- pomaga stan cieplny ---
play(lek='cieplo'); screen(False)
r = results(1); print(r)
check('stan cieplny zostaje', 'stan cieplny' in r and 'ZOSTAJE' in r and heat(), r[:300])
check('nic więcej nie próbowane, bo już jest lekko', len([l for l in r.splitlines() if 'rdzenia, ' in l and 'grało' in l]) == 1 and not saver(), r)
check('dźwięk ani na chwilę nie ucichł', silence() == 0, silence())
screen(True); d = wait(lambda: not heat(), 6); check('zapalony ekran cofa', d is not None and d <= 1.6, f'{d} s'); time.sleep(1); check('znacznik zniknął', marks() in ('', '[]', 'null'), marks())
n = r.count('stan cieplny'); screen(False); d = wait(heat, 20); check('drugi raz od razu, bez prób', d is not None and d < 14, f'{d} s'); time.sleep(12)
r = rep(); check('potwierdzone i policzone', 'od razu bez prób: 1 razy' in t('report', id='sluchanie') or wait(lambda: 'od razu bez prób: 1 razy' in rep(), 40), rep()[:400])

# --- śmierć apki i modułu w trakcie trzymania ---
sh('am force-stop pl.maciek.chlodnik'); d = wait(lambda: not heat(), 10); check('po śmierci apki cofa moduł', d is not None and d <= 3, f'{d} s')
screen(True); sh(f'am start -n {s.P}/.HomeActivity; sleep 3'); s.module(); t('straznik'); time.sleep(2)
screen(False); check('po powrocie apki działa dalej', wait(heat, 25) is not None)
sh('pkill -9 -f chlodnik_modul'); d = wait(lambda: not heat(), 30); check('po śmierci modułu cofa strażnik', d is not None, f'{d} s')
screen(True); time.sleep(4); check('apka nie myśli, że coś trzyma', marks() in ('', '[]', 'null'), marks()); s.module()

# --- koniec grania ---
screen(False); check('znowu weszło', wait(heat, 25) is not None); sh(f'am force-stop {H}'); d = wait(lambda: not heat(), 25); check('koniec grania cofa', d is not None, f'{d} s')

# --- bez zgody nie ma tego, czego nie da się cofnąć ---
play(); screen(False); r = results(2, 60); time.sleep(8); r = rep()
check('bez zgody: tylko dwie odwracalne próby', r.count('bez różnicy') == 2 and 'zwolnienie' not in r and silence() == 0, r)
consent(True)

# --- nic nie pomaga: po próbach wszystko wraca ---
play(); screen(False); r = results(3, 90); print(r); time.sleep(3)
check('trzy próby, nic nie zostało', r.count('NIE ZADZIAŁAŁO') == 3 and 'bez różnicy' in r and clean(), r)
check('dźwięk nie ucichł przez trzy próby', silence() == 0, silence())

# --- pomaga dopiero oszczędzanie baterii ---
play(lek='oszczedzanie'); screen(False); r = results(3, 90); print(r)
check('oszczędzanie zostaje', re.search('oszczędzanie baterii.*ZOSTAJE', r) and saver() and not heat(), r)
check('nie wróci po restarcie', sh('settings get global low_power_sticky') == '0')
screen(True); d = wait(lambda: not saver(), 6); check('zapalony ekran wyłącza oszczędzanie', d is not None and d <= 1.6, f'{d} s')

# --- lekarstwo zatrzymuje dźwięk ---
consent(False)
for zla in ['cieplo', 'oszczedzanie']:
    play(psuje=zla); screen(False); wait(lambda: 'wrócił po' in rep(), 60); r = rep(); time.sleep(1.5); q = silence()
    check(f'{zla}: zakazane, play wciśnięty, dźwięk wrócił', 'dźwięk wrócił po' in r and re.search(r'HOGPLAY\s*: play', log()), r)
    check(f'{zla}: cisza krótka', 0 < q * 0.2 < 6, f'{q * 0.2:.1f} s'); time.sleep(8); check(f'{zla}: gra dalej, bez zmian', silence() == q and clean(), f'{q} {silence()}')
    screen(True); time.sleep(1); screen(False); time.sleep(18); check(f'{zla}: nigdy więcej', clean() and silence() == q, f'{q} {silence()}')

# --- użytkownik sam wciska pauzę w trakcie próby ---
play(); screen(False); wait(heat, 25); sh('cmd media_session dispatch pause'); time.sleep(14)
check('po pauzie użytkownika nie wciskam play', not re.search(r'HOGPLAY\s*: play', log()) and clean()); check('i nie winię lekarstwa', 'niedokończona' in rep() and 'granie stanęło' not in rep(), rep())

# --- bez sesji ---
play(lek='cieplo', sesja=False); screen(False); time.sleep(20)
check('bez sesji i bez zgody nic nie zmieniam', clean() and silence() == 0 and 'nie odpowiada na przycisk play' in rep(), rep()); print(t('tips', id='sluchanie'))
check('jest prośba o zgodę', 'sluchanie_zgoda' in t('tips', id='sluchanie')); t('act', id='sluchanie', akcja='zgoda'); check('po zgodzie znika', 'zgoda' not in t('tips', id='sluchanie'))
screen(True); time.sleep(1); screen(False); r = results(1); check('działa też bez sesji', 'ZOSTAJE' in r and heat() and silence() == 0, r)
check('play nie idzie do obcej apki', t('modul', polecenie=f'sluchanie|graj|{H}') == 'nie ta apka')
check('obce polecenie odrzucone', 'nie' in t('modul', polecenie='sluchanie|x|y').lower())

# --- lekka muzyka: nic nie robimy ---
screen(True); sh(f'am force-stop {H}'); time.sleep(1); t('pamiec', plik='sluchanie', klucz='pamiec', typ='usun')
sh(f'am start -n {H}/.Hog --ez cisza true --ez sesja true; sleep 3; input keyevent HOME'); screen(False); time.sleep(15); check('lekka apka: żadnych prób', rep() == '' and clean(), rep())
screen(True); print(sh("logcat -d -s AndroidRuntime:E | tail -20")); print(sh("logcat -d | grep 'W Chlodnik' | tail -20")); print(t('state', id='sluchanie'))
print(t('tips', id='sluchanie')); check('koniec: wszystko po staremu', clean())
s.end()
