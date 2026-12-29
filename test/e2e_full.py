"""Test z pełnym dostępem: parowanie, leczenie, raport, winowajca, strażnik, chłodzenie, utrata i powrót dostępu."""
import time
from lib import *


def alive(): return sh('shell', 'pidof', H).strip()


begin('full-'); ready()
pair(); home(); heal(); shot('5-gotowe')

# --- ekran główny po leczeniu ---
home(); find('^Schłodź teraz$', tries=15); find('^Pilnuję telefonu$', tries=15); shot('6-glowny')
t = texts(); print('ekran główny:', t, flush=True)
assert 'Co jest nie tak' not in t and 'Pomiń' not in t, t
assert 'name="watch" value="true"' in prefs(), prefs()

# --- raport z pełnym dostępem ---
r = report()
for part in ['== PROCESOR TERAZ ==', '== ŁATKA ==', 'access=1']: assert part in r, ('w raporcie brakuje', part)

# --- co pracuje teraz ---
hog(); heat(); find('^Grzałka testowa$', tries=20, scroll=True); shot('7-co-pracuje')
tap('^Zmierz jeszcze raz$', scroll=True); find('^Zmierz jeszcze raz$', tries=20); find('^Grzałka testowa$', tries=8)

# --- strażnik sam zamyka winną apkę ---
sh('shell', 'am', 'force-stop', H); hog()
assert alive(), 'grzałka nie działa'
print('oom_adj grzałki', sh('shell', 'cat', f'/proc/{alive()}/oom_score_adj'), flush=True)
t0 = time.time(); temp(421)
time.sleep(25); assert alive(), 'zamknął świeżo opuszczoną apkę bez pytania'
# Strażnik sprawdza najwyżej co 3 minuty. W tym czasie zapisujemy dane systemu do wglądu.
for d in ['thermalservice', 'power', 'location', 'jobscheduler', 'media.camera', 'tethering', 'batterystats --usage', 'telephony.registry']:
    with open('wynik/dump-' + d.split()[0] + '.txt', 'w') as f: f.write(sh('shell', 'dumpsys', *d.split())[:150000])
