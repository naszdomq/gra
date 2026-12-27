"""Test na emulatorze: Shizuku, zgoda, strażnik, wykrycie i zamknięcie grzejącej apki."""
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
        for n in re.findall(r'<node [^>]*>', ui()):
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
for a in ['app/build/outputs/apk/release/app-release.apk', 'hog/build/outputs/apk/debug/hog-debug.apk', 'shizuku.apk']:
    print(sh('install', '-r', a, check=True), flush=True)
sh('shell', 'pm', 'grant', P, 'android.permission.POST_NOTIFICATIONS')
sh('shell', 'dumpsys', 'deviceidle', 'whitelist', '+' + P)
sh('shell', 'am', 'start', '-W', '-n', P + '/.MainActivity'); time.sleep(4); shot('1-start')
d = sh('shell', 'pm', 'path', 'moe.shizuku.privileged.api').split('package:')[1].strip().rsplit('/', 1)[0]
print(sh('shell', d + '/lib/x86_64/libshizuku.so'), flush=True); time.sleep(4)
sh('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(2); shot('2-shizuku')
tap('^Zezwól$'); shot('3-zgoda'); tap('(?i)^(allow all the time|allow|zezwól)$')
time.sleep(2)
tap('^Znajdź przyczynę$'); time.sleep(9); shot('4-pomiar')
u = ui(); assert 'Co pracuje teraz' in u, u
tap('Strażnik temperatury', scroll=True); shot('5-straznik')
sh('shell', 'dumpsys', 'battery', 'unplug')
sh('shell', 'am', 'start', '-W', '-n', 'pl.test.hog/.Hog'); time.sleep(2)
sh('shell', 'input', 'keyevent', 'KEYCODE_HOME'); time.sleep(2)
assert alive(), 'grzałka nie działa'
print('oom_adj grzałki', sh('shell', 'cat', f'/proc/{alive()}/oom_score_adj'), flush=True)
sh('shell', 'dumpsys', 'battery', 'set', 'temp', '421')
ok = False
for _ in range(20):
    time.sleep(2)
    if 'Uspoko' in prefs(): ok = True; break
print(prefs(), 'grzałka pid:', alive(), flush=True)
sh('shell', 'cmd', 'statusbar', 'expand-notifications'); time.sleep(2); shot('6-powiadomienie')
sh('shell', 'cmd', 'statusbar', 'collapse')
sh('shell', 'am', 'start', '-n', P + '/.MainActivity'); time.sleep(2); shot('7-po')
sh('shell', 'dumpsys', 'battery', 'set', 'temp', '300')
crash = [l for l in sh('logcat', '-d', '-b', 'crash').splitlines() if P in l]
assert not crash, crash
assert ok and not alive(), 'nie zamknął grzałki'
print('TEST ZALICZONY')
