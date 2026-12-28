"""Test ukrytych metod: strojenie, włączanie na stałe, cofanie, cisza radiowa w grze i samoobrona modułu."""
import time
from lib import *


def g(key): return sh('shell', 'settings', 'get', 'global', key).strip()
def thermal(): return 'IsStatusOverride: true' in sh('shell', 'dumpsys', 'thermalservice')
def saver(): return 'enabled' in sh('shell', 'cmd', 'netpolicy', 'get', 'restrict-background')
def net(pkg): return sh('shell', 'cmd', 'connectivity', 'get-package-networking-enabled', pkg).strip()
def chain(): return sh('shell', 'cmd', 'connectivity', 'get-chain3-enabled').strip()


def blocked(pkg): return any(w in net(pkg).lower() for w in ['deny', 'disabled', 'false'])


begin('metody-'); ready()
S = ['wifi_scan_always_enabled', 'ble_scan_always_enabled', 'mobile_data_always_on']
sh('shell', 'settings', 'put', 'global', 'mobile_data_always_on', '1')
before = [g(x) for x in S]; print('przed:', before, saver(), thermal(), chain(), flush=True)
pair(); temp(300)

# --- strojenie (przyspieszone) ---
sh('shell', 'su', '0', 'am', 'start', '-n', P + '/.MethodsActivity', '--ei', 'speed', '5'); find('^Dostrój$'); shot('1-metody')
tap('^Dostrój$'); find('Bez metod', tries=20); shot('2-strojenie')
seen = set()
end = time.time() + 400
while time.time() < end and 'm_cisza' not in prefs():
    if thermal(): seen.add('goraczka')
    if saver(): seen.add('dane')
    if 'enabled' in chain(): seen.add('cisza')
    p = sh('shell', 'dumpsys', 'power')
    if 'adaptive' in p.lower() and 'ukryty' not in seen:
        with open('wynik/dump-ukryty.txt', 'a') as f: f.write('\n'.join(l for l in p.splitlines() if 'daptive' in l or 'LOW_POWER' in l or 'mState' in l) + '\n---\n')
    time.sleep(1)
print('widziane w trakcie:', seen, flush=True); print(prefs(), flush=True)
find('^Gotowe', tries=30); shot('3-wynik')
assert {'goraczka', 'dane', 'cisza'} <= seen, seen
time.sleep(2); assert not thermal() and not saver() and 'disabled' in chain(), (thermal(), saver(), chain())

# --- na stałe i z powrotem ---
tap('^Koniec ukrytego skanowania$', scroll=True); wait(lambda: [g(x) for x in S] == ['0', '0', '0'], 30, 'wyłączenie skanowania'); find('włączone na stałe', tries=20)
tap('^Koniec ukrytego skanowania$', scroll=True); wait(lambda: [g(x) for x in S] == before, 30, 'powrót skanowania')
tap('^Cichy tryb procesora$', scroll=True); time.sleep(4); shot('4-cichy')
print('cichy tryb: low_power', low(), [l.strip() for l in sh('shell', 'dumpsys', 'power').splitlines() if 'daptive' in l][:12], flush=True)
print('po cichym:', [x for x in prefs().splitlines() if 'keep_' in x], flush=True)
no_crash()

# --- cisza radiowa w grze: grzałka bez internetu, gra z internetem ---
app(); tab('Gra'); tap('^Graj: ')
wait(lambda: 'enabled' in chain(), 60, 'cisza w grze'); print('surowo:', repr(chain()), repr(net('pl.test.hog')), repr(net(G)), flush=True)
wait(lambda: blocked('pl.test.hog'), 30, 'odcięcie internetu grzałce')
print('gra:', net(G), '| grzałka:', net('pl.test.hog'), '| chłodnik:', net(P), flush=True); shot('5-gra')
assert not blocked(G) and not blocked(P), (net(G), net(P))
app(); tab('Gra'); tap('^Zakończ i pokaż raport$', scroll=True)
wait(lambda: 'disabled' in chain() and not blocked('pl.test.hog'), 60, 'powrót internetu')
sh('shell', 'am', 'force-stop', G)

# --- wyjście z gry na chwilę: internet dla wszystkich wraca od razu ---
app(); tab('Gra'); tap('^Graj: '); wait(lambda: 'enabled' in chain(), 60, 'cisza w drugiej grze')
time.sleep(22); sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); wait(lambda: 'disabled' in chain(), 30, 'internet po wyjściu z gry')
print('internet wrócił po wyjściu z gry', flush=True)
app(); tab('Gra'); tap('^Zakończ i pokaż raport$', scroll=True); time.sleep(3); sh('shell', 'am', 'force-stop', G)
# Wyniki prób odrzuciłyby wczesny alarm (emulator ma stały pobór), więc je czyścimy.
sh('shell', 'am', 'force-stop', P); sh('shell', "su 0 sed -i '/m_goraczka/d;/m_dane/d' /data/data/%s/shared_prefs/chlodnik.xml" % P); app()

# --- wczesny alarm przy chłodzeniu i samoobrona modułu, gdy apka zniknie ---
temp(380); idle(); tap('^Schłodź teraz$'); find('Wczesny alarm: włączone', tries=60, scroll=False); shot('6-chlodzenie')
assert thermal() and saver()
sh('shell', 'am', 'force-stop', P); wait(lambda: not thermal(), 330, 'moduł sam cofa alarm')
print('moduł sam cofnął alarm', flush=True)
app(); idle(); tap('^Zakończ chłodzenie$', tries=12, scroll=True); wait(lambda: not saver() and low() == '0', 60, 'pełny powrót')
no_crash()
print('TEST ZALICZONY')
