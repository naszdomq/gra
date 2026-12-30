"""Test bez Wi-Fi i bez pełnego dostępu: wszystkie ekrany, raport, wykres i winowajcy, gra, ślady po wersji 7."""
import time
from lib import *

begin('lte-')
sh('shell', 'svc', 'wifi', 'disable')

# --- ekrany bez żadnych zgód ---
home(); find('^Telefon się grzeje\\?$', tries=15); shot('1-start'); t = texts(); print('start:', t, flush=True)
for x in ['Ulecz telefon', 'Wyślij raport', 'Co grzało', 'Ustawienia']: assert x in t, (x, t)
assert 'Schłodź teraz' not in t and 'Co jest nie tak' not in t, t
heat(); top(); find('^Bez pełnego dostępu nie widzę', tries=12, scroll=True); find('^Włącz pełny dostęp$', scroll=True); shot('2-co-grzalo')
back(); find('^Wyślij raport$')
options(); shot('3-ustawienia'); find('^Apki, których nie ruszać', tries=25, scroll=True); find('^Chłodnik \\d', scroll=True)
assert 'Cofnij wszystkie zmiany' not in texts(), 'nie ma jeszcze czego cofać'
no_crash()
ready()

# --- lista apek, których nie ruszać ---
tap('^Apki, których nie ruszać', scroll=True, after=2); tap('^Grzałka testowa$', scroll=True); tap('(?i)^Zapisz$')
wait(lambda: re.search(r'<string>pl\.test\.hog', prefs()), 10, 'zapis wyjątku'); find('nie ruszać\\n.*Grzałka testowa|nie ruszać.*Grzałka testowa')

# --- raport bez pełnego dostępu ---
r = report(); assert 'access=1' not in r, r

# --- duża czcionka i obrót: nic nie ginie ---
sh('shell', 'settings', 'put', 'system', 'font_scale', '2.0'); home(); shot('4-duza-czcionka')
for x in ['Ulecz telefon', 'Wyślij raport', 'Co grzało', 'Ustawienia']: find(f'^{x}$', scroll=True)
heat(); shot('4b-duza-czcionka'); options(); shot('4c-duza-czcionka')
sh('shell', 'settings', 'put', 'system', 'font_scale', '1.0'); home()
tap('^Ulecz telefon$', scroll=True); find('^Połącz się z Wi-Fi$')
sh('shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0'); sh('shell', 'settings', 'put', 'system', 'user_rotation', '1'); time.sleep(3)
assert 'Połącz się z Wi-Fi' in texts(), texts(); shot('5-obrot')
sh('shell', 'settings', 'put', 'system', 'user_rotation', '0'); time.sleep(3)
back(); find('^Ulecz telefon$')
no_crash()

# --- zapis w tle: przełącznik, wykres i winowajcy z podstawionej doby ---
Z = f'/data/data/{P}/files/zapis.csv'
heat(); top(); find('^Nie wiem, bo nie pilnuję')
options(); unfold(); tap('^Pilnuj telefonu w tle'); assert 'name="watch" value="true"' in prefs(), prefs()
wait(lambda: sh('shell', f'su 0 ls {Z}').strip() == Z, 30, 'pierwszy wpis'); wait(lambda: service('WatchService'), 20, 'strażnik')
now, rows = int(sh('shell', 'date', '+%s').strip()), []
for m in range(24 * 60, 5, -5):
    if 700 < m < 800: continue  # przerwa w zapisie
    k = 40 - ((m - 60) % 270)  # co 4,5 godziny 40 minut nagrzewania
    hot = 0 <= k <= 40
    rows.append(f'{now - m * 60};{(31 + k * 0.25) if hot else 31:.2f};2.50;0.00;{"1" if hot else "0"}000;3;40;{G if hot else ""};')
open('/tmp/zapis.csv', 'w').write('\n'.join(rows) + '\n')
sh('push', '/tmp/zapis.csv', '/data/local/tmp/zapis.csv', check=True)
sh('shell', f"su 0 sh -c 'cat /data/local/tmp/zapis.csv > {Z}'")
heat(); top(); find('^Używanie: Grzałka testowa$'); find('^Bateria przez 24 godziny$', scroll=True); shot('6-wykres')

