import sys, time, re; sys.path.insert(0, 'test')
import lib; from lib import *
print('secure', sh('shell', 'getprop', 'ro.adb.secure'), sh('shell', 'getprop ro.build.type'))
lib.begin('par-'); pair()
sh('shell', 'am', 'force-stop', P); sh('shell', 'pkill -f chlodnik_modul')
sh('shell', 'settings', 'put', 'global', 'adb_wifi_enabled', '1'); time.sleep(3)
sh('shell', 'am', 'start', '-a', 'android.settings.APPLICATION_DEVELOPMENT_SETTINGS'); time.sleep(2)
tap('^Wireless debugging$', tries=14, scroll=True, after=2); tap('(?i)^chlodnik', tries=12, scroll=True, after=2); tap('(?i)^forget$', after=3)
sh('shell', 'settings', 'put', 'global', 'adb_wifi_enabled', '0'); time.sleep(2)
home(); 
for i in range(12):
    t = texts(); print(i, t, flush=True)
    if 'nowy kod' in ' '.join(t): print('PYTA O NOWY KOD'); break
    if 'Włącz' in t: tap('^Włącz$')
    time.sleep(6)
shot('nowy'); print('LOG', *[l for l in sh('logcat', '-d', '-s', 'Chlodnik:*').splitlines() if 'próba' in l][-6:], sep='\n')
pair(); print('SPAROWANY OD NOWA', module())
