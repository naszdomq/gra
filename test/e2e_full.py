"""Test z pełnym dostępem: parowanie, leczenie, raport, winowajca, strażnik, ciche granie i zamrażarka. Dalszy ciąg: e2e_powrot.py."""
import time
from lib import *


def alive(): return sh('shell', 'pidof', H).strip()
def ticks():
    f = sh('shell', f'cat /proc/{alive()}/stat').rsplit(')', 1)
    return int(f[1].split()[11]) + int(f[1].split()[12]) if len(f) == 2 else 0
def burn5(): a = ticks(); time.sleep(5); return ticks() - a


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
while time.time() < t0 + 190: print('grzałka: takty', sh('shell', f'cat /proc/{alive()}/stat').split(')')[-1].split()[11:12], 'adj', sh('shell', f'cat /proc/{alive()}/oom_score_adj').strip(), flush=True); time.sleep(25)
temp(425)
def ticks(): return sh('shell', f'cat /proc/{alive()}/stat').split(')')[-1].split()[11:12]
def still():  # Android 17 potrafi sam zamrozić apkę w pamięci, wtedy strażnik nie ma czego zatrzymywać
    a = ticks(); time.sleep(6); return a == ticks()
wait(lambda: 'Uspoko' in prefs() or 'Zatrzymałem zryw' in prefs() or 'Zamrażarka działa' in prefs() or still(), 60, 'uspokojenie grzałki przez strażnika')
print(prefs(), 'grzałka pid:', alive(), flush=True)
# Android 17 po dwóch minutach sam odkłada opuszczoną apkę do pamięci, więc zamiast ją zamykać, strażnik ją tam zamraża.
frozen = bool(alive()) and 'Zamrażarka działa' in prefs()
if frozen:
    pid0 = alive(); assert burn5() < 25, 'zamrożona, a pracuje'
    sh('shell', 'am', 'start', '-W', '-n', f'{H}/.Hog'); time.sleep(3); assert alive() == pid0 and burn5() > 100, 'nie obudził się po otwarciu'
    print('grzałka zamrożona przez strażnika, po otwarciu działa dalej', flush=True)
else: assert not alive() or still(), 'nie zamknął grzałki'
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
def adj(): return int(sh('shell', f'cat /proc/{alive()}/oom_score_adj').strip() or -1)
if not frozen:  # inaczej sprawdzone już wyżej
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

no_crash()
print('TEST ZALICZONY')
