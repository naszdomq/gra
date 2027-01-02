"""Test z pełnym dostępem, część druga: chłodzenie na żądanie, utrata dostępu, jego samoczynny powrót i aktualizacja apki."""
import time
import lib
from lib import *

begin('powrot-'); ready()
pair(); home(); heal()

# --- „Napraw przyczynę”: bez ściemniania, bez oszczędzania energii i z pełnym powrotem ---
# Od 41° strażnik chłodzi też sam, więc najpierw kończymy to, co mógł zacząć.
def cooling(): return 'name="on" value="true"' in prefs('chlodzenie')
temp(380); home(); find('^(Napraw przyczynę|Zakończ chłodzenie)$', tries=30)
if cooling(): tap('^Zakończ chłodzenie$'); wait(lambda: not cooling(), 60, 'koniec samoczynnego chłodzenia')
hz = sh('shell', 'settings', 'get', 'system', 'peak_refresh_rate')
tap('^Napraw przyczynę$', tries=30); wait(cooling, 30, 'początek chłodzenia')
find('^Chłodzę telefon$', tries=30); shot('9-chlodzenie')
assert low() == '0' and bri() == 200 and sh('shell', 'settings', 'get', 'system', 'peak_refresh_rate') == hz, (low(), bri())
tap('^Zakończ chłodzenie$', tries=30); wait(lambda: not cooling(), 60, 'koniec chłodzenia')
find('^Koniec chłodzenia', tries=15); shot('9b-po-chlodzeniu')
wait(lambda: not re.search(r'name="(sync|idle)"', prefs('cofnij')), 30, 'przywrócenie ustawień'); print(prefs('chlodzenie'), prefs('cofnij'), flush=True)
no_crash()

# --- utrata dostępu, jak po ponownym uruchomieniu telefonu bez Wi-Fi ---
sh('shell', 'svc', 'wifi', 'disable'); wait(lambda: 'Wifi is disabled' in sh('shell', 'cmd', 'wifi', 'status'), 30, 'wyłączenie Wi-Fi')
sh('shell', 'pkill -f chlodnik_modul'); time.sleep(2)
assert not module(), 'moduł nadal działa'
sh('shell', 'am', 'force-stop', P); home()
find('^Pełny dostęp jest wyłączony$', tries=20); find('^Napraw przyczynę$'); shot('10-bez-dostepu')
tap('^Włącz$'); find('^Połącz się z Wi-Fi$'); shot('10b-kreator')
back(); find('^Napraw przyczynę$')
tap('^Pomiń$'); find('^Pełny dostęp włączysz w Ustawieniach'); assert 'Co jest nie tak' not in texts(), texts(); shot('10c-pominiete')
options(); tap('^Włącz pełny dostęp$'); find('^Połącz się z Wi-Fi$'); back(); find('^Napraw przyczynę$')

# --- powrót bez udziału człowieka, gdy tylko wróci znane Wi-Fi ---
def joined():
    if 'Wifi is connected' in sh('shell', 'cmd', 'wifi', 'status'): return True
    sh('shell', 'cmd', 'wifi', 'connect-network', 'AndroidWifi', 'open'); time.sleep(5)  # emulator czasem sam nie wraca do sieci
sh('shell', 'svc', 'wifi', 'enable'); time.sleep(15); wait(joined, 90, 'Wi-Fi emulatora'); wait(module, 150, 'samoczynny powrót modułu')
wait(lambda: adb_wifi() == '0', 30, 'wyłączenie debugowania'); print('moduł wrócił sam', flush=True)
time.sleep(15); assert module(), 'moduł zginął po wyłączeniu debugowania'
home(); find('^Napraw przyczynę$'); find('^Pilnuję telefonu$'); shot('11-samoczynny')
assert 'dostep' not in prefs(), prefs()  # pominięcie dotyczyło tylko tamtej utraty dostępu

# --- po aktualizacji Chłodnika dostęp i leczenie wracają same ---
def marks(k): return prefs().count(k)
n = marks('Łatka założona'); print(sh('install', '-r', lib.APK, check=True), flush=True); t0 = time.time()
home(); wait(lambda: marks('powtarzam leczenie') >= 1, 330, 'samoczynny początek leczenia po aktualizacji')
wait(lambda: marks('Łatka założona') > n, 120, 'koniec leczenia po aktualizacji'); print('leczenie po aktualizacji, sekund:', round(time.time() - t0), flush=True)
home(); find('^(Napraw przyczynę|Pokaż postęp)$'); time.sleep(70); assert marks('powtarzam leczenie') == 1, prefs()
options(); find('^Ulecz jeszcze raz$', tries=25, scroll=True); shot('12-ustawienia')
no_crash()

# --- całkowite wyłączenie z ekranu głównego i powrót po otwarciu ---
home(); tap('^Wyłącz Chłodnika$', tries=12, scroll=True); shot('13-wylacz'); tap('(?i)^wyłącz$')
wait(lambda: not module() and not sh('shell', 'pidof', P).strip(), 40, 'koniec apki i modułu')
for i in range(3): time.sleep(20); assert not module() and not sh('shell', 'pidof', P).strip(), 'apka wróciła sama'
assert 'stopped=true' in sh('shell', 'dumpsys', 'package', P), 'telefon może ją jeszcze obudzić'; print('wyłączona całkiem', flush=True)
home(); find('^Napraw przyczynę$', tries=20); wait(module, 150, 'powrót modułu po otwarciu'); home(); find('^Pilnuję telefonu$', tries=20, scroll=True); shot('14-wrocil')
no_crash()

# Usunięcie Chłodnika z listy sparowanych sprawdza osobna próba: emulator z ro.adb.secure=0 wpuszcza każdy klucz.
print('TEST ZALICZONY')
