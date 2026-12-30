"""Ekrany: spokój, grzanie, zatrzymanie, trzy sprawy, ustawienia, „Co grzało” puste i pełne, postęp w raporcie, mały ekran z dużą czcionką."""
import re, subprocess, time
import szybko as s
from lib import ui, nodes, texts, tap, find, home, back, top, no_crash
P = s.P


def write(name, text):
    subprocess.run(['adb', 'shell', f"run-as {P} sh -c 'cat > files/{name}'"], input=text, text=True, timeout=60)


def pref(file, key, value=None, kind='s'): return s.t('pamiec', plik=file, klucz=key, **({'typ': kind} | ({} if value is None else {'wartosc': value})))
def has(rx, sec=30):
    end = time.time() + sec
    while time.time() < end:
        for t in texts():
            if re.search(rx, t): return t
        time.sleep(1)
    return ''


def screen(name, rx, sec=30):
    t = has(rx, sec); s.shot('dom-' + name); s.check(name, t, t or texts()); return t


def heat(): home(); tap('^Co grzało$', tries=12, scroll=True, after=2)
def settings(): home(); tap('^Ustawienia$', tries=12, scroll=True, after=2)


s.start(hog=True)
s.sh('dumpsys battery unplug; dumpsys battery set temp 300; settings put system screen_off_timeout 1800000; settings put global heads_up_notifications_enabled 0; pm grant ' + P + ' android.permission.POST_NOTIFICATIONS; dumpsys deviceidle whitelist +' + P)
ms = int(s.sh('date +%s')) * 1000
pref('latka', 'applied', 'true', 'b'); pref('latka', 'result', f'{ms};100;50;NaN;NaN;false;0;0'); pref('chlodnik', 'watch', 'true', 'b')

# --- pusto ---
pref('chlodnik', 'log', '', 's'); write('zapis.csv', '')
heat(); x = screen('grzalo-puste', '^Dopiero zaczynam|^Od 2 dni nic'); s.check('puste działania', has('^Jeszcze nic nie wymagało'))