time.sleep(max(0, t0 + 190 - time.time())); temp(425)
wait(lambda: 'Uspoko' in prefs() or 'Zatrzymałem zryw' in prefs(), 60, 'uspokojenie grzałki przez strażnika')
print(prefs(), 'grzałka pid:', alive(), flush=True); assert not alive(), 'nie zamknął grzałki'
sh('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(1.5); shot('8-powiadomienie')
sh('shell', 'cmd', 'statusbar', 'collapse')

# --- ciche granie: apka w tle trzyma dźwięk, choć nic nie słychać ---
sh('shell', 'am', 'force-stop', H); temp(300); sh('logcat', '-c')
print(sh('shell', 'am', 'start', '-W', '-n', f'{H}/.Hog', '--ez', 'cisza', 'true'), flush=True)


def lock(): return sh('shell', """dumpsys power | grep "'Audio" """).strip()


try:
    wait(lock, 15, 'cichy dźwięk na ekranie')
    print('na ekranie:', lock(), flush=True)
    sh('shell', 'input', 'keyevent', 'HOME')
    # Emulator zamraża apki w tle po kilku sekundach. Te, które naprawdę nie dają spać, nie są zamrożone.
    def thaw(): return sh('shell', 'am', 'unfreeze', '--sticky', H)
    print(thaw(), flush=True); time.sleep(15); thaw(); time.sleep(3)
    print('w tle:', lock(), 'pid', alive(), 'adj', sh('shell', f'cat /proc/{alive()}/oom_score_adj'), flush=True)
    assert alive() and lock(), 'cisza nie gra w tle'
except BaseException:
    print(sh('logcat', '-d', '-t', '400')[-20000:], sh('shell', 'dumpsys power | grep -A12 "Wake Locks"'), sh('shell', 'dumpsys media.audio_flinger')[:6000], flush=True); raise
end = time.time() + 480; k = 0
while alive() and time.time() < end:
    k += 1; temp(300 + k % 2); thaw(); time.sleep(20)  # zmiana temperatury budzi strażnika tak jak na telefonie
print(prefs('zapobieganie'), flush=True)
assert not alive() and 'cichy dźwięk: zatrzymana' in prefs('zapobieganie'), 'nie zatrzymał cichego grania'
assert not lock(), 'dźwięk nadal otwarty'
assert 'cichy dźwięk' in report()

# --- zamrażarka: apka odłożona do pamięci, której telefon nie zamroził, staje w miejscu, a po otwarciu działa dalej ---
def ticks():
    f = sh('shell', f'cat /proc/{alive()}/stat').rsplit(')', 1)
    return int(f[1].split()[11]) + int(f[1].split()[12]) if len(f) == 2 else 0
def burn5(): a = ticks(); time.sleep(5); return ticks() - a
def adj(): return int(sh('shell', f'cat /proc/{alive()}/oom_score_adj').strip() or -1)
sh('shell', 'am', 'force-stop', H); temp(300); hog(); n0 = prefs('zapobieganie').count('|pl.test.hog|')
for a in ['com.android.settings/.Settings', f'{P}/.HomeActivity']: sh('shell', 'am', 'start', '-n', a); time.sleep(2)  # żeby nie była poprzednio używaną
thaw(); wait(lambda: thaw() and adj() >= 900, 150, 'odłożenie grzałki do pamięci'); time.sleep(12); thaw()
pid0, hot = alive(), burn5(); print('w pamięci, a pracuje: takty w 5 s', hot, 'adj', adj(), flush=True); assert hot > 100, hot
end = time.time() + 400; k = 0
while burn5() > 25 and time.time() < end: k += 1; temp(300 + k % 2); time.sleep(8)
print(re.findall('name="mroz.*', prefs('zapobieganie')), 'takty po:', burn5(), 'pid', pid0, alive(), flush=True)
assert alive() == pid0 and burn5() < 25 and 'mroz_n' in prefs('zapobieganie'), 'nie zamroził'
sh('shell', 'am', 'start', '-W', '-n', f'{H}/.Hog'); time.sleep(3); assert alive() == pid0 and burn5() > 100, 'nie obudził się po otwarciu'
print('obudzony po otwarciu, ten sam proces', flush=True); sh('shell', 'am', 'force-stop', H)
for name, cmd in {'okna': 'dumpsys window windows', 'czujniki': 'dumpsys sensorservice', 'bluetooth': 'dumpsys bluetooth_manager', 'zamrazanie': "dumpsys activity | grep -iE -A3 'freezer|frozen'", 'watki': 'top -H -b -q -n 2 -d 3 -m 12 -s 1 -o %CPU,CMD -p $(pidof system_server)', 'sf': 'dumpsys SurfaceFlinger', 'zadania': 'dumpsys activity activities'}.items():
    open(f'wynik/dump-{name}.txt', 'w').write(sh('shell', cmd)[:120000])
r = report(); assert 'UKRYTE OBCIĄŻENIE' in r and 'Zamrażarka: ' in r and 'pl.test.hog' in r and 'Zamrażanie w samym Androidzie: włączone' in r and 'Pamięć: MemTotal' in r and 'osense.compress): 0' in r and 'Zamrażarka działa' in r, r

# --- „Schłodź teraz”: bez ściemniania, bez oszczędzania energii i z pełnym powrotem ---
# Od 41° strażnik chłodzi też sam, więc najpierw kończymy to, co mógł zacząć.
def cooling(): return 'name="on" value="true"' in prefs('chlodzenie')
temp(380); home(); find('^(Schłodź teraz|Zakończ chłodzenie)$', tries=30)
if cooling(): tap('^Zakończ chłodzenie$'); wait(lambda: not cooling(), 60, 'koniec samoczynnego chłodzenia')
hz = sh('shell', 'settings', 'get', 'system', 'peak_refresh_rate')
tap('^Schłodź teraz$', tries=30); wait(cooling, 30, 'początek chłodzenia')
find('^Chłodzę telefon$', tries=30); shot('9-chlodzenie')
assert low() == '0' and bri() == 200 and sh('shell', 'settings', 'get', 'system', 'peak_refresh_rate') == hz, (low(), bri())
tap('^Zakończ chłodzenie$', tries=30); wait(lambda: not cooling(), 60, 'koniec chłodzenia')
find('^Koniec chłodzenia', tries=15); shot('9b-po-chlodzeniu')
wait(lambda: not re.search(r'name="(sync|idle)"', prefs('cofnij')), 30, 'przywrócenie ustawień'); print(prefs('chlodzenie'), prefs('cofnij'), flush=True)
no_crash()

# --- utrata dostępu, jak po ponownym uruchomieniu telefonu bez Wi-Fi ---
sh('shell', 'svc', 'wifi', 'disable'); wait(lambda: 'Wifi is disabled' in sh('shell', 'cmd', 'wifi', 'status'), 30, 'wyłączenie Wi-Fi')
sh('shell', 'su 0 pkill -f chlodnik_modul'); time.sleep(2)
assert not module(), 'moduł nadal działa'
sh('shell', 'am', 'force-stop', P); home()
find('^Pełny dostęp jest wyłączony$', tries=20); find('^Schłodź teraz$'); shot('10-bez-dostepu')
tap('^Włącz$'); find('^Połącz się z Wi-Fi$'); shot('10b-kreator')
back(); find('^Schłodź teraz$')
tap('^Pomiń$'); find('^Pełny dostęp włączysz w Ustawieniach'); assert 'Co jest nie tak' not in texts(), texts(); shot('10c-pominiete')
options(); tap('^Włącz pełny dostęp$'); find('^Połącz się z Wi-Fi$'); back(); find('^Schłodź teraz$')

# --- powrót bez udziału człowieka, gdy tylko wróci znane Wi-Fi ---
def joined():
    if 'Wifi is connected' in sh('shell', 'cmd', 'wifi', 'status'): return True
    sh('shell', 'cmd', 'wifi', 'connect-network', 'AndroidWifi', 'open'); time.sleep(5)  # emulator czasem sam nie wraca do sieci
sh('shell', 'svc', 'wifi', 'enable'); time.sleep(15); wait(joined, 90, 'Wi-Fi emulatora'); wait(module, 150, 'samoczynny powrót modułu')
wait(lambda: adb_wifi() == '0', 30, 'wyłączenie debugowania'); print('moduł wrócił sam', flush=True)
time.sleep(15); assert module(), 'moduł zginął po wyłączeniu debugowania'
home(); find('^Schłodź teraz$'); find('^Pilnuję telefonu$'); shot('11-samoczynny')
assert 'dostep' not in prefs(), prefs()  # pominięcie dotyczyło tylko tamtej utraty dostępu

# --- po aktualizacji Chłodnika dostęp i leczenie wracają same ---
def marks(k): return prefs().count(k)
n = marks('Łatka założona'); print(sh('install', '-r', 'app/build/outputs/apk/release/app-release.apk', check=True), flush=True); t0 = time.time()
home(); wait(lambda: marks('powtarzam leczenie') >= 1, 330, 'samoczynny początek leczenia po aktualizacji')
wait(lambda: marks('Łatka założona') > n, 120, 'koniec leczenia po aktualizacji'); print('leczenie po aktualizacji, sekund:', round(time.time() - t0), flush=True)
home(); find('^(Schłodź teraz|Pokaż postęp)$'); time.sleep(70); assert marks('powtarzam leczenie') == 1, prefs()
options(); find('^Ulecz jeszcze raz$', tries=25, scroll=True); shot('12-ustawienia')
no_crash()
print('TEST ZALICZONY')
