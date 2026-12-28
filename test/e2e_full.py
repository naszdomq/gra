"""Test na emulatorze z pełnym dostępem: parowanie, pomiar, strażnik, chłodzenie, limit klatek, powrót modułu."""
import re, time
from lib import *


def alive(): return sh('shell', 'pidof', 'pl.test.hog').strip()
def module(): return 'chlodnik_modul' in sh('shell', 'ps -A')
def adb_wifi(): return sh('shell', 'settings', 'get', 'global', 'adb_wifi_enabled').strip()


begin('full-'); ready()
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

# --- pełny pomiar i strażnik ---
tab('Teraz'); tap('^(Znajdź przyczynę|Sprawdź ponownie)$'); time.sleep(8); find('^Sprawdź ponownie$', tries=40); shot('5-pomiar')
find('^Co pracuje teraz$', scroll=True); shot('5b-lista')
tap('^Wszystko, co sprawdziłem', scroll=True); find('Procesy systemu: ', scroll=True); shot('5c-lista')
tab('Winowajcy')
if 'name="watch" value="true"' not in prefs(): tap('^Czarna skrzynka i strażnik$', scroll=True)
assert 'name="watch" value="true"' in prefs(), prefs(); shot('5d-straznik')
sh('shell', 'am', 'start', '-W', '-n', 'pl.test.hog/.Hog'); time.sleep(2)
sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(2)
assert alive(), 'grzałka nie działa'
print('oom_adj grzałki', sh('shell', 'cat', f'/proc/{alive()}/oom_score_adj'), flush=True)
t0 = time.time(); temp(421)
time.sleep(25); assert alive(), 'zamknął świeżo opuszczoną apkę bez pytania'
# Strażnik sprawdza najwyżej co 3 minuty. W tym czasie zapisujemy dane systemu do wglądu.
for d in ['thermalservice', 'power', 'location', 'jobscheduler', 'media.camera', 'tethering', 'batterystats --usage', 'telephony.registry']:
    with open('wynik/dump-' + d.split()[0] + '.txt', 'w') as f: f.write(sh('shell', 'dumpsys', *d.split())[:150000])
time.sleep(max(0, t0 + 190 - time.time())); temp(425)
wait(lambda: 'Uspoko' in prefs(), 60, 'uspokojenie grzałki przez strażnika')
print(prefs(), 'grzałka pid:', alive(), flush=True); assert not alive(), 'nie zamknął grzałki'
sh('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(1.5); shot('6-powiadomienie')
sh('shell', 'cmd', 'statusbar', 'collapse')

# --- tryb chłodzenia jako naprawa ---
app(); tab('Teraz'); shot('7-przyczyna')
tap('^Włącz tryb chłodzenia$', scroll=True); wait(lambda: low() == '1', 40, 'oszczędzanie energii')
idle(); shot('7b-tryb-chlodzenia')
temp(300); wait(lambda: low() == '0', 40, 'wyłączenie oszczędzania po ostygnięciu'); print('oszczędzanie wyłączone po ostygnięciu', flush=True)

# --- „Schłodź teraz” z pełnym dostępem ---
temp(380); idle(); assert bri() == 200, bri()
tap('^Schłodź teraz$'); wait(lambda: low() == '1' and bri() < 200, 60, 'jasność i oszczędzanie w chłodzeniu')
print('chłodzenie: jasność', bri(), 'oszczędzanie', low(), flush=True); assert bri() == 100, bri()
find('Zwolniłem procesor', tries=30); shot('8-chlodzenie')
tap('^Zakończ chłodzenie$', tries=12, scroll=True)
wait(lambda: low() == '0' and bri() == 200, 60, 'przywrócenie ustawień po chłodzeniu')
find('^Koniec chłodzenia', tries=15); shot('8b-po-chlodzeniu'); print(prefs('chlodzenie'), prefs('cofnij'), flush=True)

# --- zamykanie wszystkiego ---
idle(); tab('Więcej'); tap('^Zamknij wszystko w tle$', tries=12, scroll=True)
wait(lambda: 'Zamknąłem apki' in prefs(), 60, 'zamknięcie apek w tle'); idle()
no_crash()

# --- gra z limitem klatek ---
tab('Gra'); tap('^60 klatek', tries=12, scroll=True); tab('Gra'); tap('^Graj: ')
cfg = wait(lambda: (lambda s: s if '60' in s else '')(sh('shell', 'cmd', 'game', 'list-configs', G)), 60, 'limit 60 klatek')
print('tryb gier:', cfg, flush=True)
wait(lambda: 'pl.test.hog.gra' in sh('shell', 'dumpsys activity activities | grep -i ResumedActivity'), 30, 'uruchomienie gry')
app(); tab('Gra'); tap('^Zakończ i pokaż raport$', scroll=True); find('^Raport z gry$', tries=20, scroll=True); shot('9-raport'); print(prefs(), flush=True)
print('po grze:', sh('shell', 'cmd', 'game', 'list-configs', G), flush=True)
sh('shell', 'am', 'force-stop', G)

# --- powrót modułu bez udziału człowieka, jak po ponownym uruchomieniu telefonu ---
sh('shell', 'su 0 pkill -f chlodnik_modul'); time.sleep(2)
assert not module(), 'moduł nadal działa'
sh('shell', 'am', 'force-stop', P); app(); wait(module, 90, 'samoczynny powrót modułu'); shot('10-samoczynny')
wait(lambda: adb_wifi() == '0', 30, 'wyłączenie debugowania'); print('moduł wrócił sam', flush=True)
time.sleep(15); assert module(), 'moduł zginął po wyłączeniu debugowania'
no_crash()
print('TEST ZALICZONY')
