"""Test na emulatorze: wbudowane parowanie, strażnik, wykrycie i zamknięcie grzejącej apki."""
import re, subprocess, sys, time
P = 'pl.maciek.chlodnik'
def sh(*a, check=False):
    r = subprocess.run(['adb', *a], capture_output=True, text=True, timeout=120)
    if check and r.returncode: raise SystemExit(f'{a}: {r.stdout}{r.stderr}')
    return r.stdout + r.stderr
def shot(n):
    open(f'wynik/{n}.png', 'wb').write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
def ui():
    sh('shell', 'uiautomator', 'dump', '/sdcard/u.xml')
    return sh('shell', 'cat', '/sdcard/u.xml')
def tap(rx, tries=8, scroll=False):
    for _ in range(tries):
        x = ui()
        if "isn't responding" in x and rx != '^Wait$': tap('^Wait$'); x = ui()  # zawieszony pulpit emulatora
        for n in re.findall(r'<node [^>]*>', x):
            t = re.search(r' text="([^"]*)"', n)
            if t and re.search(rx, t.group(1)):
                x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
                sh('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2)); time.sleep(2)
                return print('stuknięto', t.group(1), flush=True)
        if scroll: sh('shell', 'input', 'swipe', '500', '1500', '500', '900', '400')
        time.sleep(1.5)
    shot('blad'); raise SystemExit('nie ma na ekranie: ' + rx)
def prefs(): return sh('shell', 'su', '0', 'cat', f'/data/data/{P}/shared_prefs/chlodnik.xml')
def alive(): return sh('shell', 'pidof', 'pl.test.hog').strip()
sh('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
time.sleep(60)  # niech emulator skończy rozruch
sh('logcat', '-c')
for a in ['app/build/outputs/apk/release/app-release.apk', 'hog/build/outputs/apk/debug/hog-debug.apk', 'hog/build/outputs/apk/gra/hog-gra.apk']:
    print(sh('install', '-r', a, check=True), flush=True)
sh('shell', 'pm', 'grant', P, 'android.permission.POST_NOTIFICATIONS')
sh('shell', 'dumpsys', 'deviceidle', 'whitelist', '+' + P)
sh('shell', 'am', 'start', '-W', '-n', P + '/.MainActivity'); time.sleep(4); shot('1-start')
# --- bez Wi-Fi i bez pełnego dostępu ---
def app(): sh('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(3)
def up():
    for _ in range(4): sh('shell', 'input', 'swipe', '500', '600', '500', '2200', '150')
    time.sleep(1)
G = 'pl.test.hog.gra'
sh('shell', 'appops', 'set', P, 'GET_USAGE_STATS', 'allow'); sh('shell', 'appops', 'set', P, 'WRITE_SETTINGS', 'allow')
sh('shell', 'svc', 'wifi', 'disable'); sh('shell', 'dumpsys', 'battery', 'unplug')
sh('shell', 'settings', 'put', 'system', 'screen_brightness_mode', '0'); sh('shell', 'settings', 'put', 'system', 'screen_brightness', '200')
app(); up(); tap('^Znajdź przyczynę$'); time.sleep(4); shot('1b-bez-dostepu')
u = ui(); assert 'apek nie zmierzyłem' in u and 'Najbardziej prawdopodobna' not in u, u
sh('shell', 'su', '0', 'am', 'start', '-n', P + '/.TestActivity', '--ei', 'speed', '5'); time.sleep(3); tap('^Zacznij$'); time.sleep(8); shot('1c-test')
for _ in range(30):
    if 'Włącz tryb samolotowy' in ui(): break
    time.sleep(2)
shot('1d-samolot'); sh('shell', 'cmd', 'connectivity', 'airplane-mode', 'enable')
for _ in range(30):
    if 'Wyłącz tryb samolotowy' in ui(): break
    time.sleep(2)
sh('shell', 'cmd', 'connectivity', 'airplane-mode', 'disable'); time.sleep(20); shot('1e-wynik')
assert 'Wynik testu' in ui(), ui(); tap('^Wróć$')
low = lambda: sh('shell', 'settings', 'get', 'global', 'low_power').strip()
bri = lambda: int(sh('shell', 'settings', 'get', 'system', 'screen_brightness').strip())
app(); up(); tap('^Graj: ', scroll=True); time.sleep(8); shot('1f-gra'); b1 = bri()
print('jasność w grze', b1, flush=True); assert b1 == 160, b1
sh('shell', 'dumpsys', 'battery', 'set', 'temp', '415'); time.sleep(140); b2 = bri(); print('jasność przy 41,5°', b2, flush=True); assert b2 < b1, b2
app(); up(); shot('1g'); tap('^Zakończ i pokaż raport$', scroll=True); time.sleep(4); up(); shot('1h-raport')
print('jasność po grze', bri(), flush=True); assert bri() == 200
assert 'Raport z nagrania' in prefs() or 'session' in prefs(); print(prefs(), flush=True)
sh('shell', 'am', 'force-stop', G); sh('shell', 'dumpsys', 'battery', 'set', 'temp', '250')
sh('shell', 'svc', 'wifi', 'enable'); time.sleep(12); app(); up()
# --- pełny dostęp ---
sh('shell', 'settings', 'put', 'global', 'development_settings_enabled', '1')
tap('^Połącz$', scroll=True); time.sleep(3); shot('2-opcje')
tap('^Wireless debugging$', tries=14, scroll=True); time.sleep(2); shot('2b')
if 'Pair device with pairing code' not in ui():
    tap('^(Use wireless debugging|OFF|Off)$'); time.sleep(2)
if 'Always allow on this network' in ui():
    tap('Always allow on this network'); tap('^(Allow|ALLOW)$'); time.sleep(3)
shot('2c'); tap('^Pair device with pairing code$', scroll=True); time.sleep(4); shot('3-kod')
code = re.search(r'text="(\d{6})"', ui()).group(1); print('kod odczytany', flush=True)
time.sleep(4)
sh('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(2); shot('3b-powiadomienie')
tap('(?i)^wpisz kod$'); sh('shell', 'input', 'text', code); time.sleep(1); shot('3c-wpisany')
sh('shell', 'input', 'keyevent', '66'); time.sleep(12); shot('3d-po')
sh('shell', 'cmd', 'statusbar', 'collapse')
print('modul:', sh('shell', 'ps -A -o PID,USER,NAME,ARGS | grep chlodnik'), flush=True)
print('adb_wifi po parowaniu:', sh('shell', 'settings', 'get', 'global', 'adb_wifi_enabled').strip(), flush=True)
sh('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(4); shot('4-polaczony')
for d in ['thermalservice', 'power', 'location', 'jobscheduler', 'media.camera', 'tethering', 'batterystats --usage', 'telephony.registry']:
    open('wynik/dump-' + d.split()[0] + '.txt', 'w').write(sh('shell', 'dumpsys', *d.split())[:150000])
up(); tap('^(Znajdź przyczynę|Sprawdź ponownie)$'); time.sleep(25); shot('5-pomiar')
u = ui(); assert 'Co pracuje teraz' in u, u
sh('shell', 'input', 'swipe', '500', '1900', '500', '500', '300'); time.sleep(1); shot('5b-lista')
sh('shell', 'input', 'swipe', '500', '1900', '500', '500', '300'); time.sleep(1); shot('5c-lista')
tap('Strażnik temperatury', scroll=True); shot('5d-straznik')
sh('shell', 'dumpsys', 'battery', 'unplug')
sh('shell', 'am', 'start', '-W', '-n', 'pl.test.hog/.Hog'); time.sleep(2)
sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(2)
assert alive(), 'grzałka nie działa'
print('oom_adj grzałki', sh('shell', 'cat', f'/proc/{alive()}/oom_score_adj'), flush=True)
sh('shell', 'dumpsys', 'battery', 'set', 'temp', '421')
time.sleep(25); assert alive(), 'zamknął świeżo opuszczoną apkę bez pytania'
time.sleep(170); sh('shell', 'dumpsys', 'battery', 'set', 'temp', '425')
ok = False
for _ in range(30):
    time.sleep(2)
    if 'Uspoko' in prefs(): ok = True; break
print(prefs(), 'grzałka pid:', alive(), flush=True)
sh('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(2); shot('6-powiadomienie')
sh('shell', 'cmd', 'statusbar', 'collapse')
sh('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(2); shot('7-po')
sh('shell', 'input', 'swipe', '500', '600', '500', '2200', '200'); sh('shell', 'input', 'swipe', '500', '600', '500', '2200', '200'); time.sleep(1); shot('7a-przyczyna')
tap('^Włącz tryb chłodzenia$', scroll=True); time.sleep(12); shot('7b-chlodzenie')
print('oszczędzanie po włączeniu:', low(), flush=True); assert low() == '1'
sh('shell', 'dumpsys', 'battery', 'set', 'temp', '300'); time.sleep(6)
print('oszczędzanie po ostygnięciu:', low(), flush=True); assert low() == '0'
tap('^Zamknij wszystko w tle$', tries=12, scroll=True); time.sleep(25)
assert 'Zamknąłem apki' in prefs(), prefs()
crash = [l for l in sh('logcat', '-d', '-b', 'crash').splitlines() if P in l]
assert not crash, crash
assert ok and not alive(), 'nie zamknął grzałki'
# Gra z pełnym dostępem i limitem klatek
app(); up(); tap('^60 klatek', tries=12, scroll=True); up(); tap('^Graj: ', scroll=True); time.sleep(80)
print('tryb gier:', sh('shell', 'cmd', 'game', 'list-configs', G), flush=True); cfg = sh('shell', 'cmd', 'game', 'list-configs', G)
assert '60' in cfg, cfg
app(); up(); tap('^Zakończ i pokaż raport$', scroll=True); time.sleep(6); up(); shot('7c-raport'); print(prefs(), flush=True)
print('po grze:', sh('shell', 'cmd', 'game', 'list-configs', G), flush=True)
sh('shell', 'am', 'force-stop', G)
# Restart modułu bez udziału człowieka, jak po ponownym uruchomieniu telefonu.
sh('shell', 'su 0 pkill -f chlodnik_modul'); time.sleep(2)
assert 'chlodnik_modul' not in sh('shell', 'ps -A'), 'moduł nadal działa'
sh('shell', 'am', 'force-stop', P); sh('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(50); shot('8-samoczynny')
assert 'chlodnik_modul' in sh('shell', 'ps -A'), 'moduł nie wrócił sam'
print('moduł wrócił sam; adb_wifi:', sh('shell', 'settings', 'get', 'global', 'adb_wifi_enabled').strip())
time.sleep(20); assert 'chlodnik_modul' in sh('shell', 'ps -A'), 'moduł zginął po wyłączeniu debugowania'
print('TEST ZALICZONY')
