"""Test tarczy bez Wi-Fi i bez pełnego dostępu: odcinanie internetu w grze i przy zgaszonym ekranie, autopilot, samoczynny tryb gry."""
import atexit, time
from lib import *


def finish():
    vpn_dump('koniec')
    with open('wynik/tarcza-hognet.txt', 'w') as f: f.write(sh('logcat', '-d', '-v', 'time', '-s', 'HOGNET:I'))


def cut(pkg): return hognet(pkg) == 'fail' if REAL else in_vpn(pkg)
def online(pkg): return hognet(pkg) == 'ok' if REAL else not in_vpn(pkg)


def timed(fn, sec, what):
    t = time.time(); wait(fn, sec, what); print(f'{what}: {time.time() - t:.0f} s', flush=True)


def shielded(name, sec=45):
    timed(lambda: cut(H), sec, f'odcięcie grzałki ({name})'); vpn_dump(name)
    wait(lambda: online(G), 20, f'internet w grze ({name})')
    assert cut(H), 'grzałka odzyskała internet w trakcie gry'
    print(f'{name}: w zakresie VPN grzałka={in_vpn(H)} gra={in_vpn(G)}', flush=True)


def restored(name):
    # Obietnica to ok. 30 s, reszta to czas dwóch kolejnych prób połączenia i odczytu.
    timed(lambda: online(H), 45, f'powrót internetu grzałce ({name})')
    wait(lambda: online(G), 20, f'internet w grze po ({name})')


def end_game():
    app(); tab('Gra'); tap('^Zakończ i pokaż raport$', scroll=True)


begin('tarcza-'); ready(); atexit.register(finish)
sh('shell', 'appops', 'set', P, 'ACTIVATE_VPN', 'allow')
sh('shell', 'dumpsys', 'deviceidle', 'disable')  # odcinać ma tarcza, a nie uśpienie Androida
sh('shell', 'svc', 'wifi', 'disable')
wait(lambda: 'Wifi is disabled' in sh('shell', 'cmd', 'wifi', 'status'), 30, 'wyłączenie Wi-Fi')
assert not module(), 'moduł pełnego dostępu nie powinien działać'

# --- czy emulator w ogóle ma internet ---
probe(H); probe(G)
wait(lambda: 'HOGNET' in sh('logcat', '-d', '-s', 'HOGNET:I') and hognet(H) and hognet(G), 60, 'pierwsze próby połączenia')
end = time.time() + 60
while not (REAL := hognet(H) == 'ok' and hognet(G) == 'ok') and time.time() < end: time.sleep(2)
if REAL: print('INTERNET: jest, sprawdzam prawdziwe połączenia', flush=True)
else: print('UWAGA: emulator nie ma internetu. Sprawdzam tylko, które apki obejmuje VPN tarczy.', flush=True)
assert not vpn_lines(), vpn_lines()

# --- tryb gry: grzałka bez internetu, gra z internetem ---
app(fresh=True); tab('Gra'); tap('^Graj: '); shielded('gra'); shot('1-gra')
assert P in sh('shell', 'dumpsys', 'vpn_management'), 'VPN nie należy do Chłodnika'
time.sleep(21)  # przez pierwsze 20 s gry wyjście z niej jest ignorowane
assert cut(H) and online(G), (hognet(H), hognet(G))
sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); restored('wyjście z gry')
probe(G); shielded('powrót do gry')
end_game(); restored('raport'); wait(lambda: not vpn_lines(), 20, 'koniec VPN po raporcie'); shot('2-raport')
wait(lambda: not service('RecordService'), 30, 'koniec trybu gry')

# --- autopilot jednym przyciskiem, bez żadnych okien ---
sh('shell', 'am', 'force-stop', G)
app(fresh=True); tab('Teraz'); tap('^Włącz autopilota$', scroll=True, after=2); shot('3-autopilot')
top = sh('shell', 'dumpsys activity activities | grep -i ResumedActivity')
assert P + '/.MainActivity' in top, 'autopilot otworzył okno mimo zgód: ' + top
tab('Teraz'); find('^Wyłącz autopilota$', scroll=True)
x = prefs(); assert all(f'name="{k}" value="true"' in x for k in ['autopilot', 'watch']), x
wait(lambda: service('WatchService'), 20, 'strażnik')

# --- gra uruchomiona zwykłą ikoną ---
sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(3)
assert not service('RecordService'), 'tryb gry działa, zanim gra ruszyła'
probe(G); timed(lambda: service('RecordService'), 110, 'samoczynny tryb gry')
shielded('samoczynnie'); shot('4-samoczynnie')
end_game(); restored('raport po samoczynnej'); wait(lambda: not service('RecordService'), 30, 'koniec samoczynnego trybu gry')
sh('shell', 'am', 'force-stop', G)

# --- zgaszony ekran ---
app(); tab('Więcej'); tap('^Cisza, gdy ekran zgaszony$', tries=15, scroll=True); shot('5-wiecej')
put_int('sleep_after_s', 20)
app(); wait(lambda: service('WatchService'), 20, 'strażnik po starcie')
assert 'name="shield_sleep" value="true"' in prefs(), prefs()
sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); wait(lambda: online(H), 30, 'internet przed zgaszeniem')
sh('shell', 'input', 'keyevent', 'KEYCODE_SLEEP'); time.sleep(6)
assert not vpn_lines(), 'tarcza włączyła się od razu po zgaszeniu ekranu'
timed(lambda: cut(H), 90, 'odcięcie przy zgaszonym ekranie'); vpn_dump('sen')
sh('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP'); sh('shell', 'wm', 'dismiss-keyguard')
timed(lambda: online(H), 45, 'powrót internetu po włączeniu ekranu')
wait(lambda: not vpn_lines(), 20, 'koniec VPN po włączeniu ekranu')

# --- wyłączenie autopilota ---
app(); tab('Teraz'); tap('^Wyłącz autopilota$', scroll=True); find('^Włącz autopilota$', scroll=True)
assert 'name="autopilot" value="true"' not in prefs(), prefs()
no_crash()
print('TEST ZALICZONY')
