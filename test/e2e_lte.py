"""Test na emulatorze bez Wi-Fi i bez pełnego dostępu: badanie, chłodzenie, czarna skrzynka, test 5 minut, tryb gry."""
import time
from lib import *

begin('lte-')
sh('shell', 'svc', 'wifi', 'disable')
app(); shot('1-start')
for t in ['Gra', 'Więcej', 'Winowajcy', 'Teraz']:  # także bez zgód każda zakładka ma się otworzyć
    tab(t); shot('1-' + {'Więcej': 'wiecej'}.get(t, t.lower()))
ready(); app(fresh=True); dim_on()

# --- uczciwe badanie podstaw ---
tab('Teraz'); tap('^Znajdź przyczynę$'); find('apek nie zmierzyłem', tries=20); shot('2-bez-dostepu')
u = ui(); assert 'Najbardziej prawdopodobna' not in u, u
find('^Wszystko, co sprawdziłem', scroll=True); assert 'Ładowanie: ' not in ui(), 'lista sprawdzonych rzeczy nie jest zwinięta'
tap('^Wszystko, co sprawdziłem', scroll=True); find('Ładowanie: ', scroll=True); shot('2b-lista')

# --- chłodzenie jednym przyciskiem ---
temp(380)  # poniżej 36,5° chłodzenie samo by się skończyło
tab('Teraz'); tap('^Schłodź teraz$')
wait(lambda: bri() < 200, 30, 'ściemnienie'); print('jasność w chłodzeniu', bri(), flush=True); assert bri() == 100, bri()
find('Ściemniłem ekran', scroll=True); shot('3-chlodzenie')
tap('^Zakończ chłodzenie$', scroll=True); wait(lambda: bri() == 200, 30, 'powrót jasności')
find('^Koniec chłodzenia'); shot('3b-po-chlodzeniu')
assert 'name="on" value="false"' in prefs('chlodzenie'), prefs('chlodzenie')
temp(250)

# --- czarna skrzynka: przełącznik, wykres i podejrzani z podstawionej doby ---
Z = f'/data/data/{P}/files/zapis.csv'
tab('Winowajcy'); find('^Jeszcze nie mam podejrzanych$'); shot('4-pusto')
tap('^Czarna skrzynka i strażnik$', scroll=True); assert 'name="watch" value="true"' in prefs(), prefs()
wait(lambda: sh('shell', f'su 0 ls {Z}').strip() == Z, 30, 'pierwszy wpis czarnej skrzynki')
now, rows = int(sh('shell', 'date', '+%s').strip()), []
for m in range(24 * 60, 5, -5):
    if 700 < m < 800: continue  # przerwa w zapisie
    k = 40 - ((m - 60) % 270)  # co 4,5 godziny 40 minut nagrzewania
    hot = 0 <= k <= 40
    rows.append(f'{now - m * 60};{(31 + k * 0.25) if hot else 31:.2f};2.50;0.00;{"1" if hot else "0"}000;3;40;{G if hot else ""};')
open('/tmp/zapis.csv', 'w').write('\n'.join(rows) + '\n')
sh('push', '/tmp/zapis.csv', '/data/local/tmp/zapis.csv', check=True)
sh('shell', f"su 0 sh -c 'cat /data/local/tmp/zapis.csv > {Z}'")
tap('^Czarna skrzynka i strażnik$', scroll=True); assert 'name="watch" value="false"' in prefs(), prefs()
tab('Teraz'); tab('Winowajcy'); find('^Mocny trop$', scroll=True); find('^Używanie: Grzałka testowa$', scroll=True)
tab('Winowajcy'); find('^Temperatura z 24 godzin$'); shot('4b-wykres')

# --- raport do udostępnienia: tylko otwiera wybór apki ---
tab('Więcej'); tap('^Udostępnij raport$', tries=12, scroll=True)
wait(lambda: 'hooser' in sh('shell', 'dumpsys activity activities | grep -i ResumedActivity') or 'esolver' in sh('shell', 'dumpsys activity activities | grep -i ResumedActivity'), 20, 'okno udostępniania')
shot('5-udostepnij'); sh('shell', 'input', 'keyevent', 'BACK'); time.sleep(1)

# --- test 5 minut, pięć razy szybciej ---
sh('shell', 'su', '0', 'am', 'start', '-n', P + '/.TestActivity', '--ei', 'speed', '5'); tap('^Zacznij$'); time.sleep(6); shot('6-test')
time.sleep(18)
wait(lambda: 'Włącz tryb samolotowy' in ui(), 60, 'prośba o tryb samolotowy')
shot('6b-samolot'); sh('shell', 'cmd', 'connectivity', 'airplane-mode', 'enable'); time.sleep(12)
wait(lambda: 'Wyłącz tryb samolotowy' in ui(), 60, 'prośba o wyłączenie trybu samolotowego')
sh('shell', 'cmd', 'connectivity', 'airplane-mode', 'disable'); time.sleep(10)
wait(lambda: 'Wynik testu' in ui(), 60, 'wynik testu'); shot('6c-wynik'); tap('^Wróć$')
app(); tab('Winowajcy'); find('^Wynik testu 5 minut$', tries=12, scroll=True); shot('6d-wynik-w-apce')

# --- tryb gry ---
tab('Gra'); shot('7-gra'); tap('^Graj: ')
wait(lambda: bri() != 200, 30, 'ściemnienie w grze'); b1 = bri()
print('jasność w grze', b1, flush=True); assert b1 == 160, b1
temp(415); wait(lambda: bri() < b1, 150, 'mocniejsze ściemnienie przy 41,5°'); print('jasność przy 41,5°', bri(), flush=True); shot('7b-w-grze')
app(); tab('Gra'); tap('^Zakończ i pokaż raport$', scroll=True)
wait(lambda: bri() == 200, 30, 'powrót jasności po grze'); print('jasność po grze', bri(), flush=True)
find('^Raport z gry$', scroll=True); shot('7c-raport')
assert 'name="session"' in prefs(); print(prefs(), flush=True)
sh('shell', 'am', 'force-stop', G); temp(250)
no_crash()
print('TEST ZALICZONY')