# --- gra uruchomiona zwykłą ikoną: tryb gry rusza sam i niczego nie ściemnia ---
sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(3)
assert not service('RecordService'), 'tryb gry działa, zanim gra ruszyła'
sh('shell', 'am', 'start', '-W', '-n', G + '/pl.test.hog.Hog')
wait(lambda: service('RecordService'), 110, 'samoczynny tryb gry'); temp(415); time.sleep(75)
assert bri() == 200 and low() == '0', (bri(), low())
sh('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(1.5); shot('7-gra')
sh('shell', 'cmd', 'statusbar', 'collapse'); time.sleep(1)
sh('shell', 'su', '0', 'am', 'startservice', '-n', P + '/.RecordService', '--ez', 'stop', 'true')
wait(lambda: 'name="session"' in prefs(), 30, 'wynik po grze'); wait(lambda: not service('RecordService'), 30, 'koniec trybu gry')
sh('shell', 'am', 'force-stop', G); temp(250)
options(); unfold(); tap('^Pilnuj telefonu w tle'); assert 'name="watch" value="false"' in prefs(), prefs()
no_crash()

# --- aktualizacja z wersji 7: ściemniony ekran wraca, stare opcje znikają ---
add_prefs('cofnij', ['<int name="b" value="180" />', '<int name="ours" value="90" />', '<int name="mode" value="0" />'])
add_prefs('chlodnik', ['<int name="schema" value="7" />', '<boolean name="dim" value="true" />', '<boolean name="strong" value="true" />',
                       '<boolean name="shield_sleep" value="true" />', '<boolean name="keep_dane" value="true" />'])
sh('shell', 'settings', 'put', 'system', 'screen_brightness', '90')
home(); wait(lambda: bri() == 180, 30, 'powrót jasności sprzed aktualizacji')
x = prefs(); assert not re.search(r'name="(dim|strong|shield_sleep|keep_dane)"', x), x
find('^Ulecz telefon$', scroll=True)

# --- telefon po wersji 7: łatka była, pełny dostęp zginął, Wi-Fi nie ma ---
add_prefs('latka', ['<boolean name="applied" value="true" />', '<string name="result">1000;121.0;46.0;NaN;NaN;false</string>'])
add_prefs('link', ['<boolean name="paired" value="true" />'])
add_prefs('chlodnik', ['<boolean name="watch" value="true" />', '<boolean name="autopilot" value="true" />'])
home(); find('^Co jest nie tak$', tries=15); find('^Leczenie trzeba powtórzyć$'); shot('8-po-wersji-7'); t = texts(); print('po wersji 7:', t, flush=True)
assert 'Pełny dostęp jest wyłączony' not in t and t.count('Pomiń') == 1, ('dwie prośby o to samo', t)
tap('^Ulecz$'); find('^Połącz się z Wi-Fi$'); assert 'Krok 1 z 2' in texts(), texts(); back(); find('^Leczenie trzeba powtórzyć$')
tap('^Pomiń$'); find('^Pełny dostęp jest wyłączony$'); tap('^Pomiń$'); find('^Pełny dostęp włączysz w Ustawieniach')
home(); find('^Pełny dostęp włączysz w Ustawieniach'); assert 'Co jest nie tak' not in texts(), texts()
options(); find('^Włącz pełny dostęp$'); shot('8b-ustawienia')

# --- słuchanie przy zgaszonym ekranie: nikt go nie przerywa, a wyłącznik do snu działa dopiero po swoim czasie ---
options(); find('^Wyłącznik do snu', tries=25, scroll=True); shot('9-wylacznik'); assert 'name="sen" value="true"' not in prefs()
tap('^Wyłącznik do snu'); wait(lambda: 'name="sen" value="true"' in prefs(), 10, 'zapis wyłącznika')
add_prefs('chlodnik', ['<int name="sen_min" value="4" />', '<boolean name="watch" value="true" />']); temp(300); home()
sh('shell', 'am', 'force-stop', H); sh('shell', 'am', 'start', '-W', '-n', f'{H}/.Hog', '--ez', 'cisza', 'true', '--ez', 'sesja', 'true'); time.sleep(3)
def plays(): return bool(re.search(r'package=pl\.test\.hog[\s\S]*?state=PlaybackState \{state=(PLAYING\()?3', sh('shell', 'dumpsys', 'media_session')))
assert plays(), sh('shell', 'dumpsys', 'media_session')[:5000]
sh('shell', 'input', 'keyevent', 'HOME'); sh('shell', 'input', 'keyevent', 'SLEEP'); t0 = time.time(); early = None; k = 0
while plays() and time.time() - t0 < 600:
    k += 1; temp(300 + k % 2); sh('shell', 'am', 'unfreeze', '--sticky', H); time.sleep(20)
took = time.time() - t0; print('dźwięk przy zgaszonym ekranie grał sekund:', round(took), flush=True)
sh('shell', 'input', 'keyevent', 'WAKEUP')
assert 200 < took < 590 and 'Wyłącznik do snu: wcisnąłem pauzę' in prefs(), prefs()
no_crash()
print('TEST ZALICZONY')