# --- tydzień zapisu: dawniej gorąco, od trzech dni chłodniej; TikTok w tle, Chrome na ekranie ---
off = int(s.sh('date +%z')[:3]) * 3600  # doba telefonu
day0 = (ms // 1000 + off) // 86400 * 86400 - off
rows, now = [], ms // 1000 - 400
for t in range(day0 - 6 * 86400 - 3600, now, 300):
    ago, h = (day0 - t + 86399) // 86400, (t - day0) % 86400 // 3600
    warm = 13 <= h < 15
    temp = (39.6 if ago > 3 else 37.4) if warm else 31
    cpu = 'com.android.chrome=180,system_server=30' if warm else 'com.android.settings=160' if h in (1, 2) else 'surfaceflinger=20'
    rows.append(f'{t};{temp:.2f};1.50;0.00;{int(warm)}000;3;40;{"com.android.chrome" if warm else ""};{cpu},;Wi-Fi;{80 - h};35.00')
write('zapis.csv', '\n'.join(rows) + '\n'); pref('postep', 'zamkniete', kind='usun'); pref('postep', 'dni', kind='usun')
d = lambda m: time.strftime('%d.%m %H:%M', time.gmtime(ms / 1000 + off - m * 60)).lstrip('0')
s.t('pamiec', plik='chlodnik', klucz='log', wartosc='\n'.join([f'{d(20)}  Uspokoiłem: Facebook (46% → 3%)', f'{d(21)}  39,5°: Facebook grzeje w tle', f'{d(50)}  Uspokoiłem: Facebook (51% → 0%)',
    f'{d(1500)}  Chłodzenie: 39,5° → 36,4° w 12 min. Telefon ostygł.', f'{d(1600)}  Pilnowanie włączone']))
s.t('pamiec', plik='zapobieganie', klucz='mroz_log', wartosc=f'{ms - 3600000}|com.android.settings|6.9|0.0')

# --- spokój ---
home(); screen('spokoj', '^Spokój, nic nie grzeje$', 90); t = texts()
s.check('postęp na ekranie', any(re.match(r'Dziś najwyżej \d+,\d°\. Średnio w zeszłym tygodniu 38,\d°\.$', v) for v in t), t)
s.check('co zrobił', any(v.startswith('Uspokoiłem: Facebook, 46% → 3% (') for v in t))
s.check('w spokoju nie ma zbędnych przycisków', not {'Schłodź teraz', 'Zatrzymaj', 'Sprawdź karty', 'Co jest nie tak', 'Pilnuję telefonu'} & set(t), t)

# --- Chrome grzał przed chwilą, a po przejściu do Chłodnika ucichł ---
s.sh('input keyevent HOME'); s.t('wpis', app='com.android.chrome', cpu='com.android.chrome=183,system_server=30', temp=36.6)
home(); screen('chrome', '^(Przed chwilą|Grzeje): Chrome, 180% rdzenia$', 20); s.check('przycisk kart', has('^Sprawdź karty$', 5))

# --- prawdziwa grzałka w tle: przycisk zatrzymuje i pokazuje, czy pomogło ---
s.sh('am start -W -n pl.test.hog/.Hog; sleep 3; input keyevent HOME; sleep 1'); home()
screen('grzalka', r'^Grzeje: Grzałka testowa, \d+% rdzenia$', 40); tap('^Zatrzymaj$')
r = has(r'^Zatrzymałem na Twoją prośbę: Grzałka testowa, \d+% → \d%$', 60); s.shot('dom-zatrzymana'); s.check('zatrzymanie z liczbami', r, r or texts()); s.check('naprawdę nie działa', not s.sh('pidof pl.test.hog'))

# --- co grzało ---
heat(); screen('grzalo-pelne', '^Najczęściej grzeje '); t = texts()
s.check('winowajca', any(v.startswith('Najczęściej grzeje ') and v.endswith((' w tle', ' podczas używania')) for v in t), t); s.check('karty', 'Sprawdź karty' in t and 'Karty w przeglądarce' in t)
t += [v for v in (find('^Bateria przez 24 godziny$', tries=12, scroll=True) and texts())]; s.shot('dom-grzalo-dol')
s.check('działania sklejone', any(v == 'Uspokoiłem: Facebook, 46% → 3%' for v in t) and any('2 razy' in v for v in t) and any(v.startswith('Zamroziłem w pamięci') for v in t), t)
t += texts(); find('^Najwyższa temperatura dnia', tries=12, scroll=True); s.check('ocena', any('Jest lepiej.' in v for v in texts()), texts())

# --- ustawienia ---
settings(); find('^Działa samo: ', tries=20); s.shot('dom-ustawienia'); t = texts()
heads = [v.split('&#10;')[0].split('\n')[0] for v in t]; print(heads, flush=True)
n = int(re.search(r'\d+', next(v for v in t if v.startswith('Działa samo'))).group())
s.check('na wierzchu same decyzje', all(any(v.startswith(w) for v in heads) for w in ['Lekki Chrome', 'Mniej reklam', 'Wyłącznik do snu', 'Apki, których nie ruszać', 'Ulecz jeszcze raz']) and not any(v.startswith('Zamrażarka') for v in heads), heads)
tap('^Działa samo: '); seen = {}
for i in range(9):
    x = ui()
    if i in (0, 3): s.shot(f'dom-ustawienia-rozwiniete{i}')
    for m in re.findall(r'<node [^>]*class="android.widget.Switch"[^>]*>', x): seen[re.search(r' text="([^"]*)"', m).group(1).split('&#10;')[0].split('\n')[0]] = 'checked="true"' in m
    s.sh('input swipe 500 1500 500 900 400')
on = [k for k, v in seen.items() if v and k not in ('Lekki Chrome', 'Mniej reklam', 'LTE zamiast 5G', 'Wyłącznik do snu')]
s.check('liczba zgadza się z przełącznikami', len(on) == n, (n, on)); s.check('stare nazwy zniknęły', 'Sam zamykaj winne apki' not in seen)

# --- trzy sprawy ---
s.sh('settings put system high_performance_mode_on 1'); pref('latka', 'result', '1000;100;50;NaN;NaN;false;0;0'); pref('chlodnik', 'watch', 'false', 'b')
home(); has('^Nie pilnuję telefonu w tle$'); has('^Tryb wysokiej wydajności$', 20); s.shot('dom-trzy-sprawy'); t = texts(); top()
s.check('najwyżej trzy sprawy', t.count('Pomiń') in (2, 3) and 'Leczenie trzeba powtórzyć' in t, t)
settings(); s.check('bez pilnowania lista jest rozwinięta', has('^Pilnuj telefonu w tle', 20))
s.sh('settings delete system high_performance_mode_on'); pref('latka', 'result', f'{ms + 999999};100;50;NaN;NaN;false;0;0'); pref('chlodnik', 'watch', 'true', 'b')

# --- mały ekran, duża czcionka, tryb jasny ---
s.sh('cmd uimode night no; wm size 720x1280; wm density 360; settings put system font_scale 1.5'); time.sleep(3)
home(); has('^Spokój|^Grzeje|^Przed', 20); s.shot('dom-maly'); heat(); has('^Najczęściej'); s.shot('dom-maly-grzalo'); settings(); has('^Lekki Chrome|^Mniej reklam', 20); s.shot('dom-maly-ustawienia')
s.sh('wm size reset; wm density reset; settings put system font_scale 1.0'); time.sleep(2)

# --- raport ---
r = s.report(); p = [v for v in r.splitlines() if v.startswith('postep: ') or ' | ' in v and '%/h' in v]; print('\n'.join(p), flush=True)
s.check('ocena w raporcie', 'postep: Jest lepiej. Ostatnie 3 pełne dni' in r); s.check('dane w raporcie', re.search(r'(?m)^dzis_max=\d', r) and re.search(r'(?m)^tydzien_max=38', r) and re.search(r'(?m)^minuty_goraco=\d', r))
no_crash(); s.end()
